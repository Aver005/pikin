package ru.kiviuly.pikin.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.kiviuly.pikin.PairResult
import ru.kiviuly.pikin.Pikin
import ru.kiviuly.pikin.media.Library
import ru.kiviuly.pikin.media.Shot
import ru.kiviuly.pikin.media.lightSize
import ru.kiviuly.pikin.media.watchLibrary
import ru.kiviuly.pikin.pc.Computer
import ru.kiviuly.pikin.pc.Invite
import ru.kiviuly.pikin.pc.PcLink
import ru.kiviuly.pikin.pc.PcRefused
import ru.kiviuly.pikin.pc.RelayLink
import ru.kiviuly.pikin.send.Parcel
import ru.kiviuly.pikin.send.SendJob
import ru.kiviuly.pikin.send.noteParcel
import java.io.IOException
import java.util.UUID

/** В документах те же вкладки читаются как «Недавние», «Папки» и «Избранное». */
enum class Tab { Feed, Albums, Favorites }

enum class Mode { Media, Docs, Text }

enum class Presence(val isReachable: Boolean, val words: String?) {
    Online(true, null),
    /** Не рядом, но включён: файлы пойдут через сервер. */
    Away(true, "через интернет"),
    /** Выключен, но есть сервер: файлы дождутся его там. */
    Asleep(false, "спит, файлы дождутся"),
    Silent(false, "не в сети"),
    Stranger(false, "не узнаёт телефон"),
}

sealed interface Notice {
    data class Offline(val computer: Computer, val other: Computer?) : Notice
    /** На компе забыли этот телефон. */
    data class Forgotten(val computer: Computer) : Notice
    data class Pairing(val result: PairResult?) : Notice
}

private const val PRESENCE_EVERY_MS = 8000L

class GalleryModel(app: Application) : AndroidViewModel(app) {
    private val pikin = Pikin.of(app)
    private val prefs = app.getSharedPreferences("pikin", Context.MODE_PRIVATE)
    private var watching: Job? = null
    private var albumId: Long? = null
    private var openingAlbum: Job? = null
    private var sortingFavorites: Job? = null

    val computers = pikin.computers.state
    val sending = pikin.sender.state
    val thumbs = pikin.thumbs
    val docs = DocsModel(app, viewModelScope)
    val note = NoteModel(prefs, viewModelScope)

    var mode by mutableStateOf(Mode.Media)
        private set

    /** `null` — ещё читаем память телефона. */
    var library by mutableStateOf<Library?>(null)
        private set
    /** Полки собираем заранее, в фоне: переключение вкладок ничего не ждёт. */
    var feed by mutableStateOf<Shelf?>(null)
        private set
    var favoriteFeed by mutableStateOf<Shelf?>(null)
        private set
    /** Открытый альбом. Появляется уже собранным. */
    var album by mutableStateOf<Shelf?>(null)
        private set
    var tab by mutableStateOf(Tab.Feed)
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
    var presence by mutableStateOf<Map<String, Presence>>(emptyMap())
        private set
    var checking by mutableStateOf(false)
        private set
    var notice by mutableStateOf<Notice?>(null)

    private val brush get() = if (lightBrush) Mark.Light else Mark.Full

    fun watch() {
        watching?.cancel()
        watching = viewModelScope.launch { getApplication<Application>().watchLibrary().collect(::accept) }
    }

    // Удалённые из памяти телефона снимки не должны остаться в выделении.
    private suspend fun accept(fresh: Library) {
        val sorted = shelf(fresh.shots)
        library = fresh
        feed = sorted
        sortFavorites()
        albumId?.let(::openAlbum)
        val alive = selection.marks.filterKeys { it < 0 || it in fresh.byId }
        if (alive.size != selection.size) selection = Selection(alive)
    }

    /** Повторный тап по «Альбомам» выходит из открытого альбома к списку. */
    fun open(next: Tab) {
        if (next == tab && next == Tab.Albums) closeAlbum()
        tab = next
    }

    fun openAlbum(id: Long) {
        albumId = id
        openingAlbum?.cancel()
        openingAlbum = viewModelScope.launch { album = shelf(library?.shots.orEmpty()) { it.albumId == id } }
    }

    fun closeAlbum() {
        openingAlbum?.cancel()
        albumId = null
        album = null
    }

    private fun sortFavorites() {
        val chosen = favorites
        sortingFavorites?.cancel()
        sortingFavorites = viewModelScope.launch { favoriteFeed = shelf(library?.shots.orEmpty()) { it.albumId in chosen } }
    }

    private suspend fun shelf(shots: List<Shot>, fits: (Shot) -> Boolean = { true }) =
        withContext(Dispatchers.Default) { Shelf(shots.filter(fits).byDays()) }

