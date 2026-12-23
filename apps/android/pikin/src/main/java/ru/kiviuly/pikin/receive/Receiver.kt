package ru.kiviuly.pikin.receive

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import ru.kiviuly.pikin.Pikin
import ru.kiviuly.pikin.pc.CHUNK
import ru.kiviuly.pikin.pc.Computer
import ru.kiviuly.pikin.pc.Computers
import ru.kiviuly.pikin.pc.Delivery
import ru.kiviuly.pikin.pc.PcLink
import ru.kiviuly.pikin.pc.RelayAccess
import ru.kiviuly.pikin.pc.RelayLink
import ru.kiviuly.pikin.pc.SEALED_CHUNK
import ru.kiviuly.pikin.pc.Seal
import ru.kiviuly.pikin.pc.SealedParcel
import ru.kiviuly.pikin.pc.Tampered
import ru.kiviuly.pikin.pc.To
import ru.kiviuly.pikin.pc.opening
import ru.kiviuly.pikin.pc.sealedSize
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream

private const val TAG = "Pikin"
private const val REMEMBERED = 300
private const val STALE_MS = 8L * 24 * 60 * 60 * 1000

/** Забирает то, что комп приготовил телефону: дома прямо у него, вне дома с сервера. */
class Receiver(private val context: Context, private val computers: Computers) {
    private val prefs = context.getSharedPreferences("pikin-received", Context.MODE_PRIVATE)
    private val turn = Mutex()

    suspend fun collect() = turn.withLock {
        val arrived = ArrayList<Arrival>()
        for (computer in computers.state.value.all) {
            try {
                arrived += fromHome(computer) ?: computer.relay?.let { fromRelay(it) }.orEmpty()
            } catch (stop: CancellationException) {
                throw stop
            } catch (error: Exception) {
                // Сервер чужой и может ответить чем угодно. Ронять из-за этого приложение нельзя.
                Log.w(TAG, "приём с ${computer.name}", error)
            }
        }
        if (arrived.isNotEmpty()) context.announce(arrived)
        dropStale()
    }

    /** `null` — комп дома не отвечает. */
    private suspend fun fromHome(computer: Computer): List<Arrival>? {
        val link = PcLink(computer.cert, computer.token)
        val found = link.reach(computer.addresses) ?: return null
        Pikin.of(context).met(computer, found)
        if (found.waiting == 0) return emptyList()
        return link.outbox(found.address).mapNotNull { delivery ->
            take(delivery) { from, save -> link.download(found.address, delivery.id, from, save) }
                .also { quietly { link.thank(found.address, delivery.id) } }
        }
    }

    private suspend fun fromRelay(access: RelayAccess): List<Arrival> {
        val relay = RelayLink(access)
        return relay.inbox().mapNotNull { parcel ->
            try {
                fromRelay(relay, parcel, Seal(access.secret, parcel.id, To.Phone))
            } catch (error: Tampered) {
                // От повторов она целой не станет, а остальные из-за неё стояли бы.
                Log.w(TAG, "посылка ${parcel.id} испорчена", error)
                draft(parcel.id).delete()
                quietly { relay.remove(parcel.id) }
                null
            }
        }
    }

    private suspend fun fromRelay(relay: RelayLink, parcel: SealedParcel, seal: Seal): Arrival? {
        val delivery = Delivery.of(JSONObject(seal.openLabel(parcel.meta).decodeToString())).copy(id = parcel.id)
        if (sealedSize(delivery.size) != parcel.size) throw Tampered()
        return take(delivery) { from, save ->
            relay.download(parcel.id, from / CHUNK * SEALED_CHUNK) { sealed -> save(seal.opening(delivery.size, from, sealed)) }
        }.also { quietly { relay.remove(parcel.id) } }
    }

    private fun draft(id: String) = File(File(context.filesDir, "incoming").apply { mkdirs() }, id)

    /** Недокачанное, за которым уже никто не вернётся: на сервере посылка живёт неделю. */
    private fun dropStale() {
        val limit = System.currentTimeMillis() - STALE_MS
        draft("").listFiles()?.filter { it.lastModified() < limit }?.forEach(File::delete)
    }

    /** Файл уже у нас. Не дошло «спасибо» — скажем в следующий раз, а человеку сообщить надо сейчас. */
    private suspend fun quietly(say: suspend () -> Unit) = try { say() } catch (error: IOException) { Log.w(TAG, "не поблагодарили", error); Unit }

    /** `null` — этот файл уже приходил: ответ «спасибо» тогда потерялся по дороге. */
    private suspend fun take(delivery: Delivery, download: suspend (Long, (InputStream) -> Unit) -> Unit): Arrival? {
        val done = prefs.getString("done", null).orEmpty().split(' ').filter(String::isNotEmpty)
        if (delivery.id in done) return null
        // Номер пришёл с компа, но именем файла становится здесь, поэтому только безопасные знаки.
        if (!delivery.id.matches(Regex("[A-Za-z0-9_-]{8,64}"))) return null
        val draft = draft(delivery.id)
        val have = draft.length()
        if (have < delivery.size) {
            download(have) { input -> FileOutputStream(draft, true).use { input.copyTo(it) } }
        }
        if (draft.length() != delivery.size) {
            if (draft.length() > delivery.size) draft.delete()
            throw IOException("пришло не целиком: ${delivery.name}")
        }
        val arrival = withContext(Dispatchers.IO) { context.keep(delivery, draft) }
        prefs.edit().putString("done", (listOf(delivery.id) + done).take(REMEMBERED).joinToString(" ")).apply()
        draft.delete()
        return arrival
    }
}
