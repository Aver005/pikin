package ru.kiviuly.pikin.media

import android.content.ContentUris
import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.MediaStore.Files.FileColumns
import android.provider.MediaStore.MediaColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

private val FILES = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)

private val COLUMNS = arrayOf(
    MediaColumns._ID, FileColumns.MEDIA_TYPE, MediaColumns.DISPLAY_NAME, MediaColumns.DATE_TAKEN, MediaColumns.DATE_MODIFIED,
    MediaColumns.SIZE, MediaColumns.WIDTH, MediaColumns.HEIGHT, MediaColumns.BUCKET_ID, MediaColumns.BUCKET_DISPLAY_NAME, MediaColumns.DURATION,
)

/** Все снимки, свежие сверху. Новый снимок или удаление обновляют список сами. */
fun Context.watchLibrary(): Flow<Library> = callbackFlow {
    val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) { trySend(Unit) }
    }
    contentResolver.registerContentObserver(FILES, true, observer)
    trySend(Unit)
    awaitClose { contentResolver.unregisterContentObserver(observer) }
}.conflate().map { Library(readLibrary()) }.flowOn(Dispatchers.IO)

private fun Context.readLibrary(): List<Shot> {
    val kinds = "${FileColumns.MEDIA_TYPE} IN (${FileColumns.MEDIA_TYPE_IMAGE}, ${FileColumns.MEDIA_TYPE_VIDEO})"
    val shots = ArrayList<Shot>()
    contentResolver.query(FILES, COLUMNS, kinds, null, null)?.use { row ->
        while (row.moveToNext()) {
            val id = row.getLong(0)
            val video = row.getInt(1) == FileColumns.MEDIA_TYPE_VIDEO
            val table = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            shots += Shot(
                id = id,
                uri = ContentUris.withAppendedId(table, id),
                name = row.getString(2) ?: "$id",
                // У скриншотов и картинок из чатов даты съёмки часто нет.
                takenAt = row.getLong(3).takeIf { it > 0 } ?: (row.getLong(4) * 1000),
                size = row.getLong(5),
                width = row.getInt(6),
                height = row.getInt(7),
                albumId = row.getLong(8),
                album = row.getString(9) ?: "Память телефона",
                durationMs = if (video) row.getLong(10) else null,
            )
        }
    }
    return shots.sortedByDescending(Shot::takenAt)
}
