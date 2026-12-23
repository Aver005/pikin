package ru.kiviuly.pikin.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.kiviuly.pikin.docs.Doc
import ru.kiviuly.pikin.docs.DocPreviews

/** Строка файла: имя, где лежит, когда менялся и сколько весит. Касания разбирает весь список. */
@Composable
fun FileRow(doc: Doc, place: String?, previews: DocPreviews, picked: Boolean, openable: Boolean, onTap: () -> Unit, onOpen: () -> Unit) {
    val fill by animateColorAsState(if (picked) Look.Amber.copy(alpha = 0.16f) else Look.Amber.copy(alpha = 0f), label = "выделение")
    val check by animateFloatAsState(if (picked) 1f else 0f, label = "галочка")
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp).background(fill, RoundedCornerShape(16.dp)).padding(horizontal = 10.dp, vertical = 9.dp)
            .semantics(mergeDescendants = true) { selected = picked; onClick { onTap(); true } },
        Arrangement.spacedBy(13.dp),
        Alignment.CenterVertically,
    ) {
        Box {
            DocFace(doc, previews)
            Box(
                Modifier.align(Alignment.BottomEnd).offset(5.dp, 3.dp).graphicsLayer { scaleX = check; scaleY = check }.size(21.dp).background(Look.Amber, CircleShape),
                Alignment.Center,
            ) { Icon(Icons.Check, null, Modifier.size(13.dp), Look.OnAmber) }
        }
        Column(Modifier.weight(1f)) {
            Text(doc.name, fontWeight = FontWeight.Medium, maxLines = 2, lineHeight = 19.sp, overflow = TextOverflow.MiddleEllipsis)
            Text(listOfNotNull(moment(doc.changedAt), place).joinToString("  ·  "), Modifier.padding(top = 2.dp), Look.Dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (openable) {
            Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onOpen), Alignment.Center) { Icon(Icons.Zoom, "Открыть", Modifier.size(19.dp), Look.Ink) }
        } else {
            Text(exactWeight(doc.size), color = Look.Dim, fontSize = 13.sp)
        }
    }
}

@Composable
fun FolderRow(doc: Doc, name: String, place: String?, previews: DocPreviews, favorite: Boolean, onOpen: () -> Unit, onFavorite: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(16.dp)).clickable(onClick = onOpen).padding(start = 10.dp, top = 5.dp, bottom = 5.dp),
        Arrangement.spacedBy(13.dp),
        Alignment.CenterVertically,
    ) {
        DocFace(doc, previews)
        Column(Modifier.weight(1f)) {
            Text(name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            place?.let { Text(it, color = Look.Dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onFavorite), Alignment.Center) {
            Icon(
                if (favorite) Icons.StarFilled else Icons.Star,
                if (favorite) "Убрать из избранного" else "В избранное",
                Modifier.size(19.dp),
                if (favorite) Look.Amber else Look.Dim.copy(alpha = 0.55f),
            )
        }
    }
}
