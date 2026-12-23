package ru.kiviuly.pikin.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import ru.kiviuly.pikin.media.Library

val UNDER_BAR = PaddingValues(bottom = 128.dp)
const val FADE_MS = 220

/** Три вкладки, растворяющиеся друг в друге. */
@Composable
fun Shelves(model: GalleryModel, library: Library, shown: Boolean) {
    val actions = remember(model) {
        GridActions(model::tap, model::toggleDay, model::onlyDay, { model.selection }, model::drag)
    }
    Box(Modifier.fillMaxSize()) {
        Layer(model.tab == Tab.Feed) { active -> Feed(model, model.feed, shown && active, actions, "Здесь пока нет фото") }
        Layer(model.tab == Tab.Albums) { active -> Albums(model, library, shown && active, actions) }
        Layer(model.tab == Tab.Favorites) { active ->
            Feed(model, model.favoriteFeed, shown && active, actions, "Отметь звездой альбомы, и их фото появятся здесь")
        }
    }
}

/**
 * Вкладка, которая не пересоздаётся: прокрутка и превью на месте, поэтому смена вкладки не дёргается.
 * Погасшая не рисуется и не ловит касания.
 */
@Composable
fun Layer(active: Boolean, content: @Composable (Boolean) -> Unit) {
    var visited by remember { mutableStateOf(active) }
    if (active) visited = true
    if (!visited) return
    // При первом входе проявляемся с нуля, а не выскакиваем сразу.
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(active) { shown = active }
    val light by animateFloatAsState(if (shown) 1f else 0f, tween(FADE_MS, easing = FastOutSlowInEasing), label = "вкладка")
    Box(
        Modifier.fillMaxSize().zIndex(if (active) 1f else 0f)
            .layout { measurable, constraints ->
                val page = measurable.measure(constraints)
                layout(page.width, page.height) { if (light > 0f) page.place(0, 0) }
            }
            .graphicsLayer { alpha = light },
    ) { content(active) }
}

@Composable
private fun Albums(model: GalleryModel, library: Library, active: Boolean, actions: GridActions) {
    AnimatedContent(
        targetState = model.album,
        contentKey = { it != null },
        transitionSpec = { fadeIn(tween(FADE_MS)) togetherWith fadeOut(tween(FADE_MS)) },
        label = "альбом",
    ) { album ->
        if (album == null) {
            AlbumGrid(library.albums, model.favorites, model.thumbs, PaddingValues(top = 8.dp, bottom = 128.dp), model::openAlbum, model::toggleFavorite)
        } else {
            Feed(model, album, active, actions, "Здесь пока нет фото")
        }
    }
}

@Composable
private fun Feed(model: GalleryModel, shelf: Shelf?, active: Boolean, actions: GridActions, whenEmpty: String) {
    if (shelf == null) return
    AnimatedContent(
        targetState = shelf,
        // Растворяемся, только когда фото появились или кончились. Новый снимок ленту не мигает.
        contentKey = { it.days.isEmpty() },
        transitionSpec = { fadeIn(tween(FADE_MS)) togetherWith fadeOut(tween(FADE_MS)) },
        label = "лента",
    ) { now ->
        if (now.days.isEmpty()) {
            Text(whenEmpty, Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 160.dp), Look.Dim, textAlign = TextAlign.Center)
        } else {
            ShotGrid(model, now, active, UNDER_BAR, actions, { model.opened = it })
        }
    }
}