    fun toggleFavorite(id: Long) {
        favorites = if (id in favorites) favorites - id else favorites + id
        prefs.edit().putStringSet(FAVORITES, favorites.mapTo(HashSet(), Long::toString)).apply()
        sortFavorites()
    }

    fun show(next: Mode) { mode = next; touched = null }

    /** Выбрано ли что-то в этом режиме. Номера документов отрицательные. */
    fun hasPicks(where: Mode) = where != Mode.Text && selection.marks.keys.any { (it < 0) == (where == Mode.Docs) }

    fun toggleBrush() { lightBrush = !lightBrush }
    fun tap(id: Long, brush: Mark = this.brush) { selection = selection.tap(id, brush); touched = id }
    fun toggleDay(ids: List<Long>, brush: Mark = this.brush) { selection = selection.toggleDay(ids, brush); touched = null }
    fun onlyDay(ids: List<Long>, brush: Mark = this.brush) { selection = selection.only(ids, brush); touched = null }
    fun drag(base: Selection, ids: List<Long>, brush: Mark = this.brush) { selection = base.paint(ids, brush); touched = null }
    fun clearSelection() { selection = Selection(); touched = null }

    fun selectedBytes(): Long = selection.marks.entries.sumOf { (id, mark) ->
        if (id < 0) return@sumOf docs.known[id]?.size ?: 0L
        val shot = library?.byId?.get(id) ?: return@sumOf 0L
        if (mark == Mark.Light) shot.lightSize() else shot.size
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
        presence = computers.value.all.map { pc -> async { pc.id to look(pc) } }.awaitAll().toMap()
    }

    private suspend fun look(computer: Computer): Presence = try {
        val found = PcLink(computer.cert, computer.token).reach(computer.addresses)
        if (found != null) pikin.met(computer, found)
        val away = if (found == null) computer.relay?.let { RelayLink(it).state() } else null
        if ((found?.waiting ?: away?.waiting ?: 0) > 0) viewModelScope.launch { pikin.receiver.collect() }
        when {
            found != null -> Presence.Online
            away == null -> Presence.Silent
            away.pcOnline -> Presence.Away
            else -> Presence.Asleep
        }
    } catch (refused: PcRefused) {
        Presence.Stranger
    } catch (error: IOException) {
        Presence.Silent
    }

    val canSend get() = if (mode == Mode.Text) note.isReady else selection.size > 0

    /** Шлёт то, что на экране: в режиме текста — текст, иначе всё выделенное. */
    fun send() {
        val computer = computers.value.chosen ?: return
        if (!canSend || checking) return
        viewModelScope.launch {
            if (presence[computer.id]?.isReachable != true) {
                checking = true
                lookAround()
                checking = false
            }
            when (presence[computer.id]) {
                Presence.Online, Presence.Away -> enqueue(computer)
                Presence.Asleep -> reachable()?.let { notice = Notice.Offline(computer, it) } ?: enqueue(computer)
                Presence.Stranger -> notice = Notice.Forgotten(computer)
                else -> notice = Notice.Offline(computer, reachable())
            }
        }
    }

    private fun reachable() = computers.value.all.firstOrNull { presence[it.id]?.isReachable == true }

    fun sendTo(computer: Computer) {
        notice = null
        choose(computer.id)
        viewModelScope.launch { enqueue(computer) }
    }

    private suspend fun enqueue(computer: Computer) {
        if (mode == Mode.Text) {
            val text = note.take()
            pikin.outbox.add(listOf(withContext(Dispatchers.IO) { getApplication<Application>().noteParcel(computer.id, null, text) }))
        } else {
            pikin.outbox.add(pack(computer))
            clearSelection()
            lightBrush = false
        }
        SendJob.start(getApplication())
    }

    private fun pack(computer: Computer): List<Parcel> {
        val marks = selection.marks
        val shots = marks.keys.mapNotNull { library?.byId?.get(it) }.sortedBy(Shot::takenAt)
        val files = marks.keys.mapNotNull { docs.known[it] }
        val count = shots.size + files.size
        return files.map { Parcel(UUID.randomUUID().toString(), computer.id, Uri.fromFile(it.file), it.name, it.changedAt, batchSize = count) } +
            shots.map { Parcel(UUID.randomUUID().toString(), computer.id, it.uri, it.name, it.takenAt, it.isVideo, marks[it.id] == Mark.Light, count) }
    }

    fun retry() {
        pikin.sender.seen()
        SendJob.start(getApplication())
    }

    fun skip() {
        pikin.sender.skip()
        resumeQueue()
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
