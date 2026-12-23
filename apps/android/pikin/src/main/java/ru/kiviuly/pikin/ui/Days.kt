package ru.kiviuly.pikin.ui

import ru.kiviuly.pikin.media.Shot
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class Day(val date: LocalDate, val title: String, val shots: List<Shot>)

const val COLUMNS = 4

/** Готовая к показу полка. [place] — вкладка и альбом, для которых она собрана. */
class Shelf(val place: Pair<Tab, Long?>, val days: List<Day>) {
    val ids = days.associate { day -> day.date to day.shots.map(Shot::id) }
    val rows = GridMap(ids.values.toList(), COLUMNS)
}

private val RUSSIAN = Locale.forLanguageTag("ru")
private val THIS_YEAR = DateTimeFormatter.ofPattern("d MMMM", RUSSIAN)
private val OTHER_YEAR = DateTimeFormatter.ofPattern("d MMMM yyyy", RUSSIAN)

fun List<Shot>.byDays(today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): List<Day> =
    groupBy { Instant.ofEpochMilli(it.takenAt).atZone(zone).toLocalDate() }
        .map { (date, shots) -> Day(date, date.title(today), shots) }

fun LocalDate.title(today: LocalDate): String = when {
    this == today -> "Сегодня"
    this == today.minusDays(1) -> "Вчера"
    year == today.year -> format(THIS_YEAR)
    else -> format(OTHER_YEAR)
}

/** Не длиннее шести знаков: под них рассчитана кнопка, и число её не двигает. */
fun weight(bytes: Long): String {
    val mb = bytes / 1_000_000.0
    fun number(value: Double, digits: Int) = String.format(RUSSIAN, "%.${digits}f", value)
    return when {
        mb < 9.95 -> "${number(maxOf(mb, 0.1), 1)} МБ"
        mb < 999.5 -> "${number(mb, 0)} МБ"
        mb < 99_500 -> "${number(mb / 1000, 1)} ГБ"
        else -> "${number(mb / 1000, 0)} ГБ"
    }
}

fun clock(ms: Long): String {
    val seconds = ms / 1000
    val (hours, minutes) = seconds / 3600 to seconds / 60 % 60
    val tail = String.format(Locale.ROOT, "%02d", seconds % 60)
    return if (hours > 0) "$hours:${String.format(Locale.ROOT, "%02d", minutes)}:$tail" else "$minutes:$tail"
}
