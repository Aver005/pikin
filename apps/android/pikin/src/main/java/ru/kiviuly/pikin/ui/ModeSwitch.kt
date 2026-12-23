package ru.kiviuly.pikin.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp

private val CELL = DpSize(42.dp, 38.dp)
private val MODES = listOf(Triple(Mode.Media, Icons.Photo, "Фото и видео"), Triple(Mode.Docs, Icons.Document, "Документы"), Triple(Mode.Text, Icons.Pen, "Текст"))

/** Фото, документы, текст. Точка — там уже что-то выбрано. */
@Composable
fun ModeSwitch(mode: Mode, hasPicks: (Mode) -> Boolean, onMode: (Mode) -> Unit, modifier: Modifier = Modifier) {
    val place by animateFloatAsState(mode.ordinal.toFloat(), spring(dampingRatio = 0.82f, stiffness = 420f), label = "режим")
    Box(modifier.background(Look.Raised, RoundedCornerShape(16.dp)).padding(4.dp)) {
        Box(Modifier.size(CELL).graphicsLayer { translationX = place * CELL.width.toPx() }.background(Look.Ink.copy(alpha = 0.13f), RoundedCornerShape(12.dp)))
        Row(Modifier.selectableGroup()) {
            MODES.forEach { (id, icon, name) ->
                val active = id == mode
                val tint by animateColorAsState(if (active) Look.Ink else Look.Dim, label = name)
                val dot by animateFloatAsState(if (!active && hasPicks(id)) 1f else 0f, label = "выбрано: $name")
                Box(
                    Modifier.size(CELL).clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Tab) { onMode(id) }.semantics { selected = active },
                    Alignment.Center,
                ) {
                    Icon(icon, name, Modifier.size(21.dp), tint)
                    Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(8.dp).graphicsLayer { scaleX = dot; scaleY = dot }.background(Look.Amber, CircleShape))
                }
            }
        }
    }
}
