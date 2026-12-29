package com.example.ui.home

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.AlbumGroup
import com.example.domain.model.FavoriteArtistItem
import com.example.domain.model.LocalMix
import com.example.domain.model.MoodCollection
import com.example.domain.model.OnlineAlbumItem
import com.example.domain.model.PlaylistWithTracks
import com.example.domain.model.RadioStation
import com.example.domain.model.Track
import com.example.domain.model.WaveFeedbackType
import com.example.domain.model.WaveMood
import com.example.domain.model.WaveUiState
import com.example.ui.LibraryCollections
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.FormatPill
import com.example.ui.components.PlaylistCoverArtwork
import com.example.ui.components.SectionHeader
import com.example.ui.components.TrackArtwork
import com.example.ui.components.TrackListItem
import com.example.ui.account.AccountAvatarButton
import com.example.ui.account.AccountUiState
import com.example.ui.online.OnlineAlbumTile
import com.example.ui.theme.LocalAnimationsEnabled
import com.example.util.Formatters
import java.util.Calendar
import kotlin.math.sin

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    hasPermission: Boolean,
    isScanning: Boolean,
    isOnlineAvailable: Boolean,
    allTracks: List<Track>,
    recentlyPlayed: List<Track>,
    personalRecommendations: List<Track>,
    trendingOnlineTracks: List<Track>,
    newOnlineAlbums: List<OnlineAlbumItem>,
    favoriteArtists: List<FavoriteArtistItem>,
    moodCollections: List<MoodCollection>,
    waveState: WaveUiState,
    collections: LibraryCollections,
    playlists: List<PlaylistWithTracks>,
    currentTrack: Track?,
    isPlaying: Boolean,
    onRequestPermission: () -> Unit,
    onRescan: () -> Unit,
    onShuffleAll: () -> Unit,
    onContinueLast: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onStartMyWave: (WaveMood?) -> Unit,
    onWaveFeedback: (Track, WaveFeedbackType) -> Unit,
    onUnblockWaveArtist: (String) -> Unit,
    onPlayMoodCollection: (MoodCollection) -> Unit,
    onPlayTracks: (List<Track>, Int, String) -> Unit,
    onOpenAlbum: (AlbumGroup) -> Unit,
    onOpenOnlineAlbum: (OnlineAlbumItem) -> Unit,
    onOpenFavoriteArtist: (FavoriteArtistItem) -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onShowDetails: (Track) -> Unit,
    onOpenPlaylist: (Long) -> Unit,
    onCreatePlaylistClick: () -> Unit,
    onOpenAllSongs: () -> Unit,
    onOpenFavorites: () -> Unit,
    onOpenOnlineTab: () -> Unit,
    radioStations: List<RadioStation> = emptyList(),
    onPlayRadioStation: (RadioStation) -> Unit = {},
    accountState: AccountUiState = AccountUiState(),
    onOpenAccount: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val greeting = remember {
        when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 5..11 -> "Доброе утро"
            in 12..17 -> "Добрый день"
            in 18..22 -> "Добрый вечер"
            else -> "Ночной эфир"
        }
    }

    var showWaveTuneSheet by remember { mutableStateOf(false) }

    val currentTrackId = currentTrack?.id
    val continueTrack = currentTrack ?: recentlyPlayed.firstOrNull()
    val combinedFavorites = remember(playlists, collections.favorites) {
        playlists.firstOrNull { it.isSystemFavorites }?.tracks?.takeIf { it.isNotEmpty() }
            ?: collections.favorites
    }

    if (showWaveTuneSheet) {
        ModalBottomSheet(
            onDismissRequest = { showWaveTuneSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Настройка «Моей волны»",
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text(
                    text = "Выберите настроение потока. Волна учитывает ваши лайки, прослушивания, избранных исполнителей и пропуски.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    WaveMood.entries.forEach { mood ->
                        FilterChip(
                            selected = waveState.selectedMood == mood,
                            onClick = {
                                showWaveTuneSheet = false
                                onStartMyWave(mood)
                            },
                            label = { Text(mood.label) },
                            modifier = Modifier.testTag("wave_mood_${mood.key}"),
                        )
                    }
                }

                if (waveState.blockedArtists.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Скрытые исполнители",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        waveState.blockedArtists.sorted().forEach { blockedName ->
                            AssistChip(
                                onClick = { onUnblockWaveArtist(blockedName) },
                                label = { Text(blockedName) },
                                trailingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Вернуть $blockedName",
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }

    val primaryColor = MaterialTheme.colorScheme.primary
    val headerBrush = remember(primaryColor) {
        Brush.verticalGradient(
            colors = listOf(
                primaryColor.copy(alpha = 0.14f),
                Color.Transparent,
            ),
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 28.dp),
    ) {
        // Header & Greeting
        item(key = "home_header", contentType = "home_header") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(headerBrush)
                    .padding(horizontal = 16.dp, vertical = 18.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "VYBE",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = greeting,
                            style = MaterialTheme.typography.displaySmall,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = "Music, without distractions",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (hasPermission) {
                            IconButton(
                                onClick = onRescan,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("home_rescan_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = "Обновить библиотеку",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        AccountAvatarButton(
                            state = accountState,
                            onClick = onOpenAccount,
                        )
                    }
                }

                if (!isOnlineAvailable) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CloudOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Офлайн-режим • доступны локальная библиотека и скачанные треки",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                if (isScanning) {
                    Spacer(modifier = Modifier.height(10.dp))
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .clip(RoundedCornerShape(1.dp)),
                    )
                }

                if (hasPermission && allTracks.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = onShuffleAll,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("home_shuffle_all_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shuffle,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Перемешать", maxLines = 1, softWrap = false)
                        }

                        OutlinedButton(
                            onClick = onOpenAllSongs,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("home_all_songs_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = Formatters.trackCountLabel(allTracks.size),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        // Моя волна Hero Card (available anytime!)
        item(key = "home_my_wave", contentType = "wave_hero") {
            MyWaveHeroCard(
                waveState = waveState,
                isWavePlaying = waveState.isWaveActive && isPlaying,
                currentTrack = currentTrack,
                onPlayPauseWave = { onStartMyWave(null) },
                onOpenTune = { showWaveTuneSheet = true },
                onWaveFeedback = onWaveFeedback,
            )
            Spacer(modifier = Modifier.height(14.dp))
        }

        // Радио в эфире
        if (radioStations.isNotEmpty()) {
            item(key = "home_radio", contentType = "radio_shelf") {
                SectionHeader(
                    title = "Радио",
                    subtitle = "Прямой эфир 24/7",
                    actionText = "Все",
                    onActionClick = onOpenOnlineTab,
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(
                        items = radioStations.take(10),
                        key = { "hr_${it.id}" },
                        contentType = { "radio_tile" },
                    ) { station ->
                        val isActiveStation = currentTrack?.isLive == true && currentTrack.sourceTrackId == station.id
                        HomeRadioTile(
                            station = station,
                            isActive = isActiveStation,
                            onClick = { onPlayRadioStation(station) },
                        )
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }
        }

        if (!hasPermission) {
            item {
                PermissionCard(onRequestPermission = onRequestPermission)
            }
        } else if (allTracks.isEmpty() && !isScanning) {
            item {
                EmptyStatePanel(
                    title = "Локальные аудиофайлы не найдены",
                    subtitle = "Поместите MP3, FLAC, M4A, OGG или OPUS треки в память устройства или слушайте онлайн-каталог.",
                    icon = Icons.Rounded.FolderOpen,
                    actionLabel = "Сканировать снова",
                    onAction = onRescan,
                )
            }
        }

        // Продолжить прослушивание
        if (continueTrack != null) {
            item {
                ContinueListeningCard(
                    track = continueTrack,
                    isActiveTrack = continueTrack.id == currentTrackId,
                    isPlaying = isPlaying && continueTrack.id == currentTrackId,
                    onCardClick = {
                        if (continueTrack.id == currentTrackId) {
                            onContinueLast()
                        } else if (recentlyPlayed.isNotEmpty()) {
                            onPlayTracks(recentlyPlayed, 0, "Недавно прослушанное")
                        }
                    },
                    onPlayButtonClick = {
                        if (continueTrack.id == currentTrackId) {
                            onTogglePlayPause()
                        } else if (recentlyPlayed.isNotEmpty()) {
                            onPlayTracks(recentlyPlayed, 0, "Недавно прослушанное")
                        }
                    },
                )
                Spacer(modifier = Modifier.height(12.dp))
            }
        }

        // Недавно прослушанное (local + online)
        if (recentlyPlayed.isNotEmpty()) {
            item(key = "home_recent", contentType = "home_shelf") {
                SectionHeader(
                    title = "Недавно прослушанное",
                    subtitle = Formatters.trackCountLabel(recentlyPlayed.size),
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(
                        items = recentlyPlayed.take(14),
                        key = { idx, t -> "recent_${t.id}_$idx" },
                        contentType = { _, _ -> "track_tile" },
                    ) { index, track ->
                        HorizontalTrackTile(
                            track = track,
                            isCurrent = track.id == currentTrackId,
                            onClick = { onPlayTracks(recentlyPlayed, index, "Недавно прослушанное") },
                        )
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }
        }

        // Персональные рекомендации
        if (personalRecommendations.isNotEmpty()) {
            item(key = "home_recs", contentType = "home_shelf") {
                SectionHeader(
                    title = "Рекомендуем для вас",
                    subtitle = if (isOnlineAvailable) "На основе ваших вкусов" else "Подобрано из доступного офлайн",
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(
                        items = personalRecommendations.take(14),
                        key = { idx, t -> "rec_${t.id}_$idx" },
                        contentType = { _, _ -> "track_tile" },
                    ) { index, track ->
                        HorizontalTrackTile(
                            track = track,
                            isCurrent = track.id == currentTrackId,
                            onClick = { onPlayTracks(personalRecommendations, index, "Рекомендуем для вас") },
                        )
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }
        }

        // Популярные композиции
        if (trendingOnlineTracks.isNotEmpty()) {
            item(key = "home_trending", contentType = "home_shelf") {
                SectionHeader(
                    title = "Популярные композиции",
                    subtitle = "Чарт и новинки",
                    actionText = "Все",
                    onActionClick = onOpenOnlineTab,
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(
                        items = trendingOnlineTracks.take(14),
                        key = { idx, t -> "home_tr_${t.id}_$idx" },
                        contentType = { _, _ -> "track_tile" },
                    ) { index, track ->
                        HorizontalTrackTile(
                            track = track,
                            isCurrent = track.id == currentTrackId,
                            onClick = { onPlayTracks(trendingOnlineTracks, index, "Онлайн • Популярное") },
                        )
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }
        }

        // Новые альбомы (локальные + онлайн)
        if (collections.newAlbums.isNotEmpty() || newOnlineAlbums.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Новые альбомы",
                    subtitle = if (newOnlineAlbums.isNotEmpty() && collections.newAlbums.isNotEmpty()) {
                        "Библиотека и онлайн-релизы"
                    } else if (newOnlineAlbums.isNotEmpty()) {
                        "Из онлайн-каталогов"
                    } else {
                        "Из вашей библиотеки"
                    },
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(collections.newAlbums, key = { "home_alb_${it.id}_${it.title}" }) { album ->
                        AlbumHomeTile(
                            album = album,
                            onClick = { onOpenAlbum(album) },
                        )
                    }
                    items(newOnlineAlbums, key = { "home_onl_alb_${it.sourceType}_${it.id}" }) { album ->
                        OnlineAlbumTile(
                            album = album,
                            onClick = { onOpenOnlineAlbum(album) },
                        )
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }
        }

        // Любимые исполнители
        if (favoriteArtists.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Любимые исполнители",
                    subtitle = "Артисты по вашим лайкам и прослушиваниям",
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(favoriteArtists, key = { "home_fav_art_${it.artistKey}" }) { artist ->
                        FavoriteArtistHomeTile(
                            artist = artist,
                            onClick = { onOpenFavoriteArtist(artist) },
                        )
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }
        }

        // Подборки по настроению
        if (moodCollections.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Подборки по настроению",
                    subtitle = "Нажмите, чтобы запустить поток",
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(moodCollections, key = { it.id }) { collection ->
                        MoodCollectionTile(
                            collection = collection,
                            onClick = { onPlayMoodCollection(collection) },
                        )
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }
        }

        // Мои плейлисты
        item {
            SectionHeader(
                title = "Мои плейлисты",
                actionText = "Создать",
                onActionClick = onCreatePlaylistClick,
            )
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(playlists, key = { "pl_${it.id}" }) { playlist ->
                    PlaylistHomeTile(
                        playlist = playlist,
                        onClick = { onOpenPlaylist(playlist.id) },
                    )
                }
                item {
                    CreatePlaylistTile(onClick = onCreatePlaylistClick)
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
        }

        // Подборки из локальной музыки
        if (collections.localMixes.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Подборки по библиотеке",
                    subtitle = "Собраны из ваших файлов",
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(collections.localMixes, key = { it.id }) { mix ->
                        LocalMixTile(
                            mix = mix,
                            onClick = { onPlayTracks(mix.tracks, 0, mix.title) },
                        )
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }
        }

        // Часто прослушиваемое
        if (collections.mostPlayed.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Часто прослушиваемое",
                    subtitle = "Лидеры вашей медиатеки",
                )
            }
            itemsIndexed(
                items = collections.mostPlayed.take(5),
                key = { _, t -> "most_${t.id}" },
                contentType = { _, _ -> "track_row" },
            ) { index, track ->
                TrackListItem(
                    track = track,
                    isCurrentTrack = track.id == currentTrackId,
                    isPlaying = isPlaying,
                    onClick = { onPlayTracks(collections.mostPlayed, index, "Часто прослушиваемое") },
                    onToggleFavorite = { onToggleFavorite(track) },
                    onPlayNext = { onPlayNext(track) },
                    onAddToQueue = { onAddToQueue(track) },
                    onAddToPlaylist = { onAddToPlaylist(track) },
                    onShowDetails = { onShowDetails(track) },
                )
            }
            item { Spacer(modifier = Modifier.height(12.dp)) }
        }

        // Любимые треки (локальные + онлайн)
        if (combinedFavorites.isNotEmpty()) {
            item(key = "home_fav_header", contentType = "section_header") {
                SectionHeader(
                    title = "Любимые треки",
                    subtitle = Formatters.trackCountLabel(combinedFavorites.size),
                    actionText = "Открыть",
                    onActionClick = onOpenFavorites,
                )
            }
            itemsIndexed(
                items = combinedFavorites.take(6),
                key = { _, t -> "fav_${t.id}" },
                contentType = { _, _ -> "track_row" },
            ) { index, track ->
                TrackListItem(
                    track = track,
                    isCurrentTrack = track.id == currentTrackId,
                    isPlaying = isPlaying,
                    onClick = { onPlayTracks(combinedFavorites, index, "Любимые треки") },
                    onToggleFavorite = { onToggleFavorite(track) },
                    onPlayNext = { onPlayNext(track) },
                    onAddToQueue = { onAddToQueue(track) },
                    onAddToPlaylist = { onAddToPlaylist(track) },
                    onShowDetails = { onShowDetails(track) },
                )
            }
        }
    }
}

@Composable
private fun MyWaveHeroCard(
    waveState: WaveUiState,
    isWavePlaying: Boolean,
    currentTrack: Track?,
    onPlayPauseWave: () -> Unit,
    onOpenTune: () -> Unit,
    onWaveFeedback: (Track, WaveFeedbackType) -> Unit,
) {
    val animationsEnabled = LocalAnimationsEnabled.current
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val surfaceContainer = MaterialTheme.colorScheme.surfaceContainer

    val pulsePhaseState = if (animationsEnabled) {
        val transition = rememberInfiniteTransition(label = "vybe_wave_pulse")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = (2f * Math.PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(4200, easing = LinearEasing), RepeatMode.Restart),
            label = "wave_phase",
        )
    } else {
        null
    }

    val cardShape = remember { RoundedCornerShape(22.dp) }
    val ringOrigin = remember { TransformOrigin(0.5f, 0.45f) }
    val heroGradient = remember(surfaceContainer, primaryColor) {
        Brush.radialGradient(
            colors = listOf(
                primaryColor.copy(alpha = 0.28f),
                primaryColor.copy(alpha = 0.08f),
                Color.Transparent,
            ),
            radius = 520f,
        )
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag("home_my_wave_card"),
        shape = cardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.28f)),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Spacer(
                modifier = Modifier
                    .matchParentSize()
                    .clip(cardShape)
                    .graphicsLayer {
                        if (pulsePhaseState != null) {
                            val s = 1f + 0.045f * sin(pulsePhaseState.value)
                            scaleX = s
                            scaleY = s
                            transformOrigin = ringOrigin
                        }
                    }
                    .drawWithCache {
                        val center = Offset(size.width * 0.84f, size.height * 0.42f)
                        val maxR = size.maxDimension * 0.62f
                        val rings = (1..4).map { i ->
                            val color = (if (i % 2 == 0) secondaryColor else primaryColor).copy(
                                alpha = (0.19f - i * 0.03f).coerceAtLeast(0.04f),
                            )
                            Triple(
                                color,
                                maxR * (i * 0.23f),
                                Stroke(width = (2.2f + (4 - i) * 0.5f).dp.toPx()),
                            )
                        }
                        onDrawBehind {
                            rings.forEach { (color, radius, stroke) ->
                                drawCircle(
                                    color = color,
                                    radius = radius,
                                    center = center,
                                    style = stroke,
                                )
                            }
                        }
                    },
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(heroGradient)
                    .padding(18.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = primaryColor,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "VYBE ПОТОК",
                            style = MaterialTheme.typography.labelMedium,
                            color = primaryColor,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    FormatPill(text = waveState.selectedMood.label)
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Моя волна",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = waveState.statusNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                Spacer(modifier = Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = onPlayPauseWave,
                        enabled = !waveState.isLoading,
                        shape = RoundedCornerShape(24.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("home_wave_play_button"),
                    ) {
                        if (waveState.isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        } else {
                            Icon(
                                imageVector = if (isWavePlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isWavePlaying) "Пауза" else "Слушать волну",
                            maxLines = 1,
                            softWrap = false,
                        )
                    }

                    OutlinedButton(
                        onClick = onOpenTune,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("home_wave_tune_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Настроить", maxLines = 1, softWrap = false)
                    }
                }

                if (waveState.isWaveActive && currentTrack != null) {
                    Spacer(modifier = Modifier.height(12.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            FilterChip(
                                selected = currentTrack.isFavorite,
                                onClick = { onWaveFeedback(currentTrack, WaveFeedbackType.LIKED) },
                                leadingIcon = {
                                    Icon(Icons.Rounded.Favorite, contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                                label = { Text("Нравится") },
                                modifier = Modifier.testTag("wave_feedback_like"),
                            )
                        }
                        item {
                            FilterChip(
                                selected = false,
                                onClick = { onWaveFeedback(currentTrack, WaveFeedbackType.MORE_LIKE_THIS) },
                                leadingIcon = {
                                    Icon(Icons.Rounded.ThumbUp, contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                                label = { Text("Больше такого") },
                                modifier = Modifier.testTag("wave_feedback_more"),
                            )
                        }
                        item {
                            FilterChip(
                                selected = false,
                                onClick = { onWaveFeedback(currentTrack, WaveFeedbackType.DISLIKED) },
                                leadingIcon = {
                                    Icon(Icons.Rounded.ThumbDown, contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                                label = { Text("Пропустить") },
                                modifier = Modifier.testTag("wave_feedback_dislike"),
                            )
                        }
                        item {
                            FilterChip(
                                selected = false,
                                onClick = { onWaveFeedback(currentTrack, WaveFeedbackType.BLOCKED_ARTIST) },
                                leadingIcon = {
                                    Icon(Icons.Rounded.VisibilityOff, contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                                label = { Text("Скрыть артиста") },
                                modifier = Modifier.testTag("wave_feedback_block"),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ContinueListeningCard(
    track: Track,
    isActiveTrack: Boolean,
    isPlaying: Boolean,
    onCardClick: () -> Unit,
    onPlayButtonClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onCardClick)
            .testTag("home_continue_card"),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            0.75.dp,
            MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TrackArtwork(
                trackUri = track.contentUri,
                albumArtUri = track.albumArtUri,
                trackId = track.id,
                customArtPath = track.customArtPath,
                filePath = track.filePath,
                onlineArtUrl = track.onlineArtUrl,
                title = track.title,
                artist = track.artist,
                contentDescription = track.title,
                modifier = Modifier.size(56.dp),
                cornerRadius = 10.dp,
                targetSizePx = 144,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isActiveTrack) "ПРОДОЛЖИТЬ ПРОСЛУШИВАНИЕ" else "ПОСЛЕДНИЙ ТРЕК",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${track.artist} • ${track.album}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Surface(
                onClick = onPlayButtonClick,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("home_continue_play_button"),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "Пауза" else "Продолжить",
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionCard(onRequestPermission: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            0.75.dp,
            MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(
                text = "Доступ к локальной музыке",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "VYBE воспроизводит аудиофайлы напрямую с устройства. Разрешение необходимо для чтения библиотеки, тегов и встроенных обложек.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = onRequestPermission,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("grant_audio_permission_button"),
            ) {
                Text("Разрешить доступ к музыке")
            }
        }
    }
}

@Composable
private fun HorizontalTrackTile(
    track: Track,
    isCurrent: Boolean,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(136.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(2.dp),
    ) {
        Box {
            TrackArtwork(
                trackUri = track.contentUri,
                albumArtUri = track.albumArtUri,
                trackId = track.id,
                customArtPath = track.customArtPath,
                filePath = track.filePath,
                onlineArtUrl = track.onlineArtUrl,
                title = track.title,
                artist = track.artist,
                contentDescription = track.title,
                modifier = Modifier.size(132.dp),
                cornerRadius = 12.dp,
                targetSizePx = 240,
            )
            FormatPill(
                text = when {
                    track.isLive -> "ЭФИР"
                    else -> track.format.ifBlank { "MP3" }
                },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp),
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = track.title,
            style = MaterialTheme.typography.titleSmall,
            color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = track.artist,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun HomeRadioTile(
    station: RadioStation,
    isActive: Boolean,
    onClick: () -> Unit,
) {
    val accent = station.accentColor
    val bgBrush = remember(accent, isActive) {
        Brush.linearGradient(
            colors = listOf(
                accent.copy(alpha = if (isActive) 0.42f else 0.24f),
                Color.Black.copy(alpha = 0.9f),
            ),
        )
    }
    Surface(
        modifier = Modifier
            .width(142.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("home_radio_${station.id}"),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            if (isActive) 1.5.dp else 0.75.dp,
            if (isActive) MaterialTheme.colorScheme.primary else accent.copy(alpha = 0.35f),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(bgBrush)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.22f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Radio,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(18.dp),
                    )
                }
                FormatPill(text = "ЭФИР")
            }
            Column {
                Text(
                    text = station.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = station.subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun AlbumHomeTile(
    album: AlbumGroup,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(142.dp)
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
            title = album.sampleTrack.title,
            artist = album.sampleTrack.artist,
            contentDescription = album.title,
            modifier = Modifier.size(138.dp),
            cornerRadius = 12.dp,
            targetSizePx = 240,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = album.title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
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

@Composable
private fun FavoriteArtistHomeTile(
    artist: FavoriteArtistItem,
    onClick: () -> Unit,
) {
    val sample = artist.sampleTrack
    Column(
        modifier = Modifier
            .width(106.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            TrackArtwork(
                trackUri = sample?.contentUri,
                albumArtUri = sample?.albumArtUri,
                trackId = sample?.id ?: artist.artistKey.hashCode().toLong(),
                customArtPath = sample?.customArtPath,
                filePath = sample?.filePath.orEmpty(),
                onlineArtUrl = artist.artworkUrl ?: sample?.onlineArtUrl,
                title = artist.name,
                artist = artist.name,
                contentDescription = artist.name,
                modifier = Modifier.size(92.dp),
                cornerRadius = 46.dp,
                targetSizePx = 200,
            )
            if (artist.isFavorite) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(24.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Favorite,
                            contentDescription = "В избранном",
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = artist.name,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        val subLabel = when {
            artist.playCount > 0 -> "Прослушано: ${artist.playCount}"
            artist.trackCount > 0 -> Formatters.trackCountLabel(artist.trackCount)
            else -> "Исполнитель"
        }
        Text(
            text = subLabel,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun MoodCollectionTile(
    collection: MoodCollection,
    onClick: () -> Unit,
) {
    val sample = collection.tracks.firstOrNull()
    Surface(
        modifier = Modifier
            .width(168.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("home_mood_${collection.mood.key}"),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Box {
                TrackArtwork(
                    trackUri = sample?.contentUri,
                    albumArtUri = sample?.albumArtUri,
                    trackId = sample?.id ?: collection.id.hashCode().toLong(),
                    customArtPath = sample?.customArtPath,
                    filePath = sample?.filePath.orEmpty(),
                    onlineArtUrl = sample?.onlineArtUrl,
                    title = collection.title,
                    artist = sample?.artist ?: "VYBE",
                    contentDescription = collection.title,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(104.dp),
                    cornerRadius = 10.dp,
                    targetSizePx = 240,
                )
                FormatPill(
                    text = collection.badge,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp),
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = collection.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = collection.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun LocalMixTile(
    mix: LocalMix,
    onClick: () -> Unit,
) {
    val sample = mix.tracks.firstOrNull()
    Surface(
        modifier = Modifier
            .width(164.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            0.75.dp,
            MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Box {
                TrackArtwork(
                    trackUri = sample?.contentUri,
                    albumArtUri = sample?.albumArtUri,
                    trackId = sample?.id ?: -1L,
                    customArtPath = sample?.customArtPath,
                    filePath = sample?.filePath,
                    onlineArtUrl = sample?.onlineArtUrl,
                    title = sample?.title.orEmpty(),
                    artist = sample?.artist.orEmpty(),
                    contentDescription = mix.title,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(108.dp),
                    cornerRadius = 10.dp,
                    targetSizePx = 240,
                )
                FormatPill(
                    text = mix.badge,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp),
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = mix.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${mix.subtitle} • ${mix.tracks.size}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PlaylistHomeTile(
    playlist: PlaylistWithTracks,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(136.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(2.dp),
    ) {
        PlaylistCoverArtwork(
            tracks = playlist.tracks,
            isSystemFavorites = playlist.isSystemFavorites,
            customArtPath = playlist.customArtPath,
            contentDescription = playlist.name,
            modifier = Modifier.size(132.dp),
            cornerRadius = 12.dp,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = playlist.name,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = Formatters.trackCountLabel(playlist.tracks.size),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun CreatePlaylistTile(onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .width(132.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(2.dp),
    ) {
        Box(
            modifier = Modifier
                .size(132.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                    shape = RoundedCornerShape(12.dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = "Создать плейлист",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp),
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Новый плейлист",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
        )
        Text(
            text = "Своя подборка",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
