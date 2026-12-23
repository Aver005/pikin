package ru.kiviuly.pikin.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.kiviuly.pikin.PairResult
import ru.kiviuly.pikin.Pikin
import ru.kiviuly.pikin.media.Shot
import ru.kiviuly.pikin.media.lightSize
import ru.kiviuly.pikin.media.watchLibrary
import ru.kiviuly.pikin.pc.Computer
import ru.kiviuly.pikin.pc.Invite
import ru.kiviuly.pikin.pc.PcLink
import ru.kiviuly.pikin.send.Parcel
import ru.kiviuly.pikin.send.SendJob
import java.util.UUID

enum class Tab { Feed, Albums, Favorites }

sealed interface Notice {
    data class Offline(val computer: Computer, val other: Computer?) : Notice
    data class Pairing(val result: PairResult?) : Notice
}

private const val PRESENCE_EVERY_MS = 8000L

class GalleryModel(app: Application) : AndroidViewModel(app) {
    private val pikin = Pikin.of(app)
    private val prefs = app.getSharedPreferences("pikin", Context.MODE_PRIVATE)
    private var library: Job? = null

    val computers = pikin.computers.state
    val sending = pikin.sender.state
    val thumbs = pikin.thumbs

    /** `null` — ещё читаем память телефона. */
    var shots by mutableStateOf<List<Shot>?>(null)
        private set
    var tab by mutableStateOf(Tab.Feed)
        private set
    var albumId by mutableStateOf<Long?>(null)
        private set
    var favorites by mutableStateOf(prefs.getStringSet(FAVORITES, null).orEmpty().map(String::toLong).toSet())
        private set
    var selection by mutableStateOf(Selection())
        private set
    var lightBrush by mutableStateOf(false)
        private set
    /** Последнее тронутое фото: только на нём видна кнопка просмотра. */
    var touched by mutableStateOf<Long?>(null)
        private set
    var opened by mutableStateOf<Shot?>(null)
    var online by mutableStateOf<Map<String, Boolean>>(emptyMap())
        private set
    var checking by mutableStateOf(false)
        private set
    var notice by mutableStateOf<Notice?>(null)

    private val brush get() = if (lightBrush) Mark.Light else Mark.Full

    fun watch() {
        library?.cancel()
        library = viewModelScope.launch { getApplication<Application>().watchLibrary().collect(::accept) }
    }

    // Удалённые из памяти телефона снимки не должны остаться в выделении.
    private fun accept(fresh: List<Shot>) {
        shots = fresh
        val alive = fresh.mapTo(HashSet(), Shot::id)
        if (selection.marks.keys.any { it !in alive }) selection = Selection(selection.marks.filterKeys { it in alive })
    }

    fun visible(all: List<Shot>): List<Shot> = when {
        albumId != null -> all.filter { it.albumId == albumId }
        tab == Tab.Favorites -> all.filter { it.albumId in favorites }
        else -> all
    }

    fun open(next: Tab) { tab = next; albumId = null }
    fun openAlbum(id: Long?) { albumId = id }

    fun toggleFavorite(id: Long) {
        favorites = if (id in favorites) favorites - id else favorites + id
        prefs.edit().putStringSet(FAVORITES, favorites.mapTo(HashSet(), Long::toString)).apply()
    }

    fun toggleBrush() { lightBrush = !lightBrush }
    fun tap(id: Long) { selection = selection.tap(id, brush); touched = id }
    fun toggleDay(ids: List<Long>) { selection = selection.toggleDay(ids, brush); touched = null }
    fun onlyDay(ids: List<Long>) { selection = selection.only(ids, brush); touched = null }
    fun drag(base: Selection, ids: List<Long>) { selection = base.paint(ids, brush); touched = null }
    fun clearSelection() { selection = Selection(); touched = null }

    fun selectedBytes(): Long {
        val marks = selection.marks
        return shots.orEmpty().sumOf { shot ->
            when (marks[shot.id]) {
                Mark.Full -> shot.size
                Mark.Light -> shot.lightSize()
                null -> 0L
            }
        }
    }

    fun choose(id: String) = pikin.computers.choose(id)

    /** Пока галерея открыта, знаем, кто на связи: отправка не тратит время на поиск. */
    suspend fun watchPresence() {
        while (true) {
            lookAround()
            delay(PRESENCE_EVERY_MS)
        }
    }

    private suspend fun lookAround() = coroutineScope {
        online = computers.value.all.map { pc -> async { pc.id to isOnline(pc) } }.awaitAll().toMap()
    }

    private suspend fun isOnline(computer: Computer): Boolean {
        val found = PcLink(computer.cert, computer.token).reach(computer.addresses) ?: return false
        pikin.computers.refresh(computer.id, found.name, found.addresses)
        return true
    }

    fun send() {
        val computer = computers.value.chosen ?: return
        if (selection.size == 0 || checking) return
        viewModelScope.launch {
            if (online[computer.id] != true) {
                checking = true
                lookAround()
                checking = false
            }
            if (online[computer.id] == true) {
                enqueue(computer)
            } else {
                notice = Notice.Offline(computer, computers.value.all.firstOrNull { online[it.id] == true })
            }
        }
    }

    fun sendTo(computer: Computer) {
        notice = null
        choose(computer.id)
        enqueue(computer)
    }

    private fun enqueue(computer: Computer) {
        val marks = selection.marks
        val chosen = shots.orEmpty().filter { it.id in marks }
        pikin.outbox.add(chosen.map {
            Parcel(UUID.randomUUID().toString(), computer.id, it.uri, it.name, it.takenAt, it.isVideo, marks[it.id] == Mark.Light, chosen.size)
        })
        clearSelection()
        lightBrush = false
        SendJob.start(getApplication())
    }

    fun retry() {
        pikin.sender.seen()
        SendJob.start(getApplication())
    }

    fun dropQueue() {
        pikin.outbox.clear()
        pikin.sender.seen()
    }

    fun queued() = pikin.outbox.state.value.size

    fun landedSeen() = pikin.sender.seen()

    /** Приложение закрыли на полпути: увидели остаток очереди — продолжаем. */
    fun resumeQueue() {
        if (pikin.outbox.next() != null) SendJob.start(getApplication())
    }

    fun pair(link: String) {
        val invite = Invite.parse(Uri.parse(link))
        if (invite == null) {
            notice = Notice.Pairing(PairResult.OldCode)
            return
        }
        notice = Notice.Pairing(null)
        viewModelScope.launch {
            notice = Notice.Pairing(pikin.pair(invite))
            lookAround()
        }
    }

    private companion object { const val FAVORITES = "favorite-albums" }
}
