package ru.kiviuly.pikin

import android.app.Activity
import android.os.Bundle
import android.widget.Toast
import ru.kiviuly.pikin.ui.putInClipboard

/** Нажали на уведомление с текстом: кладём его в буфер ещё раз и исчезаем. */
class CopyActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        intent.getStringExtra(TEXT)?.let {
            putInClipboard(it)
            Toast.makeText(this, "Скопировано", Toast.LENGTH_SHORT).show()
        }
        finish()
    }

    companion object { const val TEXT = "text" }
}
