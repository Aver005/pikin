package ru.kiviuly.pikin.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context

private val Context.clipboard get() = getSystemService(ClipboardManager::class.java)

/** `null` — буфер пуст или в нём не текст. */
fun Context.clipboardText(): String? =
    clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()?.takeIf(String::isNotEmpty)

fun Context.putInClipboard(text: String) = clipboard.setPrimaryClip(ClipData.newPlainText("Pikin", text))
