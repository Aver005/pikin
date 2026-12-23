package ru.kiviuly.pikin.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import ru.kiviuly.pikin.pc.Paired
import ru.kiviuly.pikin.send.Sending

private const val LANDED_MS = 1600L

@Composable
fun GalleryScreen(model: GalleryModel, onScan: () -> Unit, onAllowFiles: () -> Unit) {
    val paired by model.computers.collectAsStateWithLifecycle()
    val sending by model.sending.collectAsStateWithLifecycle()
    val library = model.library
    val context = LocalContext.current

    val mode = model.mode
    val media = mode == Mode.Media
    val inside = if (media) model.tab == Tab.Albums && model.album != null else model.docs.deep
    BackHandler(mode != Mode.Text && (model.selection.size > 0 || inside)) {
        when {
            // Сначала выходим из папки: выделенное в ней ещё пригодится.
            inside && media -> model.closeAlbum()
            inside -> model.docs.up()
            else -> model.clearSelection()
        }
    }
    LaunchedEffect(sending) {
        val landed = sending as? Sending.Landed ?: return@LaunchedEffect
        // Дома всё видно на компе. А про сервер человеку больше сказать некому.
        if (landed.stored) Toast.makeText(context, "Отдал серверу, комп заберёт", Toast.LENGTH_SHORT).show()
        delay(LANDED_MS)
        model.landedSeen()
    }

    Box(Modifier.fillMaxSize().background(Look.Ground)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                ComputerTitle(paired, model, onScan, Modifier.weight(1f))
                ModeSwitch(mode, model::hasPicks, model::show, Modifier.padding(end = 12.dp))
            }
            Box(Modifier.weight(1f)) {
                Layer(media) { active -> if (library != null) Shelves(model, library, active) }
                Layer(mode == Mode.Docs) { active -> DocShelves(model, active, onAllowFiles) }
                Layer(mode == Mode.Text) { active -> NotePad(model.note, active) }
            }
        }
        BottomBar(
            mode = mode,
            tab = if (media) model.tab else model.docs.tab,
            onTab = if (media) model::open else model.docs::open,
            light = model.lightBrush,
            onLight = model::toggleBrush,
            noteTools = { NoteTools(model.note) },
            send = { SendCorner(model, paired, sending, onScan) },
            modifier = Modifier.align(Alignment.BottomCenter).windowInsetsPadding(bottomEdge).padding(bottom = 10.dp),
        )
        model.opened?.let { Viewer(it, model.thumbs) { model.opened = null } }
    }

    when (val notice = model.notice) {
        is Notice.Offline -> OfflineNotice(notice, { model.notice = null; model.send() }, model::sendTo) { model.notice = null }
        is Notice.Forgotten -> ForgottenNotice(notice.computer, { model.notice = null; onScan() }) { model.notice = null }
        is Notice.Pairing -> PairingNotice(notice.result, { model.notice = null; onScan() }) { model.notice = null }
        null -> (sending as? Sending.Stuck)?.let { StuckNotice(it, model.queued(), model::retry, model::skip, onScan, model::dropQueue) }
    }
}

@Composable
private fun ComputerTitle(paired: Paired, model: GalleryModel, onScan: () -> Unit, modifier: Modifier) {
    var menu by remember { mutableStateOf(false) }
    val chosen = paired.chosen
    Box(modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
        Row(
            Modifier.clip(RoundedCornerShape(12.dp)).clickable { if (chosen == null) onScan() else menu = true }.padding(horizontal = 10.dp, vertical = 8.dp),
            Arrangement.spacedBy(6.dp),
            Alignment.CenterVertically,
        ) {
            val silent = chosen != null && model.presence[chosen.id]?.isReachable == false
            Text(
                chosen?.name ?: "Подключить комп",
                Modifier.weight(1f, fill = false),
                if (silent) Look.Dim else Look.Ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (chosen != null) Icon(Icons.Down, "Выбрать комп", Modifier.size(18.dp), Look.Dim)
        }
        ComputerMenu(menu, null, paired, model, onScan) { menu = false }
    }
}

@Composable
private fun SendCorner(model: GalleryModel, paired: Paired, sending: Sending, onScan: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val selection = model.selection
    val picking = model.mode != Mode.Text
    val bytes = remember(selection, model.library) { model.selectedBytes() }
    Box {
        SendButton(
            weight = if (picking && selection.size > 0) weight(bytes) else null,
            ready = model.canSend,
            checking = model.checking,
            sending = sending,
            onSend = { if (paired.chosen == null) onScan() else model.send() },
            onDetails = { menu = true },
        )
        ComputerMenu(menu, if (picking) selection.details() else null, paired, model, onScan) { menu = false }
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
                        model.presence[computer.id]?.words?.let { Text(it, color = Look.Dim, fontSize = 12.sp) }
                    }
                },
                trailingIcon = { if (computer.id == paired.chosen?.id) Icon(Icons.Check, "Выбран", Modifier.size(18.dp), Look.Amber) },
                onClick = { model.choose(computer.id); onClose() },
            )
        }
        DropdownMenuItem(text = { Text("Подключить комп", color = Look.Dim) }, onClick = { onClose(); onScan() })
    }
}
