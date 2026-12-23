package ru.kiviuly.pikin.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import ru.kiviuly.pikin.media.Library
import ru.kiviuly.pikin.pc.Paired
import ru.kiviuly.pikin.send.Sending

private val GRID_PADDING = PaddingValues(bottom = 128.dp)
private val FEED = Tab.Feed to null
private const val LANDED_MS = 1600L

@Composable
fun GalleryScreen(model: GalleryModel, onScan: () -> Unit) {
    val paired by model.computers.collectAsStateWithLifecycle()
    val sending by model.sending.collectAsStateWithLifecycle()
    val library = model.library

    BackHandler(model.selection.size > 0 || model.albumId != null) {
        if (model.selection.size > 0) model.clearSelection() else model.openAlbum(null)
    }
    LaunchedEffect(sending) {
        if (sending is Sending.Landed) { delay(LANDED_MS); model.landedSeen() }
    }

    Box(Modifier.fillMaxSize().background(Look.Ground)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            ComputerTitle(paired, model, onScan)
            Box(Modifier.weight(1f)) { if (library != null) Shelf(model, library) }
        }
        BottomBar(
            tab = model.tab,
            onTab = model::open,
            light = model.lightBrush,
            onLight = model::toggleBrush,
            send = { SendCorner(model, paired, sending, onScan) },
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 10.dp),
        )
        model.opened?.let { Viewer(it, model.thumbs) { model.opened = null } }
    }

    when (val notice = model.notice) {
        is Notice.Offline -> OfflineNotice(notice, { model.notice = null; model.send() }, model::sendTo) { model.notice = null }
        is Notice.Forgotten -> ForgottenNotice(notice.computer, { model.notice = null; onScan() }) { model.notice = null }
        is Notice.Pairing -> PairingNotice(notice.result, { model.notice = null; onScan() }) { model.notice = null }
        null -> (sending as? Sending.Stuck)?.let { StuckNotice(it, model.queued(), model::retry, onScan, model::dropQueue) }
    }
}

/** Лента, альбомы или избранное: что выбрано внизу. */
@Composable
private fun Shelf(model: GalleryModel, library: Library) {
    val (tab, albumId, favorites) = Triple(model.tab, model.albumId, model.favorites)
    // Разложить тысячи снимков по дням небыстро, поэтому в фоне. Пока считаем, видна прежняя полка.
    val shelf by produceState<Shelf?>(null, library, tab, albumId, favorites) {
        value = withContext(Dispatchers.Default) {
            val shots = when {
                albumId != null -> library.shots.filter { it.albumId == albumId }
                tab == Tab.Favorites -> library.shots.filter { it.albumId in favorites }
                else -> library.shots
            }
            Shelf(tab to albumId, shots.byDays())
        }
    }
    if (tab == Tab.Albums && albumId == null) {
        AlbumGrid(library.albums, favorites, model.thumbs, PaddingValues(top = 8.dp, bottom = 128.dp), model::openAlbum, model::toggleFavorite)
        return
    }
    val ready = shelf ?: return
    if (ready.days.isEmpty()) {
        val hint = if (tab == Tab.Favorites) "Отметь звездой альбомы, и их фото появятся здесь" else "Здесь пока нет фото"
        Text(hint, Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 160.dp), Look.Dim, textAlign = TextAlign.Center)
        return
    }
    val actions = remember(model) {
        GridActions(model::tap, model::toggleDay, model::onlyDay, { model.selection }, model::drag) { model.opened = it }
    }
    // Лента помнит своё место, пока ходят по альбомам и избранному.
    val feed = rememberLazyGridState()
    key(ready.place) {
        ShotGrid(model, ready, GRID_PADDING, actions, if (ready.place == FEED) feed else rememberLazyGridState())
    }
}

@Composable
private fun ComputerTitle(paired: Paired, model: GalleryModel, onScan: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val chosen = paired.chosen
    Box(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
        Row(
            Modifier.clip(RoundedCornerShape(12.dp)).clickable { if (chosen == null) onScan() else menu = true }.padding(horizontal = 10.dp, vertical = 8.dp),
            Arrangement.spacedBy(6.dp),
            Alignment.CenterVertically,
        ) {
            val silent = chosen != null && (model.presence[chosen.id] ?: Presence.Online) != Presence.Online
            Text(chosen?.name ?: "Подключить комп", color = if (silent) Look.Dim else Look.Ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp)
            if (chosen != null) Icon(Icons.Down, "Выбрать комп", Modifier.size(18.dp), Look.Dim)
        }
        ComputerMenu(menu, null, paired, model, onScan) { menu = false }
    }
}

@Composable
private fun SendCorner(model: GalleryModel, paired: Paired, sending: Sending, onScan: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val selection = model.selection
    val bytes = remember(selection, model.library) { model.selectedBytes() }
    Box {
        SendButton(
            weight = if (selection.size > 0) weight(bytes) else null,
            checking = model.checking,
            sending = sending,
            onSend = { if (paired.chosen == null) onScan() else model.send() },
            onDetails = { menu = true },
        )
        ComputerMenu(menu, selection.details(), paired, model, onScan) { menu = false }
    }
}

private fun Selection.details(): String? {
    if (size == 0) return null
    val light = marks.values.count { it == Mark.Light }
    return listOfNotNull("Как есть: ${size - light}".takeIf { size > light }, "Лёгких: $light".takeIf { light > 0 }).joinToString("   ")
}

@Composable
private fun ComputerMenu(open: Boolean, details: String?, paired: Paired, model: GalleryModel, onScan: () -> Unit, onClose: () -> Unit) {
    DropdownMenu(open, onClose, shape = RoundedCornerShape(18.dp), containerColor = Look.Raised) {
        details?.let { Text(it, Modifier.padding(horizontal = 14.dp, vertical = 8.dp), Look.Dim, fontSize = 14.sp) }
        paired.all.forEach { computer ->
            DropdownMenuItem(
                text = {
                    Column {
                        Text(computer.name, fontWeight = FontWeight.Medium)
                        if (model.presence[computer.id] == Presence.Silent) Text("не в сети", color = Look.Dim, fontSize = 12.sp)
                    }
                },
                trailingIcon = { if (computer.id == paired.chosen?.id) Icon(Icons.Check, "Выбран", Modifier.size(18.dp), Look.Amber) },
                onClick = { model.choose(computer.id); onClose() },
            )
        }
        DropdownMenuItem(text = { Text("Подключить комп", color = Look.Dim) }, onClick = { onClose(); onScan() })
    }
}
