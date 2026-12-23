package ru.kiviuly.pikin.docs

import android.content.ContentResolver
import android.content.Context
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.MediaStore.Files.FileColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes

private const val RECENT = 400

val STORAGE: String = Environment.getExternalStorageDirectory().path

// Папки, которые создаёт сам Android, называются по-английски на любом телефоне.
private val FAMILIAR = mapOf(
    "Download" to "Загрузки", "Documents" to "Документы", "DCIM" to "Камера", "Pictures" to "Картинки",
    "Movies" to "Видео", "Music" to "Музыка", "Recordings" to "Записи", "Audiobooks" to "Аудиокниги",
)

/** Имя папки для человека. Переводим только стандартные папки в корне. */
fun folderName(path: String): String {
    if (path == STORAGE) return "Память"
    val name = path.substringAfterLast('/')
    return if (path.substringBeforeLast('/') == STORAGE) FAMILIAR[name] ?: name else name
}

/** Хлебные крошки: все папки от корня до этой. */
fun crumbs(path: String): List<String> = generateSequence(path) { if (it == STORAGE) null else it.substringBeforeLast('/') }.toList().reversed()

/** Папка: сначала вложенные папки по алфавиту, потом файлы, свежие сверху. `null` — прочитать нельзя. */
suspend fun readFolder(path: String): List<Doc>? = withContext(Dispatchers.IO) {
    try {
        val found = Files.newDirectoryStream(Path.of(path)).use { stream -> stream.mapNotNull(::toDoc) }
        val (folders, files) = found.partition(Doc::isFolder)
        folders.sortedBy { folderName(it.path).lowercase() } + files.sortedByDescending(Doc::changedAt)
    } catch (_: IOException) {
        null
    }
}

private fun toDoc(path: Path): Doc? {
    val name = path.fileName.toString()
    if (name.startsWith('.')) return null
    val about = runCatching { Files.readAttributes(path, BasicFileAttributes::class.java) }.getOrNull() ?: return null
    return Doc(path.toString(), name, about.isDirectory, about.size(), about.lastModifiedTime().toMillis())
}

/** Последние документы со всей памяти. Берём из индекса Android: обходить диск самим долго. */
suspend fun Context.recentDocs(): List<Doc> = withContext(Dispatchers.IO) {
    val extensions = FileType.documents.flatMap(FileType::list)
    val query = Bundle().apply {
        putString(ContentResolver.QUERY_ARG_SQL_SELECTION, extensions.joinToString(" OR ") { "${FileColumns.DISPLAY_NAME} LIKE ?" })
        putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, extensions.map { "%.$it" }.toTypedArray())
        putStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS, arrayOf(FileColumns.DATE_MODIFIED))
        putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, ContentResolver.QUERY_SORT_DIRECTION_DESCENDING)
        putInt(ContentResolver.QUERY_ARG_LIMIT, RECENT)
    }
    val found = ArrayList<Doc>()
    @Suppress("DEPRECATION")
    val columns = arrayOf(FileColumns.DATA, FileColumns.SIZE, FileColumns.DATE_MODIFIED)
    contentResolver.query(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL), columns, query, null)?.use { row ->
        while (row.moveToNext()) {
            val file = File(row.getString(0) ?: continue)
            // Индекс помнит и удалённое, и служебное из скрытых папок.
            if ("/." in file.path || !file.isFile) continue
            found += Doc(file.path, file.name, false, row.getLong(1), row.getLong(2) * 1000)
        }
    }
    found
}
