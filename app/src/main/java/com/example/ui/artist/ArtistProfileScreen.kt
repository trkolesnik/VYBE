package com.example.ui.artist

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.domain.model.AlbumGroup
import com.example.domain.model.ArtistGroup
import com.example.domain.model.ArtistProfileData
import com.example.domain.model.DownloadRecord
import com.example.domain.model.OnlineAlbumItem
import com.example.domain.model.OnlineArtistItem
import com.example.domain.model.Track
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.FormatPill
import com.example.ui.components.SectionHeader
import com.example.ui.components.TrackArtwork
import com.example.ui.components.TrackListItem
import com.example.ui.online.OnlineAlbumTile
import com.example.ui.online.OnlineArtistTile
import com.example.util.Formatters

sealed interface ArtistProfileUiState {
    data object Idle : ArtistProfileUiState
    data class Loading(val artistName: String, val artworkUrl: String? = null) : ArtistProfileUiState
    data class Ready(val profile: ArtistProfileData) : ArtistProfileUiState
    data class Error(val artistName: String, val message: String) : ArtistProfileUiState
}

private enum class ArtistProfileTab(val label: String) {
    MAIN("Главное"),
    TRACKS("Треки"),
    ALBUMS("Альбомы"),
    SIMILAR("Похожие"),
    INFO("Информация"),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ArtistProfileScreen(
    state: ArtistProfileUiState,
    downloads: List<DownloadRecord>,
    currentTrackId: Long?,
    isPlaying: Boolean,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onToggleFollow: (ArtistProfileData) -> Unit,
    onPlayTracks: (List<Track>, Int, Boolean, String) -> Unit,
    onOpenLocalAlbum: (AlbumGroup) -> Unit,
    onOpenOnlineAlbum: (OnlineAlbumItem) -> Unit,
    onOpenOnlineArtist: (OnlineArtistItem) -> Unit,
    onOpenLocalArtist: (ArtistGroup) -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onShowDetails: (Track) -> Unit,
    onDownloadTrack: (Track) -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)

