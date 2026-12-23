package ru.kiviuly.pikin.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.kiviuly.pikin.media.Shot
import ru.kiviuly.pikin.media.Thumbs

@Composable
fun ShotTile(shot: Shot, thumbs: Thumbs, mark: Mark?, zoomable: Boolean, onTap: () -> Unit, onOpen: () -> Unit) {
    val image by produceState(thumbs.ready(shot), shot.id) { if (value == null) value = thumbs.load(shot) }
    // Готовое показываем сразу: мигать при прокрутке назад незачем.
    val instant = remember(shot.id) { image != null }
    val fade by animateFloatAsState(if (image != null || instant) 1f else 0f, tween(180), label = "превью")
    val squeeze by animateFloatAsState(if (mark == null) 0f else 1f, label = "выделение")
    val color = if (mark == Mark.Light) Look.Light else Look.Amber

    Box(
        Modifier
            .aspectRatio(1f)
            .background(if (mark == null) Look.Raised else color.copy(alpha = 0.34f).compositeOver(Look.Ground))
            .semantics(mergeDescendants = true) {
                contentDescription = if (shot.isVideo) "Видео ${shot.name}" else "Фото ${shot.name}"
                selected = mark != null
                onClick { onTap(); true }
            },
    ) {
        image?.let {
            Image(
                bitmap = it,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    scaleX = 1f - 0.16f * squeeze
                    scaleY = scaleX
                    shape = RoundedCornerShape(12.dp * squeeze)
                    clip = squeeze > 0f
                    alpha = fade
                },
            )
        }
        shot.durationMs?.let {
            Text(
                clock(it),
                Modifier.align(Alignment.BottomEnd).padding(if (mark == null) 6.dp else 13.dp),
                style = TextStyle(Color.White, 11.sp, FontWeight.SemiBold, shadow = Shadow(Color.Black, blurRadius = 6f)),
            )
        }
        if (mark != null) {
            val (icon, tint) = if (mark == Mark.Light) Icons.Feather to Look.OnLight else Icons.Check to Look.OnAmber
            Box(Modifier.padding(5.dp).size(22.dp).background(color, CircleShape), Alignment.Center) {
                Icon(icon, null, Modifier.size(14.dp), tint)
            }
        }
        if (zoomable) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(2.dp).size(36.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)).clickable(onClickLabel = "Открыть крупно", onClick = onOpen),
                Alignment.Center,
            ) { Icon(Icons.Zoom, "Открыть крупно", Modifier.size(17.dp), Color.White) }
        }
    }
}
