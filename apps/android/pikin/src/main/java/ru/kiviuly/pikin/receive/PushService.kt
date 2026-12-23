package ru.kiviuly.pikin.receive

import android.app.ForegroundServiceStartNotAllowedException
import android.content.Intent
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import ru.kiviuly.pikin.Pikin

private const val SHORT_WORK_MS = 15_000L

/** Сигнал «проснись». Что прилетело, узнаём сами у компа или сервера. */
class PushService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        try {
            startForegroundService(Intent(this, ReceiveService::class.java))
        } catch (_: ForegroundServiceStartNotAllowedException) {
            // Служба не разрешена. Мелочь успеем забрать прямо здесь, крупное докачаем позже.
            runBlocking { withTimeoutOrNull(SHORT_WORK_MS) { Pikin.of(this@PushService).receiver.collect() } }
        }
    }

    override fun onNewToken(token: String) = runBlocking { Pikin.of(this@PushService).pushes.register() }
}
