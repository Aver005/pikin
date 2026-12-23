package ru.kiviuly.pikin.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.kiviuly.pikin.media.Shot
import java.time.LocalDate

private const val DOUBLE_TAP_MS = 350L

/** Всё, что палец может сделать с лентой. */
class GridActions(
    val tap: (Long) -> Unit,
    val toggleDay: (List<Long>) -> Unit,
    val onlyDay: (List<Long>) -> Unit,
    /** Начало протяжки: возвращает выделение, поверх которого она рисует. */
    val dragStart: () -> Selection,
    val drag: (Selection, List<Long>) -> Unit,
    val open: (Shot) -> Unit,
)

@Composable
fun ShotGrid(model: GalleryModel, shelf: Shelf, active: Boolean, padding: PaddingValues, actions: GridActions, state: LazyGridState = rememberLazyGridState()) {
    // Скрытая вкладка не перерисовывается на каждое касание, догонит при показе.
    var selection by remember { mutableStateOf(model.selection) }
    if (active) selection = model.selection
    LazyVerticalGrid(
        columns = GridCells.Fixed(COLUMNS),
        state = state,
        contentPadding = padding,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
        modifier = Modifier.fillMaxSize().selectByTouch(state, shelf, actions),
    ) {
        shelf.days.forEach { day ->
            item(key = day.date.toString(), span = { GridItemSpan(maxLineSpan) }, contentType = "day") {
                Text(day.title, Modifier.padding(start = 18.dp, top = 14.dp, bottom = 8.dp), Look.Dim, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
            items(day.shots, key = Shot::id, contentType = { "shot" }) { shot ->
                ShotTile(
                    shot = shot,
                    thumbs = model.thumbs,
                    mark = selection.marks[shot.id],
                    zoomable = model.touched == shot.id && shot.id in selection.marks,
                    onTap = { actions.tap(shot.id) },
                    onOpen = { actions.open(shot) },
                )
            }
        }
    }
}

private class Drag(val from: Long, val base: Selection) {
    /** Фото под пальцем. Пока оно то же, перекрашивать нечего. */
    var under: Long? = null
}

/** Один обработчик на всю ленту: тап, двойной тап по дате и протяжка делят одно касание. */
@Composable
private fun Modifier.selectByTouch(state: LazyGridState, shelf: Shelf, actions: GridActions): Modifier {
    val haptics = LocalHapticFeedback.current
    val now by rememberUpdatedState(shelf)
    val act by rememberUpdatedState(actions)
    var drag by remember { mutableStateOf<Drag?>(null) }
    var finger by remember { mutableStateOf(Offset.Zero) }

    fun paint() {
        val move = drag ?: return
        val under = state.keyAt(finger) as? Long ?: return
        if (under == move.under) return
        move.under = under
        act.drag(move.base, now.rows.range(move.from, under))
    }

    // У края экрана лента едет сама, пока палец держат.
    LaunchedEffect(drag) {
        if (drag == null) return@LaunchedEffect
        while (true) {
            withFrameNanos { }
            val height = state.layoutInfo.viewportSize.height
            val edge = height / 7f
            val speed = when {
                finger.y < edge -> (finger.y - edge) / edge
                finger.y > height - edge -> (finger.y - height + edge) / edge
                else -> 0f
            }
            if (speed != 0f) {
                state.scrollBy(speed.coerceIn(-1f, 1f) * height / 60f)
                paint()
            }
        }
    }

    return pointerInput(state) {
        var lastDay: LocalDate? = null
        var lastDayAt = 0L
        awaitEachGesture {
            val down = awaitFirstDown()
            val key = state.keyAt(down.position)
            val day = (key as? String)?.let(LocalDate::parse)
            val released = try {
                withTimeout(viewConfiguration.longPressTimeoutMillis) { waitForUpOrCancellation() ?: return@withTimeout null }
                    ?: return@awaitEachGesture
            } catch (_: PointerEventTimeoutCancellationException) {
                null
            }
            if (released != null) {
                when {
                    key is Long -> act.tap(key)
                    day != null && day == lastDay && released.uptimeMillis - lastDayAt < DOUBLE_TAP_MS -> {
                        lastDay = null
                        act.toggleDay(now.ids[day].orEmpty())
                    }
                    else -> { lastDay = day; lastDayAt = released.uptimeMillis }
                }
                return@awaitEachGesture
            }
            when {
                key is Long -> { drag = Drag(key, act.dragStart()); finger = down.position; paint() }
                day != null -> act.onlyDay(now.ids[day].orEmpty())
                else -> return@awaitEachGesture
            }
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            try {
                // Забираем движение раньше ленты, иначе она начнёт прокручиваться.
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                    change.consume()
                    if (!change.pressed) break
                    finger = change.position
                    paint()
                }
            } finally {
                drag = null
            }
        }
    }
}

private fun LazyGridState.keyAt(at: Offset): Any? {
    val y = at.y + layoutInfo.viewportStartOffset
    return layoutInfo.visibleItemsInfo.firstOrNull {
        y >= it.offset.y && y < it.offset.y + it.size.height && at.x >= it.offset.x && at.x < it.offset.x + it.size.width
    }?.key
}
