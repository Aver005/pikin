package ru.kiviuly.pikin

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import ru.kiviuly.pikin.media.Thumbs
import ru.kiviuly.pikin.pc.Computer
import ru.kiviuly.pikin.pc.Computers
import ru.kiviuly.pikin.pc.Invite
import ru.kiviuly.pikin.pc.PcLink
import ru.kiviuly.pikin.pc.PcRefused
import ru.kiviuly.pikin.receive.Pushes
import ru.kiviuly.pikin.receive.Receiver
import ru.kiviuly.pikin.send.Outbox
import ru.kiviuly.pikin.send.Sender
import java.io.IOException
import java.util.UUID

enum class PairResult { Paired, OldCode, NotFound }

/** Общие части на всё приложение: экран и фоновая отправка смотрят в одну очередь. */
class Pikin private constructor(private val context: Context) {
    val computers = Computers(context)
    val outbox = Outbox(context)
    val sender = Sender(context, outbox, computers)
    val thumbs = Thumbs(context)

    val receiver = Receiver(context, computers)
    val pushes = Pushes(context, computers)

    /** Комп ответил дома: запоминаем, как он теперь зовётся и как искать его издалека. */
    suspend fun met(computer: Computer, found: PcLink.Found) {
        computers.refresh(computer.id, found.name, found.addresses)
        if (found.relayMark == computer.relay?.mark) return
        val relay = found.relayMark?.let { PcLink(computer.cert, computer.token).relay(found.address, it) }
        computers.setRelay(computer.id, relay)
        pushes.register()
    }

    suspend fun pair(invite: Invite): PairResult {
        val link = PcLink(invite.cert)
        // До связки ключа ещё нет, поэтому живой адрес находим самой попыткой.
        for (address in invite.addresses) {
            try {
                val answer = link.pair(address, invite.code, phoneId(), phoneName())
                computers.add(Computer(invite.id, answer.getString("name"), invite.addresses, invite.cert, answer.getString("token")))
                return PairResult.Paired
            } catch (refused: PcRefused) {
                return PairResult.OldCode
            } catch (silent: IOException) {
                continue
            }
        }
        return PairResult.NotFound
    }

    private fun phoneId(): String {
        val prefs = context.getSharedPreferences("pikin", Context.MODE_PRIVATE)
        return prefs.getString("phone", null) ?: UUID.randomUUID().toString().also { prefs.edit().putString("phone", it).apply() }
    }

    private fun phoneName() = Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME) ?: Build.MODEL

    companion object {
        // Хранит только контекст приложения, он живёт столько же, сколько процесс.
        @SuppressLint("StaticFieldLeak")
        @Volatile private var shared: Pikin? = null

        fun of(context: Context) = shared ?: synchronized(this) {
            shared ?: Pikin(context.applicationContext).also { shared = it }
        }
    }
}
