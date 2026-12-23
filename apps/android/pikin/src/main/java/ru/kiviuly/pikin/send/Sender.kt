package ru.kiviuly.pikin.send

import android.content.Context
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import ru.kiviuly.pikin.Pikin
import ru.kiviuly.pikin.media.lightenPhoto
import ru.kiviuly.pikin.media.lightenVideo
import ru.kiviuly.pikin.pc.Computer
import ru.kiviuly.pikin.pc.Computers
import ru.kiviuly.pikin.pc.Label
import ru.kiviuly.pikin.pc.PcLink
import ru.kiviuly.pikin.pc.PcRefused
import ru.kiviuly.pikin.pc.RelayAccess
import ru.kiviuly.pikin.pc.RelayLink
import ru.kiviuly.pikin.pc.Seal
import ru.kiviuly.pikin.pc.To
import ru.kiviuly.pikin.pc.sealedSize
import ru.kiviuly.pikin.pc.sealing
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

sealed interface Sending {
    data object Idle : Sending
    data class Flying(val done: Int, val total: Int, val share: Float) : Sending
    /** [stored] — отдали серверу: комп заберёт, когда будет на связи. */
    data class Landed(val count: Int, val stored: Boolean) : Sending
    /** Дальше без человека никак. Очередь цела. */
    data class Stuck(val computer: String, val reason: Reason) : Sending
}

enum class Reason { Silent, Stranger, DiskFull, RelayFull, TooBig }

// После обрыва комп до 10 секунд держит файл за старым подключением, меньше ждать нет смысла.
private val PAUSES = longArrayOf(1000, 2000, 4000, 6000)
private const val TAG = "Pikin"

/** Разбирает очередь по одной посылке. Кто его запустил, экран или система, ему всё равно. */
class Sender(private val context: Context, private val outbox: Outbox, private val computers: Computers) {
    private val sending = MutableStateFlow<Sending>(Sending.Idle)
    val state = sending.asStateFlow()

    /** Возвращает `true`, когда очередь пуста, и `false`, когда нужен человек. */
    suspend fun run(): Boolean = try {
        work()
    } finally {
        // Система остановила работу на полпути: «в полёте» остаться нельзя, иначе новую не начнут.
        sending.update { if (it is Sending.Flying) Sending.Idle else it }
    }

    private suspend fun work(): Boolean {
        var done = 0
        var stored = false
        while (true) {
            val parcel = outbox.next()
            if (parcel == null) {
                sending.value = if (done > 0) Sending.Landed(done, stored) else Sending.Idle
                // Добавили в последний миг, когда нас ещё считали занятыми: идём на новый круг.
                if (outbox.next() == null) return true
                continue
            }
            val computer = computers.state.value.all.firstOrNull { it.id == parcel.computerId }
            if (computer == null) {
                finish(parcel)
                continue
            }
            val total = done + outbox.state.value.size
            sending.value = Sending.Flying(done, total, 0f)
            when (deliver(parcel, computer) { sending.value = Sending.Flying(done, total, it) }) {
                Outcome.Delivered -> done++
                Outcome.Stored -> { done++; stored = true }
                Outcome.Gone -> Log.w(TAG, "снимка больше нет: ${parcel.name}")
                Outcome.Silent -> return stop(computer, Reason.Silent)
                Outcome.Stranger -> return stop(computer, Reason.Stranger)
                Outcome.DiskFull -> return stop(computer, Reason.DiskFull)
                Outcome.RelayFull -> return stop(computer, Reason.RelayFull)
                Outcome.TooBig -> return stop(computer, Reason.TooBig)
            }
            finish(parcel)
        }
    }

    private fun finish(parcel: Parcel) {
        outbox.remove(parcel.id)
        parcel.workFile().delete()
        // Копия из «Поделиться» своё отслужила. Смотрим на папку, а не на вид ссылки:
        // документы хозяина приходят такими же ссылками, и их трогать нельзя.
        val file = parcel.uri.path?.let(::File)
        if (parcel.uri.scheme == "file" && file?.parentFile == File(context.filesDir, "shared")) file.delete()
    }

    fun seen() { sending.value = Sending.Idle }

    /** Убирает посылку, на которой встали, чтобы пошли остальные. */
    fun skip() {
        outbox.next()?.let(::finish)
        seen()
    }

    private fun stop(computer: Computer, reason: Reason): Boolean {
        sending.value = Sending.Stuck(computer.name, reason)
        return false
    }

    private enum class Outcome { Delivered, Stored, Gone, Silent, Stranger, DiskFull, RelayFull, TooBig }

