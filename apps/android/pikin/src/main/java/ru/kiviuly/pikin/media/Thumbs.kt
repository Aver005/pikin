package ru.kiviuly.pikin.media

import android.content.Context
import android.os.CancellationSignal
import android.util.LruCache
import android.util.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

private const val SIDE = 320
private const val MEMORY_SHARE = 6

/** Превью из готового кеша Android: оригиналы на десятки мегабайт ради плитки не читаем. */
class Thumbs(private val context: Context) {
    private val memory = object : LruCache<Long, ImageBitmap>((Runtime.getRuntime().maxMemory() / 1024 / MEMORY_SHARE).toInt()) {
        override fun sizeOf(key: Long, value: ImageBitmap) = value.width * value.height * 4 / 1024
    }
    // Больше четырёх сразу только мешают друг другу и прокрутке.
    private val lane = Dispatchers.IO.limitedParallelism(4)

    fun ready(shot: Shot): ImageBitmap? = memory[shot.id]

    suspend fun load(shot: Shot): ImageBitmap? = ready(shot) ?: withContext(lane) {
        suspendCancellableCoroutine { waiting ->
            val stop = CancellationSignal()
            waiting.invokeOnCancellation { stop.cancel() }
            val image = runCatching { context.contentResolver.loadThumbnail(shot.uri, Size(SIDE, SIDE), stop).asImageBitmap() }.getOrNull()
            image?.let { memory.put(shot.id, it) }
            if (waiting.isActive) waiting.resume(image)
        }
    }
}
