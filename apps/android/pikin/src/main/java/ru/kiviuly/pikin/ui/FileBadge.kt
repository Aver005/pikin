package ru.kiviuly.pikin.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.kiviuly.pikin.docs.Doc
import ru.kiviuly.pikin.docs.DocPreviews
import ru.kiviuly.pikin.docs.FileType

private val INK = Color(0xFF17131C)

/** Лист с загнутым углом. */
private val PAGE = GenericShape { size, _ ->
    val (fold, round) = size.width * 0.32f to size.width * 0.14f
    moveTo(round, 0f)
    lineTo(size.width - fold, 0f)
    lineTo(size.width, fold)
    lineTo(size.width, size.height - round)
    quadraticTo(size.width, size.height, size.width - round, size.height)
    lineTo(round, size.height)
    quadraticTo(0f, size.height, 0f, size.height - round)
    lineTo(0f, round)
    quadraticTo(0f, 0f, round, 0f)
    close()
}

private val GLYPHS: Map<FileType, ImageVector> = mapOf(
    FileType.Image to Icons.Photo,
    FileType.Video to Icons.Play,
    FileType.Pdf to Icons.icon("M6.500 18c3.500-3.500 5.800-8 5.800-11.500 0-2.200-2.300-2.200-2.300 0 0 4 4 8.500 8 8.500 2.200 0 2.200-2 0-2-4 0-8.500 1.500-11.500 5z"),
    FileType.Word to Icons.icon("M6 7.500h12M6 12h12M6 16.500h7"),
    FileType.Sheet to Icons.icon("M5 6h14v12H5zM5 12h14M12 6v12"),
    FileType.Slides to Icons.icon("M6 18v-5M12 18V6.500M18 18v-8"),
    FileType.Text to Icons.icon("M6 7h12M12 7v11.500"),
    FileType.Book to Icons.icon("M12 7.500c-2-1.500-5-1.500-7-.5v11c2-1 5-1 7 .5 2-1.500 5-1.500 7-.5V7c-2-1-5-1-7 .5zM12 7.500v11"),
    FileType.Archive to Icons.icon("M12 4v2M12 8.500v2M12 13v2M10 17.500h4V21h-4z"),
    FileType.App to Icons.icon("M4.500 17a7.500 7.500 0 0 1 15 0zM8.200 10.500 6.500 7.500M15.800 10.500l1.700-3M9.300 14h.01M14.700 14h.01"),
    FileType.Sound to Icons.icon("M4.500 11v2M8.250 8v8M12 5v14M15.750 8v8M19.500 11v2"),
    FileType.Code to Icons.icon("M9 7l-5 5 5 5M15 7l5 5-5 5"),
    FileType.Other to Icons.icon("M7 12h.01M12 12h.01M17 12h.01"),
)

/** Лицо файла: что внутри, если это можно показать, иначе цветной знак. */
@Composable
fun DocFace(doc: Doc, previews: DocPreviews, modifier: Modifier = Modifier) {
    if (doc.isFolder) return FolderBadge(modifier)
    val preview by produceState(previews.ready(doc), doc.path, doc.changedAt) { if (value == null) value = previews.load(doc) }
    val image = preview ?: return FileBadge(doc.type, modifier)
    Box(modifier.size(44.dp, 50.dp), Alignment.Center) {
        val tall = doc.type == FileType.Pdf
        Image(
            image, null,
            Modifier.width(if (tall) 38.dp else 44.dp).height(if (tall) 50.dp else 44.dp).clip(RoundedCornerShape(if (tall) 5.dp else 11.dp)),
            alignment = Alignment.TopCenter,
            contentScale = ContentScale.Crop,
        )
        // Первая страница PDF похожа на любой документ, поэтому подписываем.
        if (tall) {
            Text(
                doc.type.label,
                Modifier.align(Alignment.BottomStart).offset(y = 2.dp).background(Color(doc.type.color), RoundedCornerShape(4.dp)).padding(horizontal = 3.dp),
                INK, fontSize = 8.sp, lineHeight = 11.sp, fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun FileBadge(type: FileType, modifier: Modifier) {
    Box(modifier.size(44.dp, 50.dp), Alignment.Center) {
        Box(Modifier.size(40.dp, 50.dp).background(Color(type.color), PAGE)) {
            // Тень под загнутым углом.
            Box(Modifier.align(Alignment.TopEnd).size(12.8.dp).background(INK.copy(alpha = 0.22f), RoundedCornerShape(bottomStart = 5.dp)))
            Icon(GLYPHS.getValue(type), null, Modifier.align(Alignment.TopCenter).padding(top = if (type.label.isEmpty()) 14.dp else 9.dp).size(21.dp), INK)
            Text(type.label, Modifier.align(Alignment.BottomCenter).padding(bottom = 3.dp), INK, fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun FolderBadge(modifier: Modifier) {
    Box(modifier.size(44.dp, 50.dp), Alignment.Center) {
        Box(Modifier.size(44.dp).background(Look.Raised, RoundedCornerShape(13.dp)), Alignment.Center) {
            Icon(Icons.Folder, null, Modifier.size(24.dp), Look.Amber)
        }
    }
}
