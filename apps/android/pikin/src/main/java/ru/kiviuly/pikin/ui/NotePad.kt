package ru.kiviuly.pikin.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** Низ экрана с учётом клавиатуры: панель и поле поднимаются вместе с ней. */
val bottomEdge @Composable get() = WindowInsets.navigationBars.union(WindowInsets.ime)

private const val COPIED_MS = 1300L

/** Просто поле: вставил или напечатал, отправил. */
@Composable
fun NotePad(note: NoteModel, active: Boolean) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalFocusManager.current
    LaunchedEffect(active) {
        if (active) {
            // Клавиатура выезжает после смены режима, иначе обе анимации спотыкаются.
            delay(FADE_MS.toLong())
            focus.requestFocus()
        } else {
            keyboard.clearFocus()
        }
    }
    Box(Modifier.fillMaxSize().windowInsetsPadding(bottomEdge).padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 82.dp)) {
        BasicTextField(
            state = note.field,
            modifier = Modifier.fillMaxSize().focusRequester(focus),
            textStyle = LocalTextStyle.current.copy(color = Look.Ink, fontSize = 18.sp, lineHeight = 27.sp),
            cursorBrush = SolidColor(Look.Amber),
            decorator = { field ->
                if (note.field.text.isEmpty()) Text("Напиши или вставь", color = Look.Dim, fontSize = 18.sp, lineHeight = 27.sp)
                field()
            },
        )
        AnimatedVisibility(note.sent != null && note.field.text.isEmpty(), Modifier.align(Alignment.BottomStart), fadeIn(), fadeOut()) {
            Text(
                "Вернуть отправленное",
                Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = note::bringBack).padding(vertical = 12.dp),
                Look.Amber, fontSize = 15.sp, fontWeight = FontWeight.Medium,
            )
        }
    }
}

/** Вставить и скопировать одним нажатием. Стоят на месте вкладок. */
@Composable
fun NoteTools(note: NoteModel) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    if (copied) LaunchedEffect(Unit) { delay(COPIED_MS); copied = false }

    Row(Modifier.shadow(12.dp, BAR_SHAPE).height(BAR_HEIGHT).background(Look.Raised, BAR_SHAPE).padding(6.dp)) {
        NoteTool(Icons.Paste, "Вставить", true) { context.clipboardText()?.let(note::paste) }
        NoteTool(if (copied) Icons.Check else Icons.Copy, "Копировать", note.isReady) {
            context.putInClipboard(note.selectAll())
            copied = true
        }
    }
}

@Composable
private fun NoteTool(icon: ImageVector, name: String, enabled: Boolean, onClick: () -> Unit) {
    val color = if (enabled) Look.Ink else Look.Dim.copy(alpha = 0.6f)
    Row(
        Modifier.fillMaxHeight().clip(RoundedCornerShape(14.dp)).clickable(enabled, onClick = onClick).padding(horizontal = 11.dp),
        Arrangement.spacedBy(7.dp),
        Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(19.dp), color)
        Text(name, color = color, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}
