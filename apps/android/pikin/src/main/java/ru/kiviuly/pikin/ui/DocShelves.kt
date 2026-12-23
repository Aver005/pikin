package ru.kiviuly.pikin.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.kiviuly.pikin.docs.Doc
import ru.kiviuly.pikin.docs.STORAGE
import ru.kiviuly.pikin.docs.crumbs
import ru.kiviuly.pikin.docs.folderName
import ru.kiviuly.pikin.docs.openDoc

/** Проводник. Жесты те же, что в галерее: тап, протяжка, двойной тап по дате. */
@Composable
fun DocShelves(model: GalleryModel, shown: Boolean, onAllow: () -> Unit) {
    val docs = model.docs
    if (!docs.allowed) return FilesAccess(onAllow)
    // Сжимать документы нечем, поэтому кисть сюда не достаёт.
    val actions = remember(model) {
        GridActions(
            { model.tap(it, Mark.Full) }, { model.toggleDay(it, Mark.Full) }, { model.onlyDay(it, Mark.Full) }, { model.selection },
            { base, ids -> model.drag(base, ids, Mark.Full) },
        )
    }
    Box(Modifier.fillMaxSize()) {
        Layer(docs.tab == Tab.Feed) { active -> docs.recent?.let { DocList(model, it, shown && active, actions, "Документов пока нет") } }
        Layer(docs.tab == Tab.Albums) { active -> docs.folder?.let { Folders(model, it, shown && active, actions) } }
        Layer(docs.tab == Tab.Favorites) { FavoriteFolders(docs) }
    }
}

@Composable
private fun Folders(model: GalleryModel, folder: DocShelf, active: Boolean, actions: GridActions) {
    // Помнит прокрутку каждой папки: вышел назад — список там же.
    val places = rememberSaveableStateHolder()
    Column(Modifier.fillMaxSize()) {
        Crumbs(folder.path ?: STORAGE, model.docs::openFolder)
        AnimatedContent(
            targetState = folder,
            contentKey = DocShelf::path,
            transitionSpec = {
                val side = if (targetState.path.orEmpty().length >= initialState.path.orEmpty().length) 1 else -1
                (fadeIn(tween(FADE_MS)) + slideInHorizontally(tween(FADE_MS)) { side * it / 7 }) togetherWith
                    (fadeOut(tween(FADE_MS)) + slideOutHorizontally(tween(FADE_MS)) { -side * it / 7 })
            },
            label = "папка",
        ) { now ->
            places.SaveableStateProvider(now.path.orEmpty()) {
                DocList(model, now, active, actions, if (now.closed) "Android не пускает в эту папку" else "Папка пустая")
            }
        }
    }
}

@Composable
private fun Crumbs(path: String, onOpen: (String) -> Unit) {
    val scroll = rememberScrollState()
    LaunchedEffect(path, scroll.maxValue) { scroll.animateScrollTo(scroll.maxValue) }
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        crumbs(path).forEachIndexed { index, step ->
            if (index > 0) Text("›", color = Look.Dim)
            val last = step == path
            Text(
                folderName(step),
                Modifier.clip(RoundedCornerShape(10.dp)).clickable(enabled = !last) { onOpen(step) }.padding(horizontal = 7.dp, vertical = 9.dp),
                if (last) Look.Ink else Look.Dim, fontSize = 14.sp, fontWeight = if (last) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1,
            )
        }
    }
}

@Composable
private fun DocList(model: GalleryModel, shelf: DocShelf, active: Boolean, actions: GridActions, whenEmpty: String) {
    if (shelf.isEmpty) return Hint(whenEmpty)
    val (docs, context) = model.docs to LocalContext.current
    val state = rememberLazyGridState()
    var selection by remember { mutableStateOf(model.selection) }
    if (active) selection = model.selection
    LazyVerticalGrid(GridCells.Fixed(1), Modifier.fillMaxSize().selectByTouch(state, shelf.touch, actions), state, UNDER_BAR) {
        items(shelf.folders, key = Doc::path, contentType = { "folder" }) { doc ->
            FolderRow(doc, folderName(doc.path), null, docs.previews, doc.path in docs.favorites, { docs.openFolder(doc.path) }) { docs.toggleFavorite(doc.path) }
        }
        shelf.sections.forEach { section ->
            section.title?.let { title ->
                item(key = section.key, contentType = "day") {
                    Text(title, Modifier.padding(start = 18.dp, top = 14.dp, bottom = 6.dp), Look.Dim, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }
            }
            items(section.docs, key = Doc::id, contentType = { "file" }) { doc ->
                val picked = doc.id in selection.marks
                FileRow(
                    doc = doc,
                    // В самой папке путь и так написан сверху.
                    place = if (shelf.path == null) folderName(doc.path.substringBeforeLast('/')) else null,
                    previews = docs.previews,
                    picked = picked,
                    openable = picked && model.touched == doc.id,
                    onTap = { actions.tap(doc.id) },
                    onOpen = { context.openDoc(doc) },
                )
            }
        }
    }
}

@Composable
private fun FavoriteFolders(docs: DocsModel) {
    val folders = remember(docs.favorites) { docs.favoriteFolders() }
    AnimatedContent(folders.isEmpty(), transitionSpec = { fadeIn(tween(FADE_MS)) togetherWith fadeOut(tween(FADE_MS)) }, label = "избранные папки") { empty ->
        if (empty) return@AnimatedContent Hint("Отметь папку звездой, и она появится здесь")
        LazyVerticalGrid(GridCells.Fixed(1), Modifier.fillMaxSize(), contentPadding = UNDER_BAR) {
            items(folders, key = Doc::path) { doc ->
                val place = crumbs(doc.path).dropLast(1).joinToString(" › ", transform = ::folderName).ifEmpty { null }
                FolderRow(doc, doc.name, place, docs.previews, true, { docs.openFavorite(doc.path) }) { docs.toggleFavorite(doc.path) }
            }
        }
    }
}

@Composable
private fun Hint(text: String) =
    Text(text, Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 160.dp), Look.Dim, textAlign = TextAlign.Center)

@Composable
private fun FilesAccess(onAllow: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 28.dp).padding(top = 110.dp)) {
        Text("Нужен доступ к файлам", fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        Text(
            "Фото и документы Android разрешает по отдельности. Включи переключатель на следующем экране и вернись.",
            Modifier.padding(top = 8.dp, bottom = 22.dp), Look.Dim, lineHeight = 22.sp,
        )
        Box(Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(18.dp)).background(Look.Amber).clickable(onClick = onAllow), Alignment.Center) {
            Text("Открыть доступ", color = Look.OnAmber, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
