package ru.kiviuly.pikin

import ru.kiviuly.pikin.media.latestShot
import ru.kiviuly.pikin.send.Parcel
import java.util.UUID

/** Пункт меню значка: снял и сразу кинул на комп, не открывая галерею. */
class LatestActivity : QuickSendActivity() {
    override suspend fun parcels(computerId: String): List<Parcel> {
        // Без доступа к фото Android вернёт пустой список, и откроется галерея с просьбой о доступе.
        val shot = latestShot() ?: return emptyList()
        return listOf(Parcel(UUID.randomUUID().toString(), computerId, shot.uri, shot.name, shot.takenAt, shot.isVideo, light = false, batchSize = 1))
    }
}
