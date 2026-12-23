package ru.kiviuly.pikin

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.kiviuly.pikin.send.Parcel
import ru.kiviuly.pikin.send.SendJob

/** Отправка мимо галереи: без своего экрана и вопросов, на последний выбранный комп. */
abstract class QuickSendActivity : ComponentActivity() {
    protected abstract suspend fun parcels(computerId: String): List<Parcel>

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val pikin = Pikin.of(this)
        val computer = pikin.computers.state.value.chosen ?: return openGallery("Сначала подключи комп")
        lifecycleScope.launch {
            val parcels = withContext(Dispatchers.IO) { parcels(computer.id) }
            if (parcels.isEmpty()) return@launch openGallery("Не получилось прочитать фото")
            pikin.outbox.add(parcels)
            tell(if (SendJob.start(this@QuickSendActivity)) "Летит на ${computer.name}" else "Открой Pikin, и отправка начнётся")
            finish()
        }
    }

    private fun openGallery(reason: String) {
        tell(reason)
        startActivity(Intent(this, GalleryActivity::class.java))
        finish()
    }

    private fun tell(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
}
