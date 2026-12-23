package com.example.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.AlbumGroup
import com.example.domain.model.ArtistGroup
import com.example.domain.model.DownloadRecord
import com.example.domain.model.OnlineAlbumItem
import com.example.domain.model.OnlineArtistItem
import com.example.domain.model.OnlinePlaylistItem
import com.example.domain.model.OnlineSearchResult
import com.example.domain.model.PlaylistWithTracks
import com.example.domain.model.SearchScope
import com.example.domain.model.Track
import com.example.ui.SearchResults
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.PlaylistCoverArtwork
import com.example.ui.components.SectionHeader
import com.example.ui.components.TrackArtwork
import com.example.ui.components.TrackListItem
import com.example.ui.online.OnlineAlbumTile
import com.example.ui.online.OnlineArtistTile
import com.example.ui.online.OnlinePlaylistTile
import com.example.util.Formatters

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    query: String,
    searchScope: SearchScope,
    results: SearchResults,
    onlineResults: OnlineSearchResult,
    isOnlineSearching: Boolean,
    downloads: List<DownloadRecord>,
    searchHistory: List<String>,
    currentTrackId: Long?,
    isPlaying: Boolean,
    onQueryChange: (String) -> Unit,
    onSelectScope: (SearchScope) -> Unit,
    onCommitQuery: (String) -> Unit,
    onDeleteHistoryItem: (String) -> Unit,
    onClearHistory: () -> Unit,
    onPlayTracks: (List<Track>, Int, String) -> Unit,
    onPlayAlbum: (AlbumGroup) -> Unit,
    onPlayArtist: (ArtistGroup) -> Unit,
    onOpenPlaylist: (PlaylistWithTracks) -> Unit,
    onOpenOnlineAlbum: (OnlineAlbumItem) -> Unit,
    onOpenOnlineArtist: (OnlineArtistItem) -> Unit,
    onOpenOnlinePlaylist: (OnlinePlaylistItem) -> Unit = {},
    onOpenOnlineDiagnostics: () -> Unit = {},
    onToggleFavorite: (Long) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onShowDetails: (Track) -> Unit,
    onDownloadTrack: (Track) -> Unit,
    modifier: Modifier = Modifier,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val downloadByUrl = remember(downloads) { downloads.associateBy { it.downloadUrl } }

    Column(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp)) {
            Text(
                text = "Поиск",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                placeholder = { Text("Песни, исполнители, альбомы, плейлисты") },
                leadingIcon = {
                    Icon(Icons.Rounded.Search, contentDescription = null)
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(
                            onClick = { onQueryChange("") },
                            modifier = Modifier.minimumInteractiveComponentSize(),
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Очистить запрос")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        onCommitQuery(query)
                        keyboard?.hide()
                    },
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("search_input"),
            )
        }

        // Scope filter chips: Все источники | Локальная | Онлайн
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(SearchScope.entries) { scope ->
                FilterChip(
                    selected = searchScope == scope,
                    onClick = { onSelectScope(scope) },
                    label = { Text(scope.label) },
                    modifier = Modifier.testTag("search_scope_${scope.name.lowercase()}"),
                )
            }
        }

        if (query.isBlank()) {
            if (searchHistory.isEmpty()) {
                EmptyStatePanel(
                    title = "Быстрый поиск",
                    subtitle = "Ищите музыку в памяти устройства и полные треки в онлайн-каталогах одновременно.",
                    icon = Icons.Rounded.Search,
                )
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "История поиска",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    TextButton(onClick = onClearHistory) {
                        Text("Очистить")
                    }
                }
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    searchHistory.forEach { item ->
                        AssistChip(
                            onClick = { onQueryChange(item) },
                            label = { Text(item) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.History,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            trailingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Удалить из истории",
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clickable { onDeleteHistoryItem(item) },
                                )
                            },
                        )
                    }
                }
            }
            return@Column
        }

        val includeLocal = searchScope == SearchScope.ALL || searchScope == SearchScope.LOCAL
        val includeOnline = searchScope == SearchScope.ALL || searchScope == SearchScope.ONLINE

        if (includeOnline && isOnlineSearching) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
            )
        }

        val hasLocalResults = includeLocal && (
            results.tracks.isNotEmpty() ||
                results.albums.isNotEmpty() ||
                results.artists.isNotEmpty() ||
                results.playlists.isNotEmpty()
            )
        val hasOnlineResults = includeOnline && (
            onlineResults.tracks.isNotEmpty() ||
                onlineResults.albums.isNotEmpty() ||
                onlineResults.artists.isNotEmpty() ||
                onlineResults.playlists.isNotEmpty()
            )

        if (!hasLocalResults && !hasOnlineResults && !(includeOnline && isOnlineSearching)) {
            EmptyStatePanel(
                title = when {
                    includeOnline && onlineResults.isOffline -> "Нет подключения к интернету"
                    includeOnline && !onlineResults.errorTitle.isNullOrBlank() -> onlineResults.errorTitle
                    else -> "Ничего не найдено"
                },
                subtitle = when {
                    includeOnline && !onlineResults.errorMessage.isNullOrBlank() -> onlineResults.errorMessage
                    else -> "По запросу «$query» совпадений не найдено."
                },
                icon = if (includeOnline && onlineResults.isOffline) {
                    Icons.Rounded.CloudOff
                } else {
                    Icons.Rounded.Search
                },
                actionLabel = if (includeOnline && onlineResults.errorType != null) "Диагностика" else null,
                onAction = if (includeOnline && onlineResults.errorType != null) onOpenOnlineDiagnostics else null,
            )
            return@Column
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            if (includeLocal && results.playlists.isNotEmpty()) {
                item { SectionHeader(title = "Локальные плейлисты") }
                items(results.playlists, key = { "sr_pl_${it.id}" }) { playlist ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                onCommitQuery(query)
                                onOpenPlaylist(playlist)
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PlaylistCoverArtwork(
                                tracks = playlist.tracks,
                                isSystemFavorites = playlist.isSystemFavorites,
                                customArtPath = playlist.customArtPath,
                                contentDescription = playlist.name,
                                modifier = Modifier.size(44.dp),
                                cornerRadius = 8.dp,
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(playlist.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    Formatters.trackCountLabel(playlist.tracks.size),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            if (includeLocal && results.artists.isNotEmpty()) {
                item { SectionHeader(title = "Исполнители в библиотеке") }
                items(results.artists, key = { "sr_art_${it.name}" }) { artist ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onCommitQuery(query)
                                onPlayArtist(artist)
                            }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TrackArtwork(
                            trackUri = artist.sampleTrack.contentUri,
                            albumArtUri = artist.sampleTrack.albumArtUri,
                            trackId = artist.sampleTrack.id,
                            customArtPath = artist.sampleTrack.customArtPath,
                            filePath = artist.sampleTrack.filePath,
                            onlineArtUrl = artist.sampleTrack.onlineArtUrl,
                            title = artist.sampleTrack.title,
                            artist = artist.sampleTrack.artist,
                            contentDescription = artist.name,
                            modifier = Modifier.size(44.dp),
                            cornerRadius = 22.dp,
                            targetSizePx = 144,
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(artist.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = Formatters.trackCountLabel(artist.tracks.size),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (includeLocal && results.albums.isNotEmpty()) {
                item { SectionHeader(title = "Альбомы в библиотеке") }
                items(results.albums, key = { "sr_alb_${it.id}_${it.title}" }) { album ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onCommitQuery(query)
                                onPlayAlbum(album)
                            }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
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
                            modifier = Modifier.size(44.dp),
                            cornerRadius = 8.dp,
                            targetSizePx = 144,
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                album.title,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "${album.artist} • ${Formatters.trackCountLabel(album.tracks.size)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            if (includeLocal && results.tracks.isNotEmpty()) {
                item {
                    SectionHeader(
                        title = "Треки в библиотеке",
                        subtitle = Formatters.trackCountLabel(results.tracks.size),
                    )
                }
                itemsIndexed(
                    items = results.tracks,
                    key = { _, t -> "sr_trk_${t.id}" },
                    contentType = { _, _ -> "track_row" },
                ) { idx, track ->
                    TrackListItem(
                        track = track,
                        isCurrentTrack = track.id == currentTrackId,
                        isPlaying = isPlaying,
                        onClick = {
                            onCommitQuery(query)
                            onPlayTracks(results.tracks, idx, "Поиск • Библиотека")
                        },
                        onToggleFavorite = { onToggleFavorite(track.id) },
                        onPlayNext = { onPlayNext(track) },
                        onAddToQueue = { onAddToQueue(track) },
                        onAddToPlaylist = { onAddToPlaylist(track) },
                        onShowDetails = { onShowDetails(track) },
                    )
                }
            }

            // Online search section
            if (includeOnline && onlineResults.isOffline && hasLocalResults) {
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CloudOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Нет интернета — показаны результаты из локальной библиотеки.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else if (includeOnline && !isOnlineSearching && !hasOnlineResults && onlineResults.errorType != null) {
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                            .clickable { onOpenOnlineDiagnostics() }
                            .testTag("search_online_full_not_found"),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = onlineResults.errorTitle ?: "Композиция не найдена",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = onlineResults.errorMessage
                                        ?: "Онлайн-каталоги не нашли доступных полных версий по запросу «$query».",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            if (includeOnline && onlineResults.artists.isNotEmpty()) {
                item { SectionHeader(title = "Исполнители онлайн") }
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(onlineResults.artists, key = { "sr_oa_${it.sourceType}_${it.id}" }) { artist ->
                            OnlineArtistTile(
                                artist = artist,
                                onClick = {
                                    onCommitQuery(query)
                                    onOpenOnlineArtist(artist)
                                },
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                }
            }

            if (includeOnline && onlineResults.albums.isNotEmpty()) {
                item { SectionHeader(title = "Альбомы онлайн") }
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(onlineResults.albums, key = { "sr_oalb_${it.sourceType}_${it.id}" }) { album ->
                            OnlineAlbumTile(
                                album = album,
                                onClick = {
                                    onCommitQuery(query)
                                    onOpenOnlineAlbum(album)
                                },
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                }
            }

            if (includeOnline && onlineResults.playlists.isNotEmpty()) {
                item { SectionHeader(title = "Плейлисты онлайн") }
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(onlineResults.playlists, key = { "sr_opl_${it.sourceType}_${it.id}" }) { playlist ->
                            OnlinePlaylistTile(
                                playlist = playlist,
                                onClick = {
                                    onCommitQuery(query)
                                    onOpenOnlinePlaylist(playlist)
                                },
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                }
            }

            if (includeOnline && onlineResults.tracks.isNotEmpty()) {
                item {
                    SectionHeader(
                        title = "Онлайн-каталог",
                        subtitle = Formatters.trackCountLabel(onlineResults.tracks.size),
                    )
                }
                itemsIndexed(
                    items = onlineResults.tracks,
                    key = { idx, t -> "sr_otrk_${t.sourceId}_${t.id}_$idx" },
                    contentType = { _, _ -> "track_row" },
                ) { idx, track ->
                    TrackListItem(
                        track = track,
                        isCurrentTrack = track.id == currentTrackId,
                        isPlaying = isPlaying,
                        onClick = {
                            onCommitQuery(query)
                            onPlayTracks(onlineResults.tracks, idx, "Онлайн • $query")
                        },
                        onToggleFavorite = { onToggleFavorite(track.id) },
                        onPlayNext = { onPlayNext(track) },
                        onAddToQueue = { onAddToQueue(track) },
                        onAddToPlaylist = { onAddToPlaylist(track) },
                        onShowDetails = { onShowDetails(track) },
                        downloadRecord = track.downloadUrl?.let { downloadByUrl[it] },
                        onDownloadClick = { onDownloadTrack(track) },
                    )
                }
            }
        }
    }
}
