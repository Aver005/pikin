package ru.kiviuly.pikin.ui

import android.content.Intent
import android.graphics.ImageDecoder
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.kiviuly.pikin.media.Shot
import ru.kiviuly.pikin.media.Thumbs
import kotlin.math.max

private const val SCREEN_SIDE = 2400

/** Фото на весь экран. Сначала показываем превью, чтобы не было чёрной паузы. */
@Composable
fun Viewer(shot: Shot, thumbs: Thumbs, onClose: () -> Unit) {
    val context = LocalContext.current
    BackHandler(onBack = onClose)
    val image by produceState<ImageBitmap?>(thumbs.ready(shot), shot.id) {
        if (shot.isVideo) return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, shot.uri)) { decoder, info, _ ->
                    decoder.setTargetSampleSize((max(info.size.width, info.size.height) / SCREEN_SIDE).coerceAtLeast(1))
                }.asImageBitmap()
            }.getOrNull()
        } ?: value
    }
    Box(
        Modifier.fillMaxSize().background(Color.Black).clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Закрыть", onClick = onClose),
        Alignment.Center,
    ) {
        image?.let { Image(it, shot.name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        if (shot.isVideo) {
            Box(
                Modifier.size(76.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)).clickable(onClickLabel = "Смотреть") {
                    val play = Intent(Intent.ACTION_VIEW).setDataAndType(shot.uri, "video/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    runCatching { context.startActivity(play) }
                },
                Alignment.Center,
            ) { Icon(Icons.Play, "Смотреть видео", Modifier.size(34.dp), Color.White) }
        }
    }
}
