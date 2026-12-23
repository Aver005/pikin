package ru.kiviuly.pikin.send

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import ru.kiviuly.pikin.pc.objects
import java.io.File

/** Одна посылка. Номер придуман телефоном и не меняется: по нему комп узнаёт повтор. */
data class Parcel(
    val id: String,
    val computerId: String,
    val uri: Uri,
    val name: String,
    val takenAt: Long,
    val isVideo: Boolean = false,
    val light: Boolean = false,
    val batchSize: Int = 1,
    /** Текст: на компе он ляжет карточкой, а в буфер попадёт словами. */
    val note: Boolean = false,
)

/** Очередь на диске: телефон убил приложение — отправка продолжится с того же места. */
class Outbox(context: Context) {
    private val file = AtomicFile(File(context.filesDir, "outbox.json"))
    private val parcels = MutableStateFlow(read())
    val state = parcels.asStateFlow()

    // Оригиналы вперёд: сжатие видео долгое и не должно держать остальных.
    fun next(): Parcel? = parcels.value.minByOrNull { if (it.light && it.isVideo) 1 else 0 }

    @Synchronized
    fun add(fresh: List<Parcel>) = save(parcels.value + fresh)

    @Synchronized
    fun remove(id: String) = save(parcels.value.filter { it.id != id })

    @Synchronized
    fun redirect(computerId: String) = save(parcels.value.map { it.copy(computerId = computerId) })

    @Synchronized
    fun clear() = save(emptyList())

    private fun save(next: List<Parcel>) {
        val json = JSONArray(next.map {
            JSONObject().put("id", it.id).put("pc", it.computerId).put("uri", it.uri.toString()).put("name", it.name)
                .put("takenAt", it.takenAt).put("video", it.isVideo).put("light", it.light).put("batch", it.batchSize).put("note", it.note)
        })
        val out = file.startWrite()
        out.write(json.toString().toByteArray())
        file.finishWrite(out)
        parcels.value = next
    }

    private fun read(): List<Parcel> {
        if (!file.baseFile.exists()) return emptyList()
        return JSONArray(file.readFully().decodeToString()).objects().map {
            Parcel(
                it.getString("id"), it.getString("pc"), Uri.parse(it.getString("uri")), it.getString("name"),
                it.getLong("takenAt"), it.getBoolean("video"), it.getBoolean("light"), it.getInt("batch"), it.optBoolean("note"),
            )
        }
    }
}
