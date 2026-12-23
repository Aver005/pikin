package ru.kiviuly.pikin.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.min

private const val PHOTO_SIDE = 2560
private const val PHOTO_QUALITY = 85
private const val VIDEO_SIDE = 720
private const val VIDEO_BITS = 2_500_000
private const val AUDIO_BITS = 128_000
private const val BYTES_PER_PIXEL = 0.25
private const val PROGRESS_EVERY_MS = 300L

// Поворот не копируем: при чтении он уже применён, второй раз положит снимок набок.
private val KEPT_TAGS = listOf(
    ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_OFFSET_TIME_ORIGINAL,
    ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL,
)

/** Прикидка для кнопки. Точный вес узнаем только после сжатия. */
fun Shot.lightSize(): Long {
    if (durationMs != null) return min(size, durationMs * (VIDEO_BITS + AUDIO_BITS) / 8 / 1000)
    val shrink = min(1.0, PHOTO_SIDE.toDouble() / max(1, max(width, height)))
    return min(size, (width * shrink * height * shrink * BYTES_PER_PIXEL).toLong())
}

suspend fun Context.lightenPhoto(from: Uri, to: File) = withContext(Dispatchers.IO) {
    val image = ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, from)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val long = max(info.size.width, info.size.height)
        if (long > PHOTO_SIDE) decoder.setTargetSize(info.size.width * PHOTO_SIDE / long, info.size.height * PHOTO_SIDE / long)
    }
    to.outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, PHOTO_QUALITY, it) }
    image.recycle()
    runCatching {
        val source = contentResolver.openInputStream(from)!!.use(::ExifInterface)
        ExifInterface(to).apply {
            KEPT_TAGS.forEach { tag -> source.getAttribute(tag)?.let { setAttribute(tag, it) } }
            saveAttributes()
        }
    }
    Unit
}

/** Перекодирует видео на телефоне. Библиотека требует главный поток, сама работает в своём. */
@androidx.annotation.OptIn(UnstableApi::class)
suspend fun Context.lightenVideo(from: Uri, to: File, onShare: (Float) -> Unit) = withContext(Dispatchers.Main) {
    var finished = {}
    suspendCancellableCoroutine { waiting ->
        val encoder = DefaultEncoderFactory.Builder(this@lightenVideo)
            .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(VIDEO_BITS).build())
            .build()
        val transformer = Transformer.Builder(this@lightenVideo)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setEncoderFactory(encoder)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, result: ExportResult) { finished(); waiting.resume(Unit) }
                override fun onError(composition: Composition, result: ExportResult, error: ExportException) { finished(); waiting.resumeWithException(error) }
            })
            .build()
        val effects = Effects(emptyList(), listOf(Presentation.createForShortSide(VIDEO_SIDE)))
        transformer.start(EditedMediaItem.Builder(MediaItem.fromUri(from)).setEffects(effects).build(), to.path)
        val watch = launch {
            val percent = ProgressHolder()
            while (true) {
                delay(PROGRESS_EVERY_MS)
                if (transformer.getProgress(percent) == Transformer.PROGRESS_STATE_AVAILABLE) onShare(percent.progress / 100f)
            }
        }
        waiting.invokeOnCancellation { mainExecutor.execute(transformer::cancel) }
        finished = { watch.cancel() }
    }
}
