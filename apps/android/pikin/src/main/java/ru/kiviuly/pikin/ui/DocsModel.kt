package ru.kiviuly.pikin.ui

import android.app.Application
import android.content.Context
import android.os.Environment
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.kiviuly.pikin.docs.Doc
import ru.kiviuly.pikin.docs.DocPreviews
import ru.kiviuly.pikin.docs.STORAGE
import ru.kiviuly.pikin.docs.folderName
import ru.kiviuly.pikin.docs.readFolder
import ru.kiviuly.pikin.docs.recentDocs
import java.io.File
import java.time.LocalDate

class DocSection(val key: String, val title: String?, val docs: List<Doc>)

/** Готовый список. [path] есть у папки, у «Недавних» его нет. */
class DocShelf(val path: String?, val folders: List<Doc>, val sections: List<DocSection>, val closed: Boolean = false) {
    val touch = TouchMap(sections.associate { it.key to it.docs.map(Doc::id) }, columns = 1)
    val isEmpty get() = folders.isEmpty() && sections.all { it.docs.isEmpty() }
}

/** Проводник: недавние документы, папки и избранные папки. */
class DocsModel(private val app: Application, private val scope: CoroutineScope) {
    private val prefs = app.getSharedPreferences("pikin", Context.MODE_PRIVATE)
    private var reading: Job? = null

    val previews = DocPreviews(app)

    /** Всё, что показывали: по номеру из выделения находим сам файл. */
    val known = HashMap<Long, Doc>()

    var allowed by mutableStateOf(false)
        private set
    var tab by mutableStateOf(Tab.Feed)
        private set
    var recent by mutableStateOf<DocShelf?>(null)
        private set
    var folder by mutableStateOf<DocShelf?>(null)
        private set
    var favorites by mutableStateOf(prefs.getStringSet(FAVORITES, null).orEmpty().toSet())
        private set
    val deep get() = tab == Tab.Albums && folder?.path.let { it != null && it != STORAGE }

    /** Файлы меняют и мимо нас, поэтому перечитываем при каждом возвращении. */
    fun refresh() {
        allowed = Environment.isExternalStorageManager()
        if (!allowed) return
        scope.launch {
            val docs = app.recentDocs()
            recent = withContext(Dispatchers.Default) { DocShelf(null, emptyList(), docs.byDay()) }.also(::remember)
        }
        openFolder(folder?.path ?: STORAGE)
    }

    fun open(next: Tab) {
        if (next == tab && next == Tab.Albums) openFolder(STORAGE)
        tab = next
    }

    fun openFolder(path: String) {
        reading?.cancel()
        reading = scope.launch {
            val docs = readFolder(path)
            val (folders, files) = docs.orEmpty().partition(Doc::isFolder)
            folder = DocShelf(path, folders, listOf(DocSection("files", null, files)), closed = docs == null).also(::remember)
        }
    }

    /** Из избранного папка открывается во вкладке папок: оттуда можно идти дальше и вверх. */
    fun openFavorite(path: String) {
        openFolder(path)
        tab = Tab.Albums
    }

    fun up() = openFolder(folder?.path?.substringBeforeLast('/') ?: STORAGE)

    fun toggleFavorite(path: String) {
        favorites = if (path in favorites) favorites - path else favorites + path
        prefs.edit().putStringSet(FAVORITES, favorites).apply()
    }

    fun favoriteFolders(): List<Doc> = favorites.sortedBy { folderName(it).lowercase() }.map { Doc(it, folderName(it), true, 0, File(it).lastModified()) }

    private fun remember(shelf: DocShelf) = shelf.sections.forEach { section -> section.docs.associateByTo(known, Doc::id) }

    private fun List<Doc>.byDay(): List<DocSection> {
        val today = LocalDate.now()
        return groupBy { dayOf(it.changedAt) }.map { (day, docs) -> DocSection(day.toString(), day.title(today), docs) }
    }

    private companion object { const val FAVORITES = "favorite-folders" }
}
