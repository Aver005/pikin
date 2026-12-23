package ru.kiviuly.pikin.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import ru.kiviuly.pikin.pc.Paired
import ru.kiviuly.pikin.send.Sending

private const val LANDED_MS = 1600L

@Composable
fun GalleryScreen(model: GalleryModel, onScan: () -> Unit) {
    val paired by model.computers.collectAsStateWithLifecycle()
    val sending by model.sending.collectAsStateWithLifecycle()
    val library = model.library

    val inAlbum = model.tab == Tab.Albums && model.album != null
    BackHandler(model.selection.size > 0 || inAlbum) {
        if (model.selection.size > 0) model.clearSelection() else model.closeAlbum()
    }
    LaunchedEffect(sending) {
        if (sending is Sending.Landed) { delay(LANDED_MS); model.landedSeen() }
    }

    Box(Modifier.fillMaxSize().background(Look.Ground)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            ComputerTitle(paired, model, onScan)
            Box(Modifier.weight(1f)) { if (library != null) Shelves(model, library) }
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
