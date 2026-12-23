package ru.kiviuly.pikin

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.IntentCompat
import ru.kiviuly.pikin.send.Parcel
import ru.kiviuly.pikin.send.noteTitle
import java.io.File
import java.util.UUID

/** «Поделиться» из любого приложения: снимки, документы и просто текст. */
class ShareActivity : QuickSendActivity() {
    override suspend fun parcels(computerId: String): List<Parcel> {
        val uris = shared()
        // Заметки часто кладут рядом с картинкой и подпись. Есть файлы — шлём их, текст был бы повтором.
        if (uris.isEmpty()) return listOfNotNull(note(computerId))
        return uris.mapNotNull { copy(it, computerId, uris.size) }
    }

    private fun shared(): List<Uri> = when (intent.action) {
        Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
        Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        else -> emptyList()
    }

    private fun note(computerId: String): Parcel? {
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.takeIf(String::isNotBlank) ?: return null
        val id = UUID.randomUUID().toString()
        val file = keep(id).apply { writeText(text) }
        val title = noteTitle(intent.getStringExtra(Intent.EXTRA_SUBJECT), text)
        return Parcel(id, computerId, Uri.fromFile(file), "$title.txt", System.currentTimeMillis(), note = true)
    }

    private fun copy(uri: Uri, computerId: String, count: Int): Parcel? = runCatching {
        val id = UUID.randomUUID().toString()
        val type = contentResolver.getType(uri)
        contentResolver.openInputStream(uri)!!.use { input -> keep(id).outputStream().use(input::copyTo) }
        val name = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
            ?: "файл.${MimeTypeMap.getSingleton().getExtensionFromMimeType(type) ?: "bin"}"
        Parcel(id, computerId, Uri.fromFile(keep(id)), name, System.currentTimeMillis(), isVideo = type?.startsWith("video/") == true, batchSize = count)
    }.getOrNull()

    // Чужое приложение даёт читать файл, только пока открыт этот экран. Отсюда копия, и не в кеше: его чистят.
    private fun keep(id: String) = File(File(filesDir, "shared").apply { mkdirs() }, id)
}