    when (state) {
        ArtistProfileUiState.Idle -> {
            Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }

        is ArtistProfileUiState.Loading -> {
            Column(modifier = modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("artist_profile_back"),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Назад")
                    }
                    Text(
                        text = state.artistName,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = "Загружаем профиль «${state.artistName}»…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        is ArtistProfileUiState.Error -> {
            Column(modifier = modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("artist_profile_back"),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Назад")
                    }
                    Text(
                        text = state.artistName,
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
                EmptyStatePanel(
                    title = "Не удалось загрузить профиль",
                    subtitle = state.message,
                    icon = Icons.Rounded.Person,
                    actionLabel = "Повторить",
                    onAction = onRetry,
                )
            }
        }

        is ArtistProfileUiState.Ready -> {
            val profile = state.profile
            val downloadByUrl = remember(downloads) { downloads.associateBy { it.downloadUrl } }
            val visibleTabs = remember(profile) {
                buildList {
                    add(ArtistProfileTab.MAIN)
                    if (profile.allTracks.isNotEmpty()) add(ArtistProfileTab.TRACKS)
                    if (profile.localAlbums.isNotEmpty() || profile.onlineAlbums.isNotEmpty()) {
                        add(ArtistProfileTab.ALBUMS)
                    }
                    if (profile.similarArtists.isNotEmpty() || profile.similarLocalArtists.isNotEmpty()) {
                        add(ArtistProfileTab.SIMILAR)
                    }
                    add(ArtistProfileTab.INFO)
                }
            }
            var selectedTab by rememberSaveable(profile.artistKey) { mutableStateOf(ArtistProfileTab.MAIN) }
            if (selectedTab !in visibleTabs) {
                selectedTab = ArtistProfileTab.MAIN
            }

            LazyColumn(
                modifier = modifier
                    .fillMaxSize()
                    .testTag("artist_profile_screen"),
                contentPadding = PaddingValues(bottom = 32.dp),
            ) {
                // Hero Banner
                item {
                    ArtistHeroHeader(
                        profile = profile,
                        onBack = onBack,
                        onPlay = {
                            val queue = profile.topTracks.ifEmpty { profile.allTracks }
                            if (queue.isNotEmpty()) {
                                onPlayTracks(queue, 0, false, profile.name)
                            }
                        },
                        onShuffle = {
                            val queue = profile.allTracks.ifEmpty { profile.topTracks }
                            if (queue.isNotEmpty()) {
                                onPlayTracks(queue, queue.indices.random(), true, profile.name)
                            }
                        },
                        onToggleFollow = { onToggleFollow(profile) },
                    )
                }

                // Category Chips Tab Bar
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(visibleTabs, key = { it.name }) { tab ->
                            FilterChip(
                                selected = selectedTab == tab,
                                onClick = { selectedTab = tab },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("artist_tab_${tab.name.lowercase()}"),
                            )
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                }

                when (selectedTab) {
                    ArtistProfileTab.MAIN -> {
                        if (profile.allTracks.isEmpty() && profile.onlineAlbums.isEmpty() && profile.localAlbums.isEmpty()) {
                            item {
                                EmptyStatePanel(
                                    title = "Треки исполнителя не найдены",
                                    subtitle = "Нет локальных файлов или доступных полных треков для «${profile.name}».",
                                    icon = Icons.Rounded.MusicNote,
                                    actionLabel = "Обновить",
                                    onAction = onRetry,
                                )
                            }
                        } else {
                            // Popular Tracks (Top 5)
                            val popular = profile.topTracks.take(5)
                            if (popular.isNotEmpty()) {
                                item {
                                    SectionHeader(
                                        title = "Популярные треки",
                                        subtitle = Formatters.trackCountLabel(profile.allTracks.size),
                                        actionText = if (profile.allTracks.size > 5) "Смотреть всё" else null,
                                        onActionClick = if (profile.allTracks.size > 5) {
                                            { selectedTab = ArtistProfileTab.TRACKS }
                                        } else {
                                            null
                                        },
                                    )
                                }
                                itemsIndexed(popular, key = { idx, t -> "ap_pop_${t.id}_$idx" }) { index, track ->
                                    TrackListItem(
                                        track = track,
                                        isCurrentTrack = track.id == currentTrackId,
                                        isPlaying = isPlaying,
                                        onClick = { onPlayTracks(popular, index, false, profile.name) },
                                        onToggleFavorite = { onToggleFavorite(track) },
                                        onPlayNext = { onPlayNext(track) },
                                        onAddToQueue = { onAddToQueue(track) },
                                        onAddToPlaylist = { onAddToPlaylist(track) },
                                        onShowDetails = { onShowDetails(track) },
                                        downloadRecord = track.downloadUrl?.let { downloadByUrl[it] },
                                        onDownloadClick = { onDownloadTrack(track) },
                                    )
                                }
                            }

                            // Latest Release Highlight Card
                            val latestLocalAlbum = profile.localAlbums.maxByOrNull { it.year ?: 0 }
                            val latestOnlineAlbum = profile.onlineAlbums.firstOrNull()
                            val latestSingle = profile.topTracks.firstOrNull()
                            if (latestLocalAlbum != null || latestOnlineAlbum != null || latestSingle != null) {
                                item {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    SectionHeader(title = "Недавний релиз")
                                    RecentReleaseCard(
                                        artistName = profile.name,
                                        localAlbum = latestLocalAlbum,
                                        onlineAlbum = if (latestLocalAlbum == null) latestOnlineAlbum else null,
                                        singleTrack = if (latestLocalAlbum == null && latestOnlineAlbum == null) latestSingle else null,
                                        onOpenLocalAlbum = onOpenLocalAlbum,
                                        onOpenOnlineAlbum = onOpenOnlineAlbum,
                                        onPlaySingle = { tr -> onPlayTracks(listOf(tr), 0, false, profile.name) },
                                    )
                                }
                            }

                            // Albums Row
                            if (profile.localAlbums.isNotEmpty() || profile.onlineAlbums.isNotEmpty()) {
                                item {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    SectionHeader(
                                        title = "Альбомы",
                                        actionText = "Все",
                                        onActionClick = { selectedTab = ArtistProfileTab.ALBUMS },
                                    )
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        items(profile.localAlbums, key = { "ap_loc_alb_${it.id}" }) { album ->
                                            LocalAlbumTile(album = album, onClick = { onOpenLocalAlbum(album) })
                                        }
                                        items(profile.onlineAlbums, key = { "ap_onl_alb_${it.sourceType}_${it.id}" }) { album ->
                                            OnlineAlbumTile(album = album, onClick = { onOpenOnlineAlbum(album) })
                                        }
                                    }
                                }
                            }

                            // Similar Artists Row
                            if (profile.similarArtists.isNotEmpty() || profile.similarLocalArtists.isNotEmpty()) {
                                item {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    SectionHeader(
                                        title = "Похожие исполнители",
                                        actionText = if (profile.similarArtists.size + profile.similarLocalArtists.size > 4) "Все" else null,
                                        onActionClick = { selectedTab = ArtistProfileTab.SIMILAR },
                                    )
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        items(profile.similarArtists, key = { "ap_sim_onl_${it.sourceType}_${it.id}" }) { similar ->
                                            OnlineArtistTile(artist = similar, onClick = { onOpenOnlineArtist(similar) })
                                        }
                                        items(profile.similarLocalArtists, key = { "ap_sim_loc_${it.name}" }) { similar ->
                                            LocalArtistTile(artist = similar, onClick = { onOpenLocalArtist(similar) })
                                        }
                                    }
                                }
                            }
                        }
                    }

                    ArtistProfileTab.TRACKS -> {
                        item {
                            SectionHeader(
                                title = "Все треки",
                                subtitle = Formatters.trackCountLabel(profile.allTracks.size),
                            )
                        }
                        itemsIndexed(profile.allTracks, key = { idx, t -> "ap_all_${t.id}_$idx" }) { index, track ->
                            TrackListItem(
                                track = track,
                                isCurrentTrack = track.id == currentTrackId,
                                isPlaying = isPlaying,
                                onClick = { onPlayTracks(profile.allTracks, index, false, profile.name) },
                                onToggleFavorite = { onToggleFavorite(track) },
                                onPlayNext = { onPlayNext(track) },
                                onAddToQueue = { onAddToQueue(track) },
                                onAddToPlaylist = { onAddToPlaylist(track) },
                                onShowDetails = { onShowDetails(track) },
                                downloadRecord = track.downloadUrl?.let { downloadByUrl[it] },
                                onDownloadClick = { onDownloadTrack(track) },
                            )
                        }
                    }

                    ArtistProfileTab.ALBUMS -> {
                        if (profile.localAlbums.isNotEmpty()) {
                            item { SectionHeader(title = "В вашей библиотеке") }
                            item {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    items(profile.localAlbums, key = { "tab_loc_alb_${it.id}" }) { album ->
                                        LocalAlbumTile(album = album, onClick = { onOpenLocalAlbum(album) })
                                    }
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                            }
                        }
                        if (profile.onlineAlbums.isNotEmpty()) {
                            item { SectionHeader(title = "Онлайн-релизы") }
                            item {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    items(profile.onlineAlbums, key = { "tab_onl_alb_${it.sourceType}_${it.id}" }) { album ->
                                        OnlineAlbumTile(album = album, onClick = { onOpenOnlineAlbum(album) })
                                    }
                                }
                            }
                        }
                    }

                    ArtistProfileTab.SIMILAR -> {
                        if (profile.similarArtists.isNotEmpty()) {
                            item { SectionHeader(title = "Похожие в каталоге") }
                            item {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    items(profile.similarArtists, key = { "tab_sim_onl_${it.sourceType}_${it.id}" }) { similar ->
                                        OnlineArtistTile(artist = similar, onClick = { onOpenOnlineArtist(similar) })
                                    }
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                            }
                        }
                        if (profile.similarLocalArtists.isNotEmpty()) {
                            item { SectionHeader(title = "Похожие в вашей библиотеке") }
                            item {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    items(profile.similarLocalArtists, key = { "tab_sim_loc_${it.name}" }) { similar ->
                                        LocalArtistTile(artist = similar, onClick = { onOpenLocalArtist(similar) })
                                    }
                                }
                            }
                        }
                    }

                    ArtistProfileTab.INFO -> {
                        item {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = Icons.Rounded.Info,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = "Статистика и источник",
                                                style = MaterialTheme.typography.titleMedium,
                                            )
                                        }
                                        Text(
                                            text = "Источник: ${profile.sourceName}",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Text(
                                            text = "Прослушиваний в VYBE: ${profile.totalPlays}",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Text(
                                            text = "Доступно треков: ${profile.allTracks.size} • Альбомов: ${profile.localAlbums.size + profile.onlineAlbums.size}",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        if (!profile.listenersLabel.isNullOrBlank()) {
                                            Text(
                                                text = profile.listenersLabel,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                }

                                if (profile.genres.isNotEmpty()) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            text = "Жанры",
                                            style = MaterialTheme.typography.titleMedium,
                                        )
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            profile.genres.forEach { genre ->
                                                AssistChip(
                                                    onClick = {},
                                                    label = { Text(genre) },
                                                )
                                            }
                                        }
                                    }
                                }

                                if (!profile.bio.isNullOrBlank()) {
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainer,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(16.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Text(
                                                text = "Об исполнителе",
                                                style = MaterialTheme.typography.titleMedium,
                                            )
                                            Text(
                                                text = profile.bio,
                                                style = MaterialTheme.typography.bodyMedium,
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
    }
}

@Composable
private fun ArtistHeroHeader(
    profile: ArtistProfileData,
    onBack: () -> Unit,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    onToggleFollow: () -> Unit,
) {
    val sample = profile.topTracks.firstOrNull() ?: profile.allTracks.firstOrNull()
    val bgColor = MaterialTheme.colorScheme.background
    val hasTracks = profile.allTracks.isNotEmpty()

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                        bgColor,
                    ),
                ),
            ),
    ) {
        if (!profile.artworkUrl.isNullOrBlank()) {
            AsyncImage(
                model = profile.artworkUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(250.dp)
                    .alpha(0.28f),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(250.dp)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                bgColor.copy(alpha = 0.28f),
                                bgColor.copy(alpha = 0.72f),
                                bgColor,
                            ),
                        ),
                    ),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.65f))
                        .testTag("artist_profile_back"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Назад",
                    )
                }

                IconButton(
                    onClick = onToggleFollow,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.65f))
                        .testTag("artist_profile_follow_icon"),
                ) {
                    Icon(
                        imageVector = if (profile.isFollowed) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = if (profile.isFollowed) "Убрать из любимых исполнителей" else "Добавить в любимые исполнители",
                        tint = if (profile.isFollowed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TrackArtwork(
                    trackUri = sample?.contentUri,
                    albumArtUri = sample?.albumArtUri,
                    trackId = sample?.id ?: profile.artistKey.hashCode().toLong(),
                    customArtPath = sample?.customArtPath,
                    filePath = sample?.filePath.orEmpty(),
                    onlineArtUrl = profile.artworkUrl ?: sample?.onlineArtUrl,
                    title = profile.name,
                    artist = profile.name,
                    contentDescription = profile.name,
                    modifier = Modifier.size(86.dp),
                    cornerRadius = 43.dp,
                )
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    FormatPill(text = "ИСПОЛНИТЕЛЬ • ${profile.sourceName}")
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = profile.name,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val metaParts = buildList {
                        if (!profile.listenersLabel.isNullOrBlank()) add(profile.listenersLabel)
                        if (profile.allTracks.isNotEmpty()) add(Formatters.trackCountLabel(profile.allTracks.size))
                        val albumCount = profile.localAlbums.size + profile.onlineAlbums.size
                        if (albumCount > 0) add("$albumCount альб.")
                    }
                    if (metaParts.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = metaParts.joinToString(" • "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onPlay,
                    enabled = hasTracks,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("artist_profile_play_button"),
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Слушать", maxLines = 1, softWrap = false)
                }

                OutlinedButton(
                    onClick = onShuffle,
                    enabled = hasTracks,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("artist_profile_shuffle_button"),
                ) {
                    Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Перемешать", maxLines = 1, softWrap = false)
                }

                OutlinedButton(
                    onClick = onToggleFollow,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(
                        1.dp,
                        if (profile.isFollowed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (profile.isFollowed) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                        } else {
                            Color.Transparent
                        },
                        contentColor = if (profile.isFollowed) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("artist_profile_follow_button"),
                ) {
                    Icon(
                        imageVector = if (profile.isFollowed) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = if (profile.isFollowed) "В избранном" else "Нравится",
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun RecentReleaseCard(
    artistName: String,
    localAlbum: AlbumGroup?,
    onlineAlbum: OnlineAlbumItem?,
    singleTrack: Track?,
    onOpenLocalAlbum: (AlbumGroup) -> Unit,
    onOpenOnlineAlbum: (OnlineAlbumItem) -> Unit,
    onPlaySingle: (Track) -> Unit,
) {
    val title: String
    val subtitle: String
    val badge: String
    val onClick: () -> Unit

    when {
        localAlbum != null -> {
            title = localAlbum.title
            subtitle = buildList {
                localAlbum.year?.let { add(it.toString()) }
                add(Formatters.trackCountLabel(localAlbum.tracks.size))
            }.joinToString(" • ")
            badge = "АЛЬБОМ В БИБЛИОТЕКЕ"
            onClick = { onOpenLocalAlbum(localAlbum) }
        }
        onlineAlbum != null -> {
            title = onlineAlbum.title
            subtitle = buildList {
                onlineAlbum.year?.let { add(it.toString()) }
                if (onlineAlbum.trackCount > 0) add("${onlineAlbum.trackCount} треков")
                add(onlineAlbum.sourceName)
            }.joinToString(" • ")
            badge = "РЕЛИЗ • ${onlineAlbum.sourceName.uppercase()}"
            onClick = { onOpenOnlineAlbum(onlineAlbum) }
        }
        singleTrack != null -> {
            title = singleTrack.title
            subtitle = "${singleTrack.artist} • ${Formatters.formatDuration(singleTrack.durationMs)}"
            badge = "ПОПУЛЯРНЫЙ СИНГЛ"
            onClick = { onPlaySingle(singleTrack) }
        }
        else -> return
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("artist_recent_release_card"),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TrackArtwork(
                trackUri = localAlbum?.sampleTrack?.contentUri ?: singleTrack?.contentUri,
                albumArtUri = localAlbum?.sampleTrack?.albumArtUri ?: singleTrack?.albumArtUri,
                trackId = localAlbum?.sampleTrack?.id ?: singleTrack?.id ?: title.hashCode().toLong(),
                customArtPath = localAlbum?.customArtPath ?: singleTrack?.customArtPath,
                filePath = localAlbum?.sampleTrack?.filePath ?: singleTrack?.filePath.orEmpty(),
                onlineArtUrl = onlineAlbum?.artworkUrl ?: singleTrack?.onlineArtUrl,
                title = title,
                artist = artistName,
                contentDescription = title,
                modifier = Modifier.size(68.dp),
                cornerRadius = 10.dp,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(modifier = Modifier.height(3.dp))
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
            Spacer(modifier = Modifier.width(8.dp))
            Icon(
                imageVector = if (singleTrack != null && localAlbum == null && onlineAlbum == null) {
                    Icons.Rounded.PlayArrow
                } else {
                    Icons.Rounded.Album
                },
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun LocalAlbumTile(
    album: AlbumGroup,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(138.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(2.dp),
    ) {
        TrackArtwork(
            trackUri = album.sampleTrack.contentUri,
            albumArtUri = album.sampleTrack.albumArtUri,
            trackId = album.sampleTrack.id,
            customArtPath = album.customArtPath ?: album.sampleTrack.customArtPath,
            filePath = album.sampleTrack.filePath,
            onlineArtUrl = album.sampleTrack.onlineArtUrl,
            title = album.title,
            artist = album.artist,
            contentDescription = album.title,
            modifier = Modifier.size(134.dp),
            cornerRadius = 12.dp,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = album.title,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = buildList {
                album.year?.let { add(it.toString()) }
                add(Formatters.trackCountLabel(album.tracks.size))
            }.joinToString(" • "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun LocalArtistTile(
    artist: ArtistGroup,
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
            trackUri = artist.sampleTrack.contentUri,
            albumArtUri = artist.sampleTrack.albumArtUri,
            trackId = artist.sampleTrack.id,
            customArtPath = artist.sampleTrack.customArtPath,
            filePath = artist.sampleTrack.filePath,
            onlineArtUrl = artist.sampleTrack.onlineArtUrl,
            title = artist.name,
            artist = artist.name,
            contentDescription = artist.name,
            modifier = Modifier.size(88.dp),
            cornerRadius = 44.dp,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = artist.name,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        Text(
            text = Formatters.trackCountLabel(artist.tracks.size),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}
