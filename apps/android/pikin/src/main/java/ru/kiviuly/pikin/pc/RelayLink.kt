package ru.kiviuly.pikin.pc

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64

/** Как достать комп вне дома. [mark] — отпечаток связки: сменился, значит адрес пора спросить заново. */
data class RelayAccess(val url: String, val link: String, val key: String, val token: String, val mark: String) {
    val secret: ByteArray get() = Base64.getUrlDecoder().decode(key)

    fun toJson(): JSONObject = JSONObject().put("url", url).put("link", link).put("key", key).put("token", token).put("mark", mark)

    companion object {
        fun of(json: JSONObject, mark: String = json.getString("mark")) =
            RelayAccess(json.getString("url"), json.getString("link"), json.getString("key"), json.getString("token"), mark)
    }
}

data class SealedParcel(val id: String, val size: Long, val meta: String)

private const val CONNECT_MS = 8000
private const val READ_MS = 45_000

/** Разговор с сервером-передатчиком. Содержимое он видит только запечатанным. */
class RelayLink(private val access: RelayAccess) {
    class State(val pcOnline: Boolean, val waiting: Int)

    suspend fun state(): State = onIo { JSONObject(open("GET", "").text()).let { State(it.getBoolean("peerOnline"), it.getInt("waiting")) } }

    suspend fun setPush(token: String) = onIo {
        val body = JSONObject().put("token", token).toString().toByteArray()
        open("PUT", "/push").send(body.size.toLong()) { it.write(body) }
        Unit
    }

    suspend fun inbox(): List<SealedParcel> = onIo {
        JSONArray(open("GET", "/inbox").text()).objects().map { SealedParcel(it.getString("id"), it.getLong("size"), it.getString("meta")) }
    }

    /** Сколько байт конверта сервер уже принял. */
    suspend fun uploaded(id: String): Long = onIo {
        open("HEAD", "/parcels/$id").run {
            when (responseCode) {
                200 -> getHeaderField("x-received")?.toLongOrNull() ?: 0L
                404 -> 0L
                else -> throw PcRefused(responseCode, "relay")
            }
        }
    }

    suspend fun upload(id: String, label: String, size: Long, from: Long, sealed: InputStream, onSent: (Long) -> Unit) = onIo {
        open("PUT", "/parcels/$id?offset=$from").apply {
            setRequestProperty("X-Size", "$size")
            setRequestProperty("X-Meta", label)
        }.send(size - from) { out -> sealed.copyCounting(from, onSent) { block, read -> out.write(block, 0, read) } }
        Unit
    }

    suspend fun <T> download(id: String, from: Long, use: (InputStream) -> T): T = onIo {
        val connection = open("GET", "/parcels/$id?offset=$from")
        if (connection.responseCode != 200) throw PcRefused(connection.responseCode, "relay")
        connection.inputStream.use(use)
    }

    suspend fun remove(id: String) = onIo { open("DELETE", "/parcels/$id").text(); Unit }

    private fun open(method: String, path: String) = (URL("${access.url}/v1/links/${access.link}$path").openConnection() as HttpURLConnection).apply {
        requestMethod = method
        connectTimeout = CONNECT_MS
        readTimeout = READ_MS
        setRequestProperty("Authorization", "Bearer ${access.token}")
    }

    private fun HttpURLConnection.send(size: Long, write: (java.io.OutputStream) -> Unit): String {
        doOutput = true
        setFixedLengthStreamingMode(size)
        outputStream.use(write)
        return text()
    }

    private fun HttpURLConnection.text(): String {
        val status = responseCode
        val text = (if (status < 400) inputStream else errorStream)?.use { it.readBytes().decodeToString() }.orEmpty()
        if (status != 200) throw PcRefused(status, runCatching { JSONObject(text).optString("error") }.getOrDefault("relay"))
        return text
    }

    // Чужой ответ не по форме — такая же неудача связи, как и обрыв.
    private suspend fun <T> onIo(work: () -> T): T = withContext(Dispatchers.IO) {
        try { work() } catch (error: JSONException) { throw IOException("сервер ответил не то", error) }
    }
}
