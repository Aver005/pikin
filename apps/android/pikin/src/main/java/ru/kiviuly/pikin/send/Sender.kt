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
import ru.kiviuly.pikin.media.lightenPhoto
import ru.kiviuly.pikin.media.lightenVideo
import ru.kiviuly.pikin.pc.Computer
import ru.kiviuly.pikin.pc.Computers
import ru.kiviuly.pikin.pc.Label
import ru.kiviuly.pikin.pc.PcLink
import ru.kiviuly.pikin.pc.PcRefused
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

sealed interface Sending {
    data object Idle : Sending
    data class Flying(val done: Int, val total: Int, val share: Float) : Sending
    data class Landed(val count: Int) : Sending
    /** Дальше без человека никак. Очередь цела. */
    data class Stuck(val computer: String, val reason: Reason) : Sending
}

enum class Reason { Silent, Stranger, DiskFull }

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
        while (true) {
            val parcel = outbox.next()
            if (parcel == null) {
                sending.value = if (done > 0) Sending.Landed(done) else Sending.Idle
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
                Outcome.Gone -> Log.w(TAG, "снимка больше нет: ${parcel.name}")
                Outcome.Silent -> return stop(computer, Reason.Silent)
                Outcome.Stranger -> return stop(computer, Reason.Stranger)
                Outcome.DiskFull -> return stop(computer, Reason.DiskFull)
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

    private fun stop(computer: Computer, reason: Reason): Boolean {
        sending.value = Sending.Stuck(computer.name, reason)
        return false
    }

    private enum class Outcome { Delivered, Gone, Silent, Stranger, DiskFull }

    private suspend fun deliver(parcel: Parcel, computer: Computer, onShare: (Float) -> Unit): Outcome {
        val link = PcLink(computer.cert, computer.token)
        try {
            val cargo = pack(parcel, onShare)
            var failures = 0
            var reached = 0L
            while (failures < PAUSES.size) {
                try {
                    val found = link.reach(computers.current(computer).addresses)
                    if (found != null) {
                        computers.refresh(computer.id, found.name, found.addresses)
                        val before = link.progress(found.address, parcel.id)
                        if (before.done) return Outcome.Delivered
                        // Продвинулись с прошлого раза — значит, связь живая, счёт неудач заново.
                        if (before.received > reached) failures = 0
                        reached = before.received
                        val label = Label(cargo.name, cargo.size, parcel.takenAt, parcel.batchSize, parcel.note)
                        val after = withContext(Dispatchers.IO) { cargo.open() }.use { input ->
                            withContext(Dispatchers.IO) { input.skipNBytes(before.received) }
                            link.send(found.address, parcel.id, label, before.received, input) { onShare(it.toFloat() / cargo.size) }
                        }
                        if (after.done) return Outcome.Delivered
                    }
                } catch (error: FileNotFoundException) {
                    throw error
                } catch (error: PcRefused) {
                    Log.w(TAG, "посылка ${parcel.id}", error)
                    if (error.status == 401) return Outcome.Stranger
                    if (error.status == 507) return Outcome.DiskFull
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
