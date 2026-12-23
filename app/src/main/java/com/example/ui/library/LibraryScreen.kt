package com.example.ui.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.AlbumGroup
import com.example.domain.model.ArtistGroup
import com.example.domain.model.PlaylistWithTracks
import com.example.domain.model.SortOption
import com.example.domain.model.Track
import com.example.ui.LibraryCollections
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.PlaylistCoverArtwork
import com.example.ui.components.TrackArtwork
import com.example.ui.components.TrackListItem
import com.example.util.Formatters

enum class LibraryCategory(val label: String) {
    ALL_SONGS("Все песни"),
    ALBUMS("Альбомы"),
    ARTISTS("Исполнители"),
    FOLDERS("Папки"),
    GENRES("Жанры"),
    FAVORITES("Избранное"),
    PLAYLISTS("Плейлисты"),
}

private data class LibraryDrillDown(
    val title: String,
    val subtitle: String,
    val tracks: List<Track>,
)

@Composable
fun LibraryScreen(
    selectedCategory: LibraryCategory,
    onSelectCategory: (LibraryCategory) -> Unit,
    hasPermission: Boolean,
    allTracks: List<Track>,
    collections: LibraryCollections,
    playlists: List<PlaylistWithTracks>,
    sortOption: SortOption,
    sortAscending: Boolean,
    activeDownloadCount: Int,
    currentTrackId: Long?,
    isPlaying: Boolean,
    onRequestPermission: () -> Unit,
    onChangeSort: (SortOption, Boolean) -> Unit,
    onPlayTracks: (List<Track>, Int, Boolean) -> Unit,
    onToggleFavorite: (Long) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onShowDetails: (Track) -> Unit,
    onOpenAlbum: (AlbumGroup) -> Unit,
    onOpenArtist: (ArtistGroup) -> Unit,
    onOpenPlaylist: (Long) -> Unit,
    onCreatePlaylist: () -> Unit,
    onOpenDownloads: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var drillDown by remember { mutableStateOf<LibraryDrillDown?>(null) }
    var sortMenuOpen by remember { mutableStateOf(false) }

    BackHandler(enabled = drillDown != null) {
        drillDown = null
    }

    val activeDrill = drillDown
    if (activeDrill != null) {
        Column(modifier = modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = { drillDown = null },
                    modifier = Modifier.minimumInteractiveComponentSize(),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Назад",
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = activeDrill.title,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = activeDrill.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (activeDrill.tracks.isNotEmpty()) {
                    IconButton(
                        onClick = { onPlayTracks(activeDrill.tracks, activeDrill.tracks.indices.random(), true) },
                        modifier = Modifier.minimumInteractiveComponentSize(),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shuffle,
                            contentDescription = "Перемешать",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                itemsIndexed(
                    items = activeDrill.tracks,
                    key = { _, t -> "drill_${t.id}" },
                    contentType = { _, _ -> "track_row" },
                ) { idx, track ->
                    TrackListItem(
                        track = track,
                        isCurrentTrack = track.id == currentTrackId,
                        isPlaying = isPlaying,
                        onClick = { onPlayTracks(activeDrill.tracks, idx, false) },
                        onToggleFavorite = { onToggleFavorite(track.id) },
                        onPlayNext = { onPlayNext(track) },
                        onAddToQueue = { onAddToQueue(track) },
                        onAddToPlaylist = { onAddToPlaylist(track) },
                        onShowDetails = { onShowDetails(track) },
                    )
                }
            }
        }
        return
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Header + Sort button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text(
                    text = "Библиотека",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = Formatters.trackCountLabel(allTracks.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onOpenDownloads,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("library_downloads_button"),
                ) {
                    BadgedBox(
                        badge = {
                            if (activeDownloadCount > 0) {
                                Badge { Text(activeDownloadCount.toString()) }
                            }
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = "Загрузки",
                        )
                    }
                }

                Box {
                    IconButton(
                        onClick = { sortMenuOpen = true },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("library_sort_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Sort,
                            contentDescription = "Сортировка",
                        )
                    }
                    if (sortMenuOpen) {
                        DropdownMenu(
                            expanded = true,
                            onDismissRequest = { sortMenuOpen = false },
                        ) {
                            SortOption.entries.forEach { option ->
                                val selected = option == sortOption
                                DropdownMenuItem(
                                    text = {
                                        val arrow = if (selected) (if (sortAscending) " ↑" else " ↓") else ""
                                        Text(
                                            text = option.label + arrow,
                                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        )
                                    },
                                    onClick = {
                                        sortMenuOpen = false
                                        val nextAsc = if (selected) !sortAscending else true
                                        onChangeSort(option, nextAsc)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        // Category chips
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(LibraryCategory.entries) { category ->
                FilterChip(
                    selected = selectedCategory == category,
                    onClick = { onSelectCategory(category) },
                    label = { Text(category.label) },
                    modifier = Modifier.testTag("library_cat_${category.name.lowercase()}"),
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))

        if (!hasPermission) {
            EmptyStatePanel(
                title = "Нет доступа к файлам",
                subtitle = "Предоставьте разрешение на чтение аудио, чтобы отобразить библиотеку.",
                actionLabel = "Разрешить доступ",
                onAction = onRequestPermission,
            )
            return@Column
        }

        when (selectedCategory) {
            LibraryCategory.ALL_SONGS -> {
                if (allTracks.isEmpty()) {
                    EmptyStatePanel(
                        title = "Песни не найдены",
                        subtitle = "В памяти устройства пока нет подходящих аудиофайлов.",
                        icon = Icons.Rounded.MusicNote,
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 24.dp),
                    ) {
                        itemsIndexed(
                            items = allTracks,
                            key = { _, t -> "all_${t.id}" },
                            contentType = { _, _ -> "track_row" },
                        ) { idx, track ->
                            TrackListItem(
                                track = track,
                                isCurrentTrack = track.id == currentTrackId,
                                isPlaying = isPlaying,
                                onClick = { onPlayTracks(allTracks, idx, false) },
                                onToggleFavorite = { onToggleFavorite(track.id) },
                                onPlayNext = { onPlayNext(track) },
                                onAddToQueue = { onAddToQueue(track) },
                                onAddToPlaylist = { onAddToPlaylist(track) },
                                onShowDetails = { onShowDetails(track) },
                            )
                        }
                    }
                }
            }

            LibraryCategory.ALBUMS -> {
                if (collections.albums.isEmpty()) {
                    EmptyStatePanel(
                        title = "Альбомов пока нет",
                        subtitle = "Сканируйте библиотеку для группировки треков по альбомам.",
                        icon = Icons.Rounded.Album,
                    )
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(156.dp),
                        contentPadding = PaddingValues(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(
                            items = collections.albums,
                            key = { "alb_${it.id}_${it.title}" },
                            contentType = { "album_card" },
                        ) { album ->
                            Column(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onOpenAlbum(album) }
                                    .padding(2.dp),
                            ) {
                                TrackArtwork(
                                    trackUri = album.sampleTrack.contentUri,
                                    albumArtUri = album.sampleTrack.albumArtUri,
                                    trackId = album.sampleTrack.id,
                                    customArtPath = album.customArtPath ?: album.sampleTrack.customArtPath,
                                    filePath = album.sampleTrack.filePath,
                                    onlineArtUrl = album.sampleTrack.onlineArtUrl,
                                    title = album.sampleTrack.title,
                                    artist = album.sampleTrack.artist,
                                    contentDescription = album.title,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(156.dp),
                                    cornerRadius = 12.dp,
                                    targetSizePx = 240,
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = album.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val sub = if (album.year != null) "${album.artist} • ${album.year}" else album.artist
                                Text(
                                    text = sub,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            LibraryCategory.ARTISTS -> {
                if (collections.artists.isEmpty()) {
                    EmptyStatePanel(
                        title = "Исполнители не найдены",
                        subtitle = "Добавьте музыку на устройство.",
                        icon = Icons.Rounded.Person,
                    )
                } else {
                    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                        items(
                            items = collections.artists,
                            key = { "art_${it.name}" },
                            contentType = { "group_row" },
                        ) { artist ->
                            GroupRowItem(
                                title = artist.name,
                                subtitle = "${artist.albumCount} альб. • ${Formatters.trackCountLabel(artist.tracks.size)}",
                                sampleTrack = artist.sampleTrack,
                                onClick = { onOpenArtist(artist) },
                            )
                        }
                    }
                }
            }

            LibraryCategory.FOLDERS -> {
                if (collections.folders.isEmpty()) {
                    EmptyStatePanel(
                        title = "Папки пусты",
                        subtitle = "Папки с аудиофайлами появятся после сканирования.",
                        icon = Icons.Rounded.Folder,
                    )
                } else {
                    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                        items(
                            items = collections.folders,
                            key = { "fld_${it.path}" },
                            contentType = { "group_row" },
                        ) { folder ->
                            GroupRowItem(
                                title = folder.name,
                                subtitle = "${Formatters.trackCountLabel(folder.tracks.size)} • ${folder.path}",
                                sampleTrack = folder.sampleTrack,
                                onClick = {
                                    drillDown = LibraryDrillDown(
                                        title = folder.name,
                                        subtitle = folder.path,
                                        tracks = folder.tracks,
                                    )
                                },
                            )
                        }
                    }
                }
            }

            LibraryCategory.GENRES -> {
                if (collections.genres.isEmpty()) {
                    EmptyStatePanel(
                        title = "Жанры не указаны",
                        subtitle = "В метаданных ваших аудиофайлов отсутствуют теги жанров.",
                        icon = Icons.Rounded.Tag,
                    )
                } else {
                    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                        items(
                            items = collections.genres,
                            key = { "gen_${it.name}" },
                            contentType = { "group_row" },
                        ) { genre ->
                            GroupRowItem(
                                title = genre.name,
                                subtitle = Formatters.trackCountLabel(genre.tracks.size),
                                sampleTrack = genre.sampleTrack,
                                onClick = {
                                    drillDown = LibraryDrillDown(
                                        title = genre.name,
                                        subtitle = Formatters.trackCountLabel(genre.tracks.size),
                                        tracks = genre.tracks,
                                    )
                                },
                            )
                        }
                    }
                }
            }

            LibraryCategory.FAVORITES -> {
                if (collections.favorites.isEmpty()) {
                    EmptyStatePanel(
                        title = "Избранное пусто",
                        subtitle = "Нажмите на сердце рядом с любым треком, чтобы добавить его в «Любимые».",
                        icon = Icons.Rounded.FavoriteBorder,
                    )
                } else {
                    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                        itemsIndexed(
                            items = collections.favorites,
                            key = { _, t -> "lib_fav_${t.id}" },
                            contentType = { _, _ -> "track_row" },
                        ) { idx, track ->
                            TrackListItem(
                                track = track,
                                isCurrentTrack = track.id == currentTrackId,
                                isPlaying = isPlaying,
                                onClick = { onPlayTracks(collections.favorites, idx, false) },
                                onToggleFavorite = { onToggleFavorite(track.id) },
                                onPlayNext = { onPlayNext(track) },
                                onAddToQueue = { onAddToQueue(track) },
                                onAddToPlaylist = { onAddToPlaylist(track) },
                                onShowDetails = { onShowDetails(track) },
                            )
                        }
                    }
                }
            }

            LibraryCategory.PLAYLISTS -> {
                LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        Button(
                            onClick = onCreatePlaylist,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("library_create_playlist_button"),
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Создать плейлист")
                        }
                    }
                    items(playlists, key = { "lib_pl_${it.id}" }) { playlist ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onOpenPlaylist(playlist.id) },
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                PlaylistCoverArtwork(
                                    tracks = playlist.tracks,
                                    isSystemFavorites = playlist.isSystemFavorites,
                                    customArtPath = playlist.customArtPath,
                                    contentDescription = playlist.name,
                                    modifier = Modifier.size(56.dp),
                                    cornerRadius = 10.dp,
                                )
                                Spacer(modifier = Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = playlist.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = Formatters.trackCountLabel(playlist.tracks.size),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupRowItem(
    title: String,
    subtitle: String,
    sampleTrack: Track,
    onClick: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TrackArtwork(
                trackUri = sampleTrack.contentUri,
                albumArtUri = sampleTrack.albumArtUri,
                trackId = sampleTrack.id,
                customArtPath = sampleTrack.customArtPath,
                filePath = sampleTrack.filePath,
                onlineArtUrl = sampleTrack.onlineArtUrl,
                title = sampleTrack.title,
                artist = sampleTrack.artist,
                contentDescription = title,
                modifier = Modifier.size(48.dp),
                cornerRadius = 8.dp,
                targetSizePx = 144,
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        HorizontalDivider(
            modifier = Modifier.padding(start = 78.dp, end = 16.dp),
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
        )
    }
}
