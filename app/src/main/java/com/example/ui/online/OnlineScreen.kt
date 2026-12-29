package com.example.ui.online

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.DownloadRecord
import com.example.domain.model.OnlineAlbumItem
import com.example.domain.model.OnlineArtistItem
import com.example.domain.model.OnlineCatalogFilter
import com.example.domain.model.OnlineErrorType
import com.example.domain.model.OnlinePlaylistItem
import com.example.domain.model.OnlineSearchResult
import com.example.domain.model.RadioCategory
import com.example.domain.model.RadioStation
import com.example.domain.model.Track
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.MiniPlayingBars
import com.example.ui.components.SectionHeader
import com.example.ui.components.TrackArtwork
import com.example.ui.components.TrackListItem
import com.example.util.Formatters

private enum class OnlineSectionTab(val label: String) {
    MUSIC("Музыка"),
    RADIO("Радио"),
}

private val DISCOVERY_TAGS = listOf(
    "Synthwave",
    "Lo-Fi",
    "Ambient",
    "Jazz",
    "Rock",
    "Classical",
)

@Composable
fun OnlineScreen(
    query: String,
    filter: OnlineCatalogFilter,
    trendingTracks: List<Track>,
    isTrendingLoading: Boolean,
    trendingError: String?,
    searchResults: OnlineSearchResult,
    isSearching: Boolean,
    drillTitle: String?,
    drillSubtitle: String?,
    drillTracks: List<Track>,
    isDrillLoading: Boolean,
    drillError: OnlineErrorType? = null,
    downloads: List<DownloadRecord>,
    activeDownloadCount: Int,
    currentTrackId: Long?,
    isPlaying: Boolean,
    radioStations: List<RadioStation> = emptyList(),
    selectedRadioCategory: RadioCategory = RadioCategory.ALL,
    activeRadioStationId: String? = null,
    onSelectRadioCategory: (RadioCategory) -> Unit = {},
    onPlayRadioStation: (RadioStation) -> Unit = {},
    onQueryChange: (String) -> Unit,
    onSelectFilter: (OnlineCatalogFilter) -> Unit,
    onRefreshTrending: () -> Unit,
    onPlayTracks: (List<Track>, Int, String) -> Unit,
    onOpenAlbum: (OnlineAlbumItem) -> Unit,
    onOpenArtist: (OnlineArtistItem) -> Unit,
    onOpenPlaylist: (OnlinePlaylistItem) -> Unit = {},
    onCloseDrillDown: () -> Unit,
    onToggleFavorite: (Long) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit = {},
    onShowDetails: (Track) -> Unit,
    onDownloadTrack: (Track) -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenDiagnostics: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    var activeTab by rememberSaveable { mutableStateOf(OnlineSectionTab.MUSIC) }
    val downloadByUrl = remember(downloads) {
        downloads.associateBy { it.downloadUrl }
    }

    if (drillTitle != null) {
        BackHandler(onBack = onCloseDrillDown)
        Column(modifier = modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onCloseDrillDown,
                    modifier = Modifier.minimumInteractiveComponentSize(),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Назад",
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = drillTitle,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!drillSubtitle.isNullOrBlank()) {
                        Text(
                            text = drillSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (drillTracks.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            onPlayTracks(drillTracks, drillTracks.indices.random(), drillTitle)
                        },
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
            if (isDrillLoading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.dp))
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            if (!isDrillLoading && drillTracks.isEmpty()) {
                val err = drillError ?: OnlineErrorType.FULL_VERSION_UNAVAILABLE
                EmptyStatePanel(
                    title = err.title,
                    subtitle = err.defaultMessage,
                    icon = Icons.Rounded.CloudOff,
                    actionLabel = "Назад",
                    onAction = onCloseDrillDown,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    itemsIndexed(
                        items = drillTracks,
                        key = { idx, t -> "od_${t.id}_$idx" },
                        contentType = { _, _ -> "track_row" },
                    ) { index, track ->
                        TrackListItem(
                            track = track,
                            isCurrentTrack = track.id == currentTrackId,
                            isPlaying = isPlaying,
                            onClick = { onPlayTracks(drillTracks, index, drillTitle) },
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
        return
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Header + Downloads + Refresh
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Онлайн",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = "Музыка и прямой эфир",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onOpenDiagnostics,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("online_diagnostics_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BugReport,
                        contentDescription = "Диагностика онлайн-поиска",
                    )
                }

                IconButton(
                    onClick = onOpenDownloads,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("online_downloads_button"),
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

                IconButton(
                    onClick = onRefreshTrending,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("online_refresh_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Обновить каталог",
                    )
                }
            }
        }

        // Yandex-style segmented selector: Музыка | Радио
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                OnlineSectionTab.entries.forEach { tab ->
                    val selected = activeTab == tab
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                        contentColor = if (selected) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { activeTab = tab }
                            .testTag("online_tab_${tab.name.lowercase()}"),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Icon(
                                imageVector = if (tab == OnlineSectionTab.MUSIC) Icons.Rounded.MusicNote else Icons.Rounded.Radio,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = tab.label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }

        if (activeTab == OnlineSectionTab.RADIO) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(RadioCategory.entries, key = { it.key }) { cat ->
                    FilterChip(
                        selected = selectedRadioCategory == cat,
                        onClick = { onSelectRadioCategory(cat) },
                        label = { Text(cat.label) },
                        modifier = Modifier.testTag("radio_cat_${cat.key}"),
                    )
                }
            }

            if (radioStations.isEmpty()) {
                EmptyStatePanel(
                    title = "Станций не найдено",
                    subtitle = "Попробуйте выбрать другую категорию радио.",
                    icon = Icons.Rounded.Radio,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(
                        items = radioStations,
                        key = { it.id },
                        contentType = { "radio_station_row" },
                    ) { station ->
                        RadioStationRow(
                            station = station,
                            isActive = station.id == activeRadioStationId,
                            isPlaying = isPlaying && station.id == activeRadioStationId,
                            onClick = { onPlayRadioStation(station) },
                        )
                    }
                    item { Spacer(modifier = Modifier.height(16.dp)) }
                }
            }
            return@Column
        }

        // Search input
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = { Text("Поиск треков, альбомов, исполнителей") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(
                        onClick = { onQueryChange("") },
                        modifier = Modifier.minimumInteractiveComponentSize(),
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Очистить")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .testTag("online_search_input"),
        )

        if (query.isBlank()) {
            // Discovery tags + Trending
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(DISCOVERY_TAGS) { tag ->
                    AssistChip(
                        onClick = { onQueryChange(tag) },
                        label = { Text(tag) },
                    )
                }
            }

            if (isTrendingLoading) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                )
            }

            if (trendingTracks.isEmpty() && !isTrendingLoading) {
                EmptyStatePanel(
                    title = trendingError ?: "Онлайн-каталог пуст",
                    subtitle = "Проверьте интернет-соединение или попробуйте обновить подборку.",
                    icon = Icons.Rounded.CloudOff,
                    actionLabel = "Повторить",
                    onAction = onRefreshTrending,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    item {
                        SectionHeader(
                            title = "Популярное сейчас",
                            subtitle = Formatters.trackCountLabel(trendingTracks.size),
                        )
                    }

                    itemsIndexed(
                        items = trendingTracks,
                        key = { idx, t -> "tr_${t.id}_$idx" },
                        contentType = { _, _ -> "track_row" },
                    ) { index, track ->
                        TrackListItem(
                            track = track,
                            isCurrentTrack = track.id == currentTrackId,
                            isPlaying = isPlaying,
                            onClick = { onPlayTracks(trendingTracks, index, "Онлайн • Популярное") },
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
        } else {
            // Filter chips for active search
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(OnlineCatalogFilter.entries) { item ->
                    FilterChip(
                        selected = filter == item,
                        onClick = { onSelectFilter(item) },
                        label = { Text(item.label) },
                        modifier = Modifier.testTag("online_filter_${item.name.lowercase()}"),
                    )
                }
            }

            if (isSearching) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                )
            }

            val showArtists = (filter == OnlineCatalogFilter.ALL || filter == OnlineCatalogFilter.ARTISTS) &&
                searchResults.artists.isNotEmpty()
            val showAlbums = (filter == OnlineCatalogFilter.ALL || filter == OnlineCatalogFilter.ALBUMS) &&
                searchResults.albums.isNotEmpty()
            val showPlaylists = (filter == OnlineCatalogFilter.ALL || filter == OnlineCatalogFilter.PLAYLISTS) &&
                searchResults.playlists.isNotEmpty()
            val showTracks = (filter == OnlineCatalogFilter.ALL || filter == OnlineCatalogFilter.TRACKS) &&
                searchResults.tracks.isNotEmpty()

            if (!isSearching && !showArtists && !showAlbums && !showPlaylists && !showTracks) {
                val resolvedTitle = when {
                    searchResults.isOffline -> "Нет подключения к интернету"
                    !searchResults.errorTitle.isNullOrBlank() -> searchResults.errorTitle
                    else -> OnlineErrorType.TRACK_NOT_FOUND.title
                }
                val resolvedSubtitle = searchResults.errorMessage
                    ?: "По запросу «$query» композиции в каталоге не найдены."
                EmptyStatePanel(
                    title = resolvedTitle,
                    subtitle = resolvedSubtitle,
                    icon = if (searchResults.isOffline || searchResults.errorType == OnlineErrorType.SOURCE_UNAVAILABLE) {
                        Icons.Rounded.CloudOff
                    } else {
                        Icons.Rounded.Search
                    },
                    actionLabel = "Диагностика",
                    onAction = onOpenDiagnostics,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    if (showArtists) {
                        item { SectionHeader(title = "Исполнители") }
                        item {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                items(searchResults.artists, key = { "oa_${it.sourceType}_${it.id}" }) { artist ->
                                    OnlineArtistTile(
                                        artist = artist,
                                        onClick = { onOpenArtist(artist) },
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                    }

                    if (showAlbums) {
                        item { SectionHeader(title = "Альбомы") }
                        item {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                items(searchResults.albums, key = { "oalb_${it.sourceType}_${it.id}" }) { album ->
                                    OnlineAlbumTile(
                                        album = album,
                                        onClick = { onOpenAlbum(album) },
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                    }

                    if (showPlaylists) {
                        item { SectionHeader(title = "Плейлисты") }
                        item {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                items(searchResults.playlists, key = { "opl_${it.sourceType}_${it.id}" }) { playlist ->
                                    OnlinePlaylistTile(
                                        playlist = playlist,
                                        onClick = { onOpenPlaylist(playlist) },
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                    }

                    if (showTracks) {
                        item {
                            SectionHeader(
                                title = "Треки",
                                subtitle = Formatters.trackCountLabel(searchResults.tracks.size),
                            )
                        }
                        itemsIndexed(
                            items = searchResults.tracks,
                            key = { idx, t -> "os_${t.sourceId}_${t.id}_$idx" },
                            contentType = { _, _ -> "track_row" },
                        ) { index, track ->
                            TrackListItem(
                                track = track,
                                isCurrentTrack = track.id == currentTrackId,
                                isPlaying = isPlaying,
                                onClick = { onPlayTracks(searchResults.tracks, index, "Онлайн • $query") },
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
    }
}

@Composable
fun OnlineAlbumTile(
    album: OnlineAlbumItem,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(138.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(2.dp),
    ) {
        Box {
            TrackArtwork(
                trackUri = null,
                albumArtUri = null,
                trackId = -album.id.hashCode().toLong(),
                onlineArtUrl = album.artworkUrl,
                title = album.title,
                artist = album.artist,
                contentDescription = album.title,
                modifier = Modifier.size(134.dp),
                cornerRadius = 12.dp,
                targetSizePx = 220,
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = album.title,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = album.artist,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun OnlineArtistTile(
    artist: OnlineArtistItem,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(102.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        TrackArtwork(
            trackUri = null,
            albumArtUri = null,
            trackId = -artist.id.hashCode().toLong(),
            onlineArtUrl = artist.artworkUrl,
            title = artist.name,
            artist = artist.name,
            contentDescription = artist.name,
            modifier = Modifier.size(88.dp),
            cornerRadius = 44.dp,
            targetSizePx = 192,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = artist.name,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun OnlinePlaylistTile(
    playlist: OnlinePlaylistItem,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(138.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(2.dp),
    ) {
        Box {
            TrackArtwork(
                trackUri = null,
                albumArtUri = null,
                trackId = -playlist.id.hashCode().toLong(),
                onlineArtUrl = playlist.artworkUrl,
                title = playlist.title,
                artist = playlist.creator,
                contentDescription = playlist.title,
                modifier = Modifier.size(134.dp),
                cornerRadius = 12.dp,
                targetSizePx = 220,
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = playlist.title,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = playlist.creator,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun RadioStationRow(
    station: RadioStation,
    isActive: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isActive) primary.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainer,
        border = if (isActive) BorderStroke(1.dp, primary.copy(alpha = 0.55f)) else null,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("radio_station_${station.id}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(station.accentColor.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center,
            ) {
                if (isActive && isPlaying) {
                    MiniPlayingBars(color = station.accentColor)
                } else {
                    Icon(
                        imageVector = if (isActive) Icons.Rounded.GraphicEq else Icons.Rounded.Radio,
                        contentDescription = station.name,
                        tint = station.accentColor,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = station.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                    color = if (isActive) primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${station.subtitle} • ${station.bitrateLabel}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (isActive) primary else MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Text(
                    text = "ЭФИР",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp,
                    ),
                    color = if (isActive) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
    }
}
