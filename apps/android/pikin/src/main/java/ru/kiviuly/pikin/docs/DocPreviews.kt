package ru.kiviuly.pikin.docs

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.media.ThumbnailUtils
import android.os.ParcelFileDescriptor
import android.util.LruCache
import android.util.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val SIDE = 168
private const val KEPT = 300

/** Что видно, не открывая файл: снимок, первая страница PDF, значок из APK. */
class DocPreviews(private val context: Context) {
    private val memory = LruCache<String, ImageBitmap>(KEPT)
    private val lane = Dispatchers.IO.limitedParallelism(3)

    private val Doc.key get() = "$path:$changedAt"

    fun ready(doc: Doc): ImageBitmap? = memory[doc.key]

    /** `null` — показать нечего, хватит знака по виду файла. */
    suspend fun load(doc: Doc): ImageBitmap? = ready(doc) ?: withContext(lane) {
        // Битый или запароленный файл — не повод падать.
        runCatching { draw(doc) }.getOrNull()?.asImageBitmap()?.also { memory.put(doc.key, it) }
    }

    private fun draw(doc: Doc): Bitmap? = when (doc.type) {
        FileType.Image -> ThumbnailUtils.createImageThumbnail(doc.file, Size(SIDE, SIDE), null)
        FileType.Video -> ThumbnailUtils.createVideoThumbnail(doc.file, Size(SIDE, SIDE), null)
        FileType.Pdf -> firstPage(doc)
        FileType.App -> appIcon(doc)
        else -> null
    }

    private fun firstPage(doc: Doc): Bitmap = PdfRenderer(ParcelFileDescriptor.open(doc.file, ParcelFileDescriptor.MODE_READ_ONLY)).use { pdf ->
        pdf.openPage(0).use { page ->
            // Страница прозрачная, без белого листа чёрный текст пропал бы на тёмном фоне.
            createBitmap(SIDE, SIDE * page.height / page.width).apply { eraseColor(Color.WHITE) }
                .also { page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }
        }
    }

    private fun appIcon(doc: Doc): Bitmap? {
        val app = context.packageManager.getPackageArchiveInfo(doc.path, 0)?.applicationInfo ?: return null
        app.sourceDir = doc.path
        app.publicSourceDir = doc.path
        return app.loadIcon(context.packageManager).toBitmap(SIDE, SIDE)
    }
}
