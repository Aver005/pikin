package ru.kiviuly.pikin.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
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

    val media = model.mode == Mode.Media
    val inside = if (media) model.tab == Tab.Albums && model.album != null else model.docs.deep
    BackHandler(model.selection.size > 0 || inside) {
        when {
            // Сначала выходим из папки: выделенное в ней ещё пригодится.
            inside && media -> model.closeAlbum()
            inside -> model.docs.up()
            else -> model.clearSelection()
        }
    }
    LaunchedEffect(sending) {
        if (sending is Sending.Landed) { delay(LANDED_MS); model.landedSeen() }
    }

    Box(Modifier.fillMaxSize().background(Look.Ground)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                ComputerTitle(paired, model, onScan)
                ModeSwitch(model)
            }
            Box(Modifier.weight(1f)) {
                Layer(media) { active -> if (library != null) Shelves(model, library, active) }
                Layer(!media) { active -> DocShelves(model, active, onAllowFiles) }
            }
        }
        BottomBar(
            mode = model.mode,
            tab = if (media) model.tab else model.docs.tab,
            onTab = if (media) model::open else model.docs::open,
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

/** Показывает, куда попадёшь. Точка — в том режиме уже что-то выбрано. */
@Composable
private fun ModeSwitch(model: GalleryModel) {
    val media = model.mode == Mode.Media
    Box(Modifier.padding(end = 10.dp)) {
        Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = model::switchMode), Alignment.Center) {
            Crossfade(media, label = "режим") { Icon(if (it) Icons.Document else Icons.Photo, if (it) "К документам" else "К фото", Modifier.size(24.dp), Look.Ink) }
        }
        val dot by animateFloatAsState(if (model.hiddenPicks() > 0) 1f else 0f, label = "выбрано в другом режиме")
        Box(Modifier.align(Alignment.TopEnd).padding(9.dp).size(9.dp).graphicsLayer { scaleX = dot; scaleY = dot }.background(Look.Amber, CircleShape))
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