    private suspend fun deliver(parcel: Parcel, computer: Computer, onShare: (Float) -> Unit): Outcome {
        val link = PcLink(computer.cert, computer.token)
        try {
            val cargo = pack(parcel, onShare)
            var failures = 0
            var reached = 0L
            while (failures < PAUSES.size) {
                try {
                    val label = Label(cargo.name, cargo.size, parcel.takenAt, parcel.batchSize, parcel.note)
                    val now = computers.current(computer)
                    val found = link.reach(now.addresses)
                    if (found != null) {
                        pikin().met(now, found)
                        val before = link.progress(found.address, parcel.id)
                        if (before.done) return Outcome.Delivered
                        // Продвинулись с прошлого раза — значит, связь живая, счёт неудач заново.
                        if (before.received > reached) failures = 0
                        reached = before.received
                        val after = withContext(Dispatchers.IO) { cargo.open() }.use { input ->
                            withContext(Dispatchers.IO) { input.skipNBytes(before.received) }
                            link.send(found.address, parcel.id, label, before.received, input) { onShare(it.toFloat() / cargo.size) }
                        }
                        if (after.done) return Outcome.Delivered
                    } else if (now.relay != null) {
                        val before = sendAway(now.relay, parcel, cargo, label, onShare)
                        if (before == null) return Outcome.Stored
                        if (before > reached) failures = 0
                        reached = before
                    }
                } catch (error: FileNotFoundException) {
                    throw error
                } catch (error: PcRefused) {
                    Log.w(TAG, "посылка ${parcel.id}", error)
                    if (error.status == 401) return Outcome.Stranger
                    if (error.status == 507) return if (error.code == "full") Outcome.RelayFull else Outcome.DiskFull
                    if (error.status == 413) return Outcome.TooBig
                } catch (error: IOException) {
                    Log.w(TAG, "посылка ${parcel.id}, неудача ${failures + 1}", error)
                }
                delay(PAUSES[failures++])
            }
            return Outcome.Silent
        } catch (error: FileNotFoundException) {
            // Снимок удалили, пока он ждал очереди.
            return Outcome.Gone
        } catch (error: SecurityException) {
            return Outcome.Gone
        }
    }

    /** Через сервер. `null` — конверт там целиком, иначе сколько байт дошло в прошлый раз. */
    private suspend fun sendAway(access: RelayAccess, parcel: Parcel, cargo: Cargo, label: Label, onShare: (Float) -> Unit): Long? {
        val relay = RelayLink(access)
        val seal = Seal(access.secret, parcel.id, To.Pc)
        val size = sealedSize(cargo.size)
        val before = relay.uploaded(parcel.id)
        if (before < size) {
            withContext(Dispatchers.IO) { seal.sealing(cargo.size, before, cargo.open) }.use { sealed ->
                relay.upload(parcel.id, seal.sealLabel(label.toJson().toString().toByteArray()), size, before, sealed) { onShare(it.toFloat() / size) }
            }
        }
        return null
    }

    private fun pikin() = Pikin.of(context)

    private fun Computers.current(computer: Computer) = state.value.all.firstOrNull { it.id == computer.id } ?: computer

    private class Cargo(val name: String, val size: Long, val open: () -> java.io.InputStream)

    private suspend fun pack(parcel: Parcel, onShare: (Float) -> Unit): Cargo {
        val original = original(parcel)
        if (!parcel.light) return original
        val light = parcel.workFile()
        if (!light.exists() && !squeeze(parcel, light, onShare)) {
            // Пустой файл — пометка «шлём оригинал». Передумать нельзя: половина уже могла улететь.
            light.createNewFile()
        }
        // Мелкое фото после сжатия бывает тяжелее, тогда честнее отдать оригинал.
        if (light.length() == 0L || light.length() >= original.size) return original
        val name = "${parcel.name.substringBeforeLast('.')}.${if (parcel.isVideo) "mp4" else "jpg"}"
        return Cargo(name, light.length(), light::inputStream)
    }

    private suspend fun squeeze(parcel: Parcel, into: File, onShare: (Float) -> Unit): Boolean {
        val draft = File("${into.path}.tmp")
        return try {
            if (parcel.isVideo) context.lightenVideo(parcel.uri, draft, onShare) else context.lightenPhoto(parcel.uri, draft)
            draft.renameTo(into)
        } catch (stop: CancellationException) {
            throw stop
        } catch (error: Exception) {
            Log.w(TAG, "не сжалось, шлём оригинал: ${parcel.name}", error)
            false
        } finally {
            draft.delete()
        }
    }

    private suspend fun original(parcel: Parcel): Cargo = withContext(Dispatchers.IO) {
        // Размер берём у самого файла: в списке Android он иногда устаревший.
        val size = context.contentResolver.openFileDescriptor(parcel.uri, "r")?.use { it.statSize } ?: throw FileNotFoundException()
        Cargo(parcel.name, size) { context.contentResolver.openInputStream(parcel.uri) ?: throw FileNotFoundException() }
    }

    // Не в кеше: Android чистит его сам, а пересжатый файл не совпал бы с уже отправленной половиной.
    private fun Parcel.workFile() = File(File(context.filesDir, "light").apply { mkdirs() }, id)
}
