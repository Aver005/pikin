package ru.kiviuly.pikin.receive

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import ru.kiviuly.pikin.pc.Delivery
import java.io.File
import java.io.IOException

sealed interface Arrival {
    val title: String

    data class Saved(override val title: String, val uri: Uri, val mime: String) : Arrival
    data class Text(val text: String) : Arrival { override val title get() = text }
}

/** Снимки идут в галерею, остальное в «Загрузки». Текст файлом не становится. */
fun Context.keep(delivery: Delivery, file: File): Arrival {
    if (delivery.note) return Arrival.Text(file.readText())
    val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(delivery.name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"
    val (table, folder) = when (mime.substringBefore('/')) {
        "image" -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_PICTURES
        "video" -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_MOVIES
        else -> MediaStore.Downloads.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_DOWNLOADS
    }
    val about = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, delivery.name)
        put(MediaStore.MediaColumns.MIME_TYPE, mime)
        put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/Pikin")
        // Пока копируем, другим файл не виден: половину никто не откроет.
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val uri = contentResolver.insert(table, about) ?: throw IOException("память не приняла ${delivery.name}")
    try {
        val target = contentResolver.openOutputStream(uri) ?: throw IOException("память не открыла ${delivery.name}")
        target.use { out -> file.inputStream().use { it.copyTo(out) } }
        contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
    } catch (error: IOException) {
        contentResolver.delete(uri, null, null)
        throw error
    }
    return Arrival.Saved(delivery.name, uri, mime)
}
