package ru.kiviuly.pikin.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.kiviuly.pikin.send.Sending

private val HEIGHT = 60.dp
private val TAB_WIDTH = 48.dp
private val SHAPE = RoundedCornerShape(20.dp)
private val TABS = mapOf(
    Mode.Media to listOf(Triple(Tab.Feed, Icons.Feed, "Лента"), Triple(Tab.Albums, Icons.Folder, "Альбомы"), Triple(Tab.Favorites, Icons.Star, "Избранное")),
    Mode.Docs to listOf(Triple(Tab.Feed, Icons.Recent, "Недавние"), Triple(Tab.Albums, Icons.Folder, "Папки"), Triple(Tab.Favorites, Icons.Star, "Избранное")),
)

@Composable
fun BottomBar(
    mode: Mode,
    tab: Tab,
    onTab: (Tab) -> Unit,
    light: Boolean,
    onLight: () -> Unit,
    send: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth().padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Tabs(mode, tab, onTab)
        Spacer(Modifier.weight(1f))
        // Документы не сжимаем, поэтому рядом с ними пера нет.
        AnimatedVisibility(mode == Mode.Media, enter = fadeIn() + scaleIn(initialScale = 0.8f), exit = fadeOut() + scaleOut(targetScale = 0.8f)) {
            val fill by animateColorAsState(if (light) Look.Light else Look.Raised, label = "сжатие")
            Box(
                Modifier.shadow(12.dp, SHAPE).size(HEIGHT).clip(SHAPE).background(fill).clickable(role = Role.Switch, onClick = onLight).semantics { selected = light },
                Alignment.Center,
            ) { Icon(Icons.Feather, "Сжатие", tint = if (light) Look.OnLight else Look.Dim) }
        }
        send()
    }
}

@Composable
private fun Tabs(mode: Mode, tab: Tab, onTab: (Tab) -> Unit) {
    val tabs = TABS.getValue(mode)
    val place by animateFloatAsState(tabs.indexOfFirst { it.first == tab }.toFloat(), spring(dampingRatio = 0.82f, stiffness = 420f), label = "выделение вкладки")
    Box(Modifier.shadow(12.dp, SHAPE).height(HEIGHT).background(Look.Raised, SHAPE).padding(6.dp)) {
        // Сдвигаем при отрисовке: выделение плывёт ровно, даже когда рядом собирается лента.
        Box(
            Modifier.width(TAB_WIDTH).fillMaxHeight().graphicsLayer { translationX = place * TAB_WIDTH.toPx() }
                .background(Look.Ink.copy(alpha = 0.13f), RoundedCornerShape(14.dp)),
        )
        Row(Modifier.selectableGroup()) {
            tabs.forEach { (id, icon, name) ->
                val active = id == tab
                val tint by animateColorAsState(if (active) Look.Ink else Look.Dim, label = name)
                Box(
                    Modifier.width(TAB_WIDTH).fillMaxHeight().clip(RoundedCornerShape(14.dp))
                        .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Tab) { onTab(id) }.semantics { selected = active },
                    Alignment.Center,
                ) { Crossfade(icon, label = "значок вкладки") { Icon(it, name, tint = tint) } }
            }
        }
    }
}

/** Ширина постоянная: число внутри растёт, а кнопка под пальцем стоит на месте. */
@Composable
fun SendButton(weight: String?, checking: Boolean, sending: Sending, onSend: () -> Unit, onDetails: () -> Unit) {
    val flying = sending as? Sending.Flying
    val landed = sending is Sending.Landed && weight == null
    val lit = weight != null || flying != null || landed
    val caption = weight ?: flying?.takeIf { it.total > 1 }?.let { "${it.done + 1} из ${it.total}" }
    val fill by animateColorAsState(if (lit) Look.Amber else Look.Raised, label = "готовность")
    val tint by animateColorAsState(if (lit) Look.OnAmber else Look.Dim, label = "значок")
    val lift by animateDpAsState(if (caption != null) (-9).dp else 0.dp, label = "место под вес")
    val words by animateFloatAsState(if (caption != null) 1f else 0f, label = "вес")

    Box(
        Modifier.shadow(12.dp, SHAPE).width(88.dp).height(HEIGHT).clip(SHAPE).background(fill)
            .combinedClickable(role = Role.Button, onLongClickLabel = "Подробности и выбор компа", onLongClick = onDetails, onClick = onSend),
        Alignment.Center,
    ) {
        Box(Modifier.offset(y = lift), Alignment.Center) {
            when {
                checking -> CircularProgressIndicator(Modifier.size(24.dp), tint, 2.5.dp)
                flying != null && weight == null -> {
                    CircularProgressIndicator({ flying.share }, Modifier.size(26.dp), tint, 3.dp, tint.copy(alpha = 0.25f))
                }
                else -> Icon(if (landed) Icons.Check else Icons.Send, if (landed) "Долетело" else "Отправить", Modifier.size(26.dp), tint)
            }
        }
        Text(
            caption.orEmpty(),
            Modifier.align(Alignment.BottomCenter).padding(bottom = 7.dp).graphicsLayer { alpha = words },
            tint, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
        )
    }
}
