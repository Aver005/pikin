package ru.kiviuly.pikin.docs

import android.content.Context
import android.content.Intent
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider

/** Даёт чужой программе прочитать один файл, который попросили открыть. Отдельный класс, чтобы не спорить с root. */
class DocsProvider : FileProvider()

fun Context.openDoc(doc: Doc): Boolean {
    val uri = FileProvider.getUriForFile(this, "$packageName.pikin.docs", doc.file)
    val type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(doc.name.substringAfterLast('.', "").lowercase()) ?: "*/*"
    val open = Intent(Intent.ACTION_VIEW).setDataAndType(uri, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    return runCatching { startActivity(open) }.isSuccess
}
