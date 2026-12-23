package ru.kiviuly.pikin.media

import android.net.Uri

/** Фото или видео из памяти телефона. */
data class Shot(
    val id: Long,
    val uri: Uri,
    val name: String,
    val takenAt: Long,
    val size: Long,
    val width: Int,
    val height: Int,
    val albumId: Long,
    val album: String,
    /** Длина видео. У фото её нет. */
    val durationMs: Long?,
) {
    val isVideo get() = durationMs != null
}

/** Память телефона целиком. [byId] избавляет от перебора тысяч снимков ради десятка выделенных. */
class Library(val shots: List<Shot>) {
    val byId = shots.associateBy(Shot::id)
    val albums = shots.albums()
}

data class Album(val id: Long, val name: String, val cover: Shot, val count: Int)

private fun List<Shot>.albums(): List<Album> = groupBy(Shot::albumId)
    .map { (id, shots) -> Album(id, shots.first().album, shots.first(), shots.size) }
