package ru.kiviuly.pikin.send

import android.content.Context
import android.net.Uri
import java.io.File
import java.util.UUID

/** Место для копий, которые живут до доставки. Не кеш: его Android чистит сам. */
fun Context.keepUntilSent(id: String) = File(File(filesDir, "shared").apply { mkdirs() }, id)

/** Текст едет обычным файлом с пометкой: так у него те же докачка и очередь, что у снимков. */
fun Context.noteParcel(computerId: String, subject: String?, text: String): Parcel {
    val id = UUID.randomUUID().toString()
    val file = keepUntilSent(id).apply { writeText(text) }
    return Parcel(id, computerId, Uri.fromFile(file), "${noteTitle(subject, text)}.txt", System.currentTimeMillis(), note = true)
}
