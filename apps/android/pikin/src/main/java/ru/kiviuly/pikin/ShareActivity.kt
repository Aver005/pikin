package ru.kiviuly.pikin

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.kiviuly.pikin.send.Parcel
import ru.kiviuly.pikin.send.SendJob
import java.io.File
import java.util.UUID

/** «Поделиться» из любого приложения: без вопросов на последний выбранный комп. */
class ShareActivity : ComponentActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val pikin = Pikin.of(this)
        val computer = pikin.computers.state.value.chosen
        if (computer == null) {
            tell("Сначала подключи комп")
            startActivity(Intent(this, GalleryActivity::class.java))
            return finish()
        }
        val uris = shared()
        if (uris.isEmpty()) return finish()
        lifecycleScope.launch {
            val parcels = withContext(Dispatchers.IO) { uris.mapNotNull { copy(it, computer.id, uris.size) } }
            if (parcels.isEmpty()) {
                tell("Не получилось прочитать")
            } else {
                pikin.outbox.add(parcels)
                tell(if (SendJob.start(this@ShareActivity)) "Летит на ${computer.name}" else "Открой Pikin, и отправка начнётся")
            }
            finish()
        }
    }

    private fun shared(): List<Uri> = when (intent.action) {
        Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
        Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        else -> emptyList()
    }

    // Чужое приложение даёт читать файл, только пока открыт этот экран. Отсюда копия, и не в кеше: его чистят.
    private fun copy(uri: Uri, computerId: String, count: Int): Parcel? = runCatching {
        val id = UUID.randomUUID().toString()
        val file = File(File(filesDir, "shared").apply { mkdirs() }, id)
        contentResolver.openInputStream(uri)!!.use { input -> file.outputStream().use(input::copyTo) }
        val name = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "photo.jpg"
        val video = contentResolver.getType(uri)?.startsWith("video/") == true
        Parcel(id, computerId, Uri.fromFile(file), name, System.currentTimeMillis(), video, light = false, count)
    }.getOrNull()

    private fun tell(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
}
