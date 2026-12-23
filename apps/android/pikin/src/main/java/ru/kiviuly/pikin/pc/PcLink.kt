package ru.kiviuly.pikin.pc

import android.annotation.SuppressLint
import android.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/** Комп ответил отказом. [code] — причина из его ответа, например `old_code`. */
class PcRefused(val status: Int, val code: String) : IOException("комп отказал: $status $code")

data class Progress(val received: Long, val done: Boolean)

data class Label(val name: String, val size: Long, val takenAt: Long, val batchSize: Int, val note: Boolean) {
    fun toJson(): JSONObject = JSONObject().put("name", name).put("size", size).put("takenAt", takenAt).put("batchSize", batchSize).put("note", note)
}

/** Файл с компа. [note] — это текст, его кладём в буфер. */
data class Delivery(val id: String, val name: String, val size: Long, val note: Boolean) {
    companion object {
        fun of(json: JSONObject) = Delivery(json.getString("id"), json.getString("name"), json.getLong("size"), json.optBoolean("note"))
    }
}

private const val CONNECT_MS = 2500
private const val READ_MS = 20_000
private const val BLOCK = 128 * 1024

/** Разговор с одним компом. Адресов у него несколько, рабочий находим сами. */
class PcLink(cert: String, private val token: String? = null) {
    private val sockets = SSLContext.getInstance("TLS")
        .apply { init(null, arrayOf(OnlyThisCertificate(cert)), SecureRandom()) }
        .socketFactory

    /**
     * Стучимся по всем адресам сразу и берём первый ответивший. `null` — комп молчит.
     * Комп ответил, но нас не узнал — [PcRefused].
     */
    suspend fun reach(addresses: List<String>): Found? {
        val answers = Channel<Result<Found>>(addresses.size)
        addresses.forEach { address ->
            background.launch { answers.trySend(runCatching { hello(address) }) }
        }
        var refusal: PcRefused? = null
        repeat(addresses.size) {
            answers.receive().onSuccess { return it }.onFailure { if (it is PcRefused && it.status == 401) refusal = it }
        }
        refusal?.let { throw it }
        return null
    }

    suspend fun pair(address: String, code: String, phoneId: String, phoneName: String): JSONObject {
        val body = JSONObject().put("code", code).put("phoneId", phoneId).put("phoneName", phoneName).toString().toByteArray()
        return onIo {
            open(address, "/v1/pair").run {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setFixedLengthStreamingMode(body.size)
                outputStream.use { it.write(body) }
                answer()
            }
        }
    }

    suspend fun progress(address: String, id: String): Progress = onIo { open(address, "/v1/files/$id").answer().toProgress() }

    /** Шлёт файл с байта [from]. [input] уже перемотан, [onSent] получает общий счёт. */
    suspend fun send(address: String, id: String, label: Label, from: Long, input: InputStream, onSent: (Long) -> Unit): Progress = onIo {
        open(address, "/v1/files/$id?offset=$from").run {
            requestMethod = "PUT"
            doOutput = true
            setRequestProperty("X-File", label.encode())
            setFixedLengthStreamingMode(label.size - from)
            outputStream.use { out ->
                input.copyCounting(from, onSent) { block, read -> out.write(block, 0, read) }
            }
            answer().toProgress()
        }
    }

    suspend fun relay(address: String, mark: String): RelayAccess = onIo { RelayAccess.of(open(address, "/v1/relay").answer(), mark) }

    /** Что комп приготовил телефону. */
    suspend fun outbox(address: String): List<Delivery> = onIo {
        val connection = open(address, "/v1/outbox")
        if (connection.responseCode != 200) throw PcRefused(connection.responseCode, "outbox")
        JSONArray(connection.inputStream.use { it.readBytes().decodeToString() }).objects().map(Delivery::of)
    }

    suspend fun <T> download(address: String, id: String, from: Long, use: (InputStream) -> T): T = onIo {
        val connection = open(address, "/v1/outbox/$id?offset=$from")
        if (connection.responseCode != 200) throw PcRefused(connection.responseCode, "outbox")
        connection.inputStream.use(use)
    }

    suspend fun thank(address: String, id: String) = onIo { open(address, "/v1/outbox/$id").apply { requestMethod = "DELETE" }.answer(); Unit }

    private fun hello(address: String): Found {
        val json = open(address, "/v1/hello").apply { readTimeout = CONNECT_MS }.answer()
        val mark = if (json.isNull("relay")) null else json.optString("relay").ifEmpty { null }
        return Found(address, json.getString("name"), json.getJSONArray("addresses").strings(), mark, json.optInt("waiting"))
    }

    private fun open(address: String, path: String) = (URL("https://$address$path").openConnection() as HttpsURLConnection).apply {
        sslSocketFactory = sockets
        // Имя в сертификате не важно: сам сертификат уже сверен по отпечатку.
        setHostnameVerifier { _, _ -> true }
        connectTimeout = CONNECT_MS
        readTimeout = READ_MS
        token?.let { setRequestProperty("Authorization", "Bearer $it") }
    }

    private fun HttpsURLConnection.answer(): JSONObject {
        val status = responseCode
        val text = (if (status < 400) inputStream else errorStream)?.use { it.readBytes().decodeToString() }.orEmpty()
        val json = runCatching { JSONObject(text) }.getOrDefault(JSONObject())
        if (status != 200) throw PcRefused(status, json.optString("error"))
        return json
    }

    private fun JSONObject.toProgress() = Progress(getLong("received"), getBoolean("done"))

    private fun Label.encode() = toJson().toString().toByteArray().base64()

    private suspend fun <T> onIo(work: () -> T): T = withContext(Dispatchers.IO) {
        try { work() } catch (error: JSONException) { throw IOException("комп ответил не то", error) }
    }

    /** [relayMark] — отпечаток связки на сервере, [waiting] — сколько файлов комп приготовил телефону. */
    data class Found(val address: String, val name: String, val addresses: List<String>, val relayMark: String?, val waiting: Int)

    private companion object {
        // Отдельно от вызвавшего: молчащие адреса дотикают сами и никого не держат.
        val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}

/** Доверяет единственному сертификату, отпечаток которого телефон снял с экрана компа. */
@SuppressLint("CustomX509TrustManager")
private class OnlyThisCertificate(private val expected: String) : X509TrustManager {
    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
        val actual = MessageDigest.getInstance("SHA-256").digest(chain.first().encoded).base64()
        if (actual != expected) throw CertificateException("сертификат не от этого компа")
    }

    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = throw CertificateException("телефон не принимает входящие")

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}

/** Перекачивает поток, сообщая общий счёт с учётом уже переданного [from]. */
fun InputStream.copyCounting(from: Long, onCount: (Long) -> Unit, write: (ByteArray, Int) -> Unit) {
    val block = ByteArray(BLOCK)
    var count = from
    while (true) {
        val read = read(block)
        if (read < 0) break
        write(block, read)
        count += read
        onCount(count)
    }
}

private fun ByteArray.base64() = Base64.encodeToString(this, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
