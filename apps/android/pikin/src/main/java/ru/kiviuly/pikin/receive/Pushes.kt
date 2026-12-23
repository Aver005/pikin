package ru.kiviuly.pikin.receive

import android.content.Context
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.suspendCancellableCoroutine
import ru.kiviuly.pikin.BuildConfig
import ru.kiviuly.pikin.pc.Computers
import ru.kiviuly.pikin.pc.RelayLink
import java.io.IOException
import kotlin.coroutines.resume

/** Адрес телефона для пробуждения. Сборка без ключей Firebase работает, просто не просыпается сама. */
class Pushes(context: Context, private val computers: Computers) {
    private val prefs = context.getSharedPreferences("pikin", Context.MODE_PRIVATE)
    private val ready = BuildConfig.FIREBASE_APP.isNotEmpty()

    init {
        if (ready && FirebaseApp.getApps(context).isEmpty()) {
            val options = FirebaseOptions.Builder()
                .setApplicationId(BuildConfig.FIREBASE_APP)
                .setApiKey(BuildConfig.FIREBASE_KEY)
                .setProjectId(BuildConfig.FIREBASE_PROJECT)
                .setGcmSenderId(BuildConfig.FIREBASE_SENDER)
                .build()
            FirebaseApp.initializeApp(context, options)
        }
    }

    /** Сообщает адрес серверам всех компов. Кому уже сообщали тот же, пропускаем. */
    suspend fun register() {
        val token = (if (ready) token() else null) ?: return
        for (relay in computers.state.value.all.mapNotNull { it.relay }) {
            val known = "push-${relay.link}"
            if (prefs.getString(known, null) == token) continue
            try {
                RelayLink(relay).setPush(token)
                prefs.edit().putString(known, token).apply()
            } catch (error: IOException) {
                Log.w("Pikin", "адрес для пушей не записался", error)
            }
        }
    }

    // Без сервисов Google на телефоне адреса не будет, и это не ошибка.
    private suspend fun token(): String? = suspendCancellableCoroutine { waiting ->
        FirebaseMessaging.getInstance().token.addOnCompleteListener { waiting.resume(if (it.isSuccessful) it.result else null) }
    }
}
