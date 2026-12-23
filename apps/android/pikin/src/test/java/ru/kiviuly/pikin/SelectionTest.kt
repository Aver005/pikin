package ru.kiviuly.pikin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.kiviuly.pikin.docs.Doc
import ru.kiviuly.pikin.docs.FileType
import ru.kiviuly.pikin.send.noteTitle
import ru.kiviuly.pikin.ui.GridMap
import ru.kiviuly.pikin.ui.Mark.Full
import ru.kiviuly.pikin.ui.Mark.Light
import ru.kiviuly.pikin.ui.Selection
import ru.kiviuly.pikin.ui.TouchMap
import ru.kiviuly.pikin.ui.clock
import ru.kiviuly.pikin.ui.exactWeight
import ru.kiviuly.pikin.ui.moment
import ru.kiviuly.pikin.ui.title
import ru.kiviuly.pikin.ui.weight
import java.time.LocalDate

class SelectionTest {
    private val today = (0L..6L).toList()
    private val yesterday = (7L..15L).toList()
    private val grid = GridMap(listOf(today, yesterday), columns = 4)

    @Test fun `кисть красит только новое`() {
        val before = Selection().tap(1, Full).tap(2, Full)
        val after = before.tap(3, Light).tap(4, Full)
        assertEquals(mapOf(1L to Full, 2L to Full, 3L to Light, 4L to Full), after.marks)
    }

    @Test fun `тап той же кистью снимает, другой перекрашивает`() {
        val one = Selection().tap(1, Full)
        assertEquals(Light, one.tap(1, Light).marks[1])
        assertEquals(0, one.tap(1, Full).size)
    }

    @Test fun `день добавляется и не перекрашивает выделенное`() {
        val day = Selection().tap(1, Full).tap(7, Full).toggleDay(today, Light)
        assertEquals(Full, day.marks[1])
        assertEquals(Light, day.marks[0])
        assertEquals(Full, day.marks[7])
        assertEquals(setOf(7L), day.toggleDay(today, Full).marks.keys)
    }

    @Test fun `удержание даты оставляет только её`() {
        assertEquals(yesterday.toSet(), Selection().tap(1, Full).only(yesterday, Full).marks.keys)
    }

    @Test fun `протяжка не перекрашивает выделенное раньше`() {
        val after = Selection().tap(1, Full).paint(listOf(0, 1, 2), Light)
        assertEquals(mapOf(1L to Full, 0L to Light, 2L to Light), after.marks)
    }

    @Test fun `протяжка вбок берёт кусок ряда`() {
        assertEquals(listOf(1L, 2L, 3L), grid.range(1, 3))
        assertEquals(listOf(1L, 2L, 3L), grid.range(3, 1))
    }

    @Test fun `протяжка вниз берёт целые ряды, и через границу дня тоже`() {
        assertEquals((0L..6L).toList(), grid.range(1, 5))
        assertEquals((4L..10L).toList(), grid.range(5, 8))
        assertEquals((4L..10L).toList(), grid.range(8, 5))
    }

    @Test fun `вес всегда помещается в кнопку`() {
        assertEquals("4,2 МБ", weight(4_200_000))
        assertEquals("48 МБ", weight(48_000_000))
        assertEquals("1,2 ГБ", weight(1_200_000_000))
        for (bytes in listOf(1L, 9_949_999L, 9_950_000L, 999_499_999L, 999_500_000L, 99_600_000_000L)) assertTrue(weight(bytes), weight(bytes).length <= 7)
    }

    @Test fun `даты и длительность читаются по-человечески`() {
        val now = LocalDate.of(2026, 12, 23)
        assertEquals("Сегодня", now.title(now))
        assertEquals("Вчера", now.minusDays(1).title(now))
        assertEquals("3 декабря", LocalDate.of(2026, 12, 3).title(now))
        assertEquals("3 декабря 2025", LocalDate.of(2025, 12, 3).title(now))
        assertEquals("0:09", clock(9_400))
        assertEquals("1:02:05", clock(3_725_000))
    }

    @Test fun `заметка получает понятное имя`() {
        assertEquals("Список дел", noteTitle("Список дел", "молоко"))
        assertEquals("Купить молоко", noteTitle(null, "\n  Купить молоко\nи хлеб"))
        assertEquals("habr.com ru articles 1", noteTitle("", "https://habr.com/ru/articles/1"))
        assertEquals("Заметка", noteTitle(null, "???"))
        assertTrue(noteTitle(null, "слово ".repeat(40)).length <= 49)
    }

    @Test fun `документ не спутать со снимком`() {
        val docs = listOf("/storage/a.pdf", "/storage/b.pdf", "/storage/Папка/a.pdf").map { Doc(it, it, false, 1, 0).id }
        assertTrue(docs.all { it < 0 })
        assertEquals(3, docs.toSet().size)
    }

    @Test fun `вид файла узнаётся по имени`() {
        assertEquals(FileType.Pdf, FileType.of("Договор.PDF"))
        assertEquals(FileType.App, FileType.of("pikin.v2.apk"))
        assertEquals(FileType.Other, FileType.of("README"))
    }

    @Test fun `в списке документов протяжка берёт строки подряд`() {
        val touch = TouchMap(mapOf("сегодня" to listOf(-1L, -2L), "вчера" to listOf(-3L, -4L)), columns = 1)
        assertEquals(listOf(-2L, -3L), touch.rows.range(-3, -2))
    }

    @Test fun `время изменения`() {
        val zone = java.time.ZoneOffset.UTC
        val today = LocalDate.of(2026, 12, 23)
        fun at(text: String) = java.time.Instant.parse(text).toEpochMilli()
        assertEquals("сегодня, 9:05", moment(at("2026-12-23T09:05:00Z"), today, zone))
        assertEquals("3 декабря", moment(at("2026-12-03T09:05:00Z"), today, zone))
        assertEquals("1 КБ", exactWeight(12))
    }
}
