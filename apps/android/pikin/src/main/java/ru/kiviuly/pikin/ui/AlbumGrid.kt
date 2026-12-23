package ru.kiviuly.pikin.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ru.kiviuly.pikin.media.Album
import ru.kiviuly.pikin.media.Thumbs

@Composable
fun AlbumGrid(albums: List<Album>, favorites: Set<Long>, thumbs: Thumbs, padding: PaddingValues, onOpen: (Long) -> Unit, onFavorite: (Long) -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        contentPadding = padding,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
    ) {
        items(albums, key = Album::id) { album ->
            AlbumCard(album, album.id in favorites, thumbs, { onOpen(album.id) }, { onFavorite(album.id) })
        }
    }
}

@Composable
private fun AlbumCard(album: Album, favorite: Boolean, thumbs: Thumbs, onOpen: () -> Unit, onFavorite: () -> Unit) {
    val cover by produceState(thumbs.ready(album.cover), album.cover.id) { value = thumbs.load(album.cover) }
    Column(Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onOpen)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(16.dp)).background(Look.Raised)) {
            cover?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            Box(Modifier.align(Alignment.TopEnd).padding(4.dp).size(44.dp).clip(CircleShape).clickable(onClick = onFavorite), Alignment.Center) {
                Box(Modifier.size(32.dp).background(Color.Black.copy(alpha = 0.4f), CircleShape), Alignment.Center) {
                    Icon(
                        if (favorite) Icons.StarFilled else Icons.Star,
                        if (favorite) "Убрать из избранного" else "В избранное",
                        Modifier.size(18.dp),
                        if (favorite) Look.Amber else Color.White,
                    )
                }
            }
        }
        Text(album.name, Modifier.padding(top = 8.dp, start = 2.dp), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
