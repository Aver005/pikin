package ru.kiviuly.pikin.ui

enum class Mark { Full, Light }

/** Что выделено и как уйдёт. Кисть [Mark] красит только то, чего коснулась. */
data class Selection(val marks: Map<Long, Mark> = emptyMap()) {
    val size get() = marks.size

    /** Повторный тап той же кистью снимает, другой — перекрашивает. */
    fun tap(id: Long, brush: Mark) = Selection(if (marks[id] == brush) marks - id else marks + (id to brush))

    /** Весь день добавляется к выделенному. Уже выделенное не перекрашиваем, целиком выделенный день снимаем. */
    fun toggleDay(ids: List<Long>, brush: Mark): Selection {
        val fresh = ids.filter { it !in marks }
        return Selection(if (fresh.isEmpty()) marks - ids.toSet() else marks + fresh.associateWith { brush })
    }

    fun only(ids: List<Long>, brush: Mark) = Selection(ids.associateWith { brush })

    /** Протяжка тоже только добавляет: выделенное раньше уйдёт так, как его выделили. */
    fun paint(ids: List<Long>, brush: Mark) = Selection(marks + ids.filter { it !in marks }.associateWith { brush })
}

/** Где какое фото стоит в сетке. Нужен протяжке, чтобы понимать ряды. */
class GridMap(days: List<List<Long>>, columns: Int) {
    private val order = days.flatten()
    private val place = order.withIndex().associate { (index, id) -> id to index }
    private val rowOf = HashMap<Long, Int>()

    init {
        var row = 0
        days.forEach { day ->
            day.chunked(columns).forEach { chunk ->
                chunk.forEach { rowOf[it] = row }
                row++
            }
        }
    }

    /** В пределах ряда — от фото до фото, при уходе вниз или вверх — целые ряды. */
    fun range(from: Long, to: Long): List<Long> {
        val (a, b) = (rowOf[from] ?: return emptyList()) to (rowOf[to] ?: return emptyList())
        if (a != b) return order.filter { rowOf.getValue(it) in minOf(a, b)..maxOf(a, b) }
        val (start, end) = place.getValue(from) to place.getValue(to)
        return order.subList(minOf(start, end), maxOf(start, end) + 1)
    }
}

/** Что где лежит в ленте: группы с заголовками и ряды внутри. */
class TouchMap(val sections: Map<String, List<Long>>, columns: Int) {
    val rows = GridMap(sections.values.toList(), columns)
}
