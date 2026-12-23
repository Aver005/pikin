package ru.kiviuly.pikin.ui

import android.content.SharedPreferences
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.text.TextRange
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

private const val DRAFT = "note-draft"
private const val PAUSE_MS = 400L

/** Поле для быстрого текста. Недописанное переживает закрытие приложения. */
class NoteModel(private val prefs: SharedPreferences, scope: CoroutineScope) {
    val field = TextFieldState(prefs.getString(DRAFT, null).orEmpty())
    val isReady get() = field.text.isNotBlank()

    /** Последнее отправленное: поле очищается, но передумать можно. */
    var sent by mutableStateOf<String?>(null)
        private set

    init {
        scope.launch {
            snapshotFlow { field.text.toString() }.collectLatest { text ->
                // Пишем, когда человек остановился, а не на каждую букву.
                delay(PAUSE_MS)
                prefs.edit().putString(DRAFT, text).apply()
            }
        }
    }

    fun take(): String = field.text.toString().also {
        sent = it
        field.clearText()
    }

    fun bringBack() {
        field.setTextAndPlaceCursorAtEnd(sent ?: return)
        sent = null
    }

    /** Вставляет туда, где курсор, вместо выделенного. */
    fun paste(text: String) = field.edit {
        val (from, to) = selection.min to selection.max
        replace(from, to, text)
        selection = TextRange(from + text.length)
    }

    fun selectAll(): String {
        field.edit { selection = TextRange(0, length) }
        return field.text.toString()
    }
}
