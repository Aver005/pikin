package ru.kiviuly.pikin.media

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.database.ContentObserver
import android.database.Cursor
import android.os.Bundle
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

/** Самый свежий снимок, для быстрой отправки мимо галереи. */
fun Context.latestShot(): Shot? = readLibrary(limit = 1).firstOrNull()

private fun Context.readLibrary(limit: Int? = null): List<Shot> {
    val kinds = "${FileColumns.MEDIA_TYPE} IN (${FileColumns.MEDIA_TYPE_IMAGE}, ${FileColumns.MEDIA_TYPE_VIDEO})"
    val query = Bundle().apply {
        putString(ContentResolver.QUERY_ARG_SQL_SELECTION, kinds)
        if (limit != null) {
            putStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS, arrayOf(MediaColumns.DATE_ADDED, MediaColumns._ID))
            putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, ContentResolver.QUERY_SORT_DIRECTION_DESCENDING)
            putInt(ContentResolver.QUERY_ARG_LIMIT, limit)
        }
    }
    val shots = ArrayList<Shot>()
    contentResolver.query(FILES, COLUMNS, query, null)?.use { row -> while (row.moveToNext()) shots += row.toShot() }
    return shots.sortedByDescending(Shot::takenAt)
}

private fun Cursor.toShot(): Shot {
    val id = getLong(0)
    val video = getInt(1) == FileColumns.MEDIA_TYPE_VIDEO
    val table = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    return Shot(
        id = id,
        uri = ContentUris.withAppendedId(table, id),
        name = getString(2) ?: "$id",
        // У скриншотов и картинок из чатов даты съёмки часто нет.
        takenAt = getLong(3).takeIf { it > 0 } ?: (getLong(4) * 1000),
        size = getLong(5),
        width = getInt(6),
        height = getInt(7),
        albumId = getLong(8),
        album = getString(9) ?: "Память телефона",
        durationMs = if (video) getLong(10) else null,
    )
}
