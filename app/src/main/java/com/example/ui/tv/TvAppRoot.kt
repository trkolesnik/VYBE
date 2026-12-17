package com.example.ui.tv

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.repository.CustomArtworkManager
import com.example.data.repository.TrackPersistenceMapper
import com.example.domain.model.AlbumGroup
import com.example.domain.model.ArtistGroup
import com.example.domain.model.MoodCollection
import com.example.domain.model.OnlineAlbumItem
import com.example.domain.model.OnlineCatalogFilter
import com.example.domain.model.PlaylistWithTracks
import com.example.domain.model.SearchScope
import com.example.domain.model.Track
import com.example.domain.model.WaveMood
import com.example.ui.VybeViewModel
import com.example.ui.artist.ArtistProfileScreen
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.FormatPill
import com.example.ui.components.PlaylistCoverArtwork
import com.example.ui.components.SectionHeader
import com.example.ui.components.SleepTimerDialog
import com.example.ui.components.TrackArtwork
import com.example.ui.details.AlbumDetailScreen
import com.example.ui.equalizer.EqualizerScreen
import com.example.ui.library.LibraryCategory
import com.example.ui.online.OnlineDiagnosticsSheet
import com.example.ui.playlist.PlaylistDetailScreen
import com.example.ui.settings.SettingsScreen
import com.example.util.Formatters

private sealed interface TvDetailOverlay {
    data class Album(val album: AlbumGroup) : TvDetailOverlay
    data class Playlist(val playlistId: Long) : TvDetailOverlay
    data object ArtistProfile : TvDetailOverlay
    data object Equalizer : TvDetailOverlay
}

@Composable
fun TvAppRoot(
    viewModel: VybeViewModel,
    openPlayerInitially: Boolean,
    onConsumeOpenPlayerSignal: () -> Unit,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val hasPermission by viewModel.hasAudioPermission.collectAsStateWithLifecycle()
    val isScanning by viewModel.isScanning.collectAsStateWithLifecycle()
    val isOnlineAvailable by viewModel.isOnlineAvailable.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val allTracks by viewModel.allTracks.collectAsStateWithLifecycle()
    val recentlyPlayed by viewModel.recentlyPlayed.collectAsStateWithLifecycle()
    val personalRecommendations by viewModel.personalRecommendations.collectAsStateWithLifecycle()
    val moodCollections by viewModel.moodCollections.collectAsStateWithLifecycle()
    val waveState by viewModel.waveState.collectAsStateWithLifecycle()
    val favoriteArtists by viewModel.favoriteArtists.collectAsStateWithLifecycle()
    val newOnlineAlbums by viewModel.newOnlineAlbums.collectAsStateWithLifecycle()
    val artistProfileState by viewModel.artistProfileState.collectAsStateWithLifecycle()
    val collections by viewModel.libraryCollections.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val activeLyrics by viewModel.activeLyrics.collectAsStateWithLifecycle()
    val isLyricsSearching by viewModel.isLyricsSearching.collectAsStateWithLifecycle()
    val audioEffectsState by viewModel.audioEffectsState.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val searchScope by viewModel.searchScope.collectAsStateWithLifecycle()
    val searchResults by viewModel.searchResults.collectAsStateWithLifecycle()
    val searchOnlineResults by viewModel.searchOnlineResults.collectAsStateWithLifecycle()
    val isSearchOnlineLoading by viewModel.isSearchOnlineLoading.collectAsStateWithLifecycle()
    val trendingOnlineTracks by viewModel.trendingOnlineTracks.collectAsStateWithLifecycle()
    val isTrendingLoading by viewModel.isTrendingLoading.collectAsStateWithLifecycle()
    val onlineCatalogQuery by viewModel.onlineCatalogQuery.collectAsStateWithLifecycle()
    val onlineCatalogResults by viewModel.onlineCatalogResults.collectAsStateWithLifecycle()
    val isOnlineCatalogSearching by viewModel.isOnlineCatalogSearching.collectAsStateWithLifecycle()
    val onlineDrillTitle by viewModel.onlineDrillTitle.collectAsStateWithLifecycle()
    val onlineDrillTracks by viewModel.onlineDrillTracks.collectAsStateWithLifecycle()
    val isOnlineDrillLoading by viewModel.isOnlineDrillLoading.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val cacheSizeBytes by viewModel.artworkCacheSizeBytes.collectAsStateWithLifecycle()
    val diagnosticLogs by viewModel.diagnosticLogs.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()

    var currentDest by rememberSaveable { mutableStateOf(TvDestination.HOME) }
    var detailOverlay by remember { mutableStateOf<TvDetailOverlay?>(null) }
    var showSleepTimerDialog by remember { mutableStateOf(false) }
    var showDiagnosticsSheet by remember { mutableStateOf(false) }

    val permissionsToRequest = remember {
        buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.READ_MEDIA_AUDIO)
                add(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                add(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
        }.toTypedArray()
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        viewModel.onPermissionUpdated()
    }

    LaunchedEffect(openPlayerInitially) {
        if (openPlayerInitially && playbackState.currentTrack != null) {
            currentDest = TvDestination.PLAYER
            detailOverlay = null
            onConsumeOpenPlayerSignal()
        }
    }

    LaunchedEffect(playbackState.errorMessage) {
        val msg = playbackState.errorMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.playback.clearError()
        }
    }

    LaunchedEffect(statusMessage) {
        val msg = statusMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    if (detailOverlay != null) {
        BackHandler { detailOverlay = null }
    } else if (currentDest != TvDestination.HOME) {
        BackHandler { currentDest = TvDestination.HOME }
    }

    if (showSleepTimerDialog) {
        val progress by viewModel.progressState.collectAsStateWithLifecycle()
        SleepTimerDialog(
            remainingMs = progress.sleepTimerRemainingMs,
            onSelectMinutes = { viewModel.playback.startSleepTimer(it) },
            onCancelTimer = { viewModel.playback.cancelSleepTimer() },
            onDismiss = { showSleepTimerDialog = false },
        )
    }

    if (showDiagnosticsSheet) {
        OnlineDiagnosticsSheet(
            entries = diagnosticLogs,
            reportText = viewModel.formatDiagnosticsReport(),
            onCopyReport = { viewModel.notifyDiagnosticsCopied() },
            onClear = { viewModel.clearDiagnostics() },
            onDismiss = { showDiagnosticsSheet = false },
        )
    }

    val navItems = remember {
        listOf(
            TvNavItem(TvDestination.HOME, "Главная", Icons.Rounded.Home),
            TvNavItem(TvDestination.LIBRARY, "Библиотека", Icons.Rounded.LibraryMusic),
            TvNavItem(TvDestination.ONLINE, "Онлайн", Icons.Rounded.Explore),
            TvNavItem(TvDestination.SEARCH, "Поиск", Icons.Rounded.Search),
            TvNavItem(TvDestination.PLAYER, "Плеер", Icons.Rounded.GraphicEq),
            TvNavItem(TvDestination.SETTINGS, "Настройки", Icons.Rounded.Settings),
        )
    }

    fun openArtistUnified(name: String, sourceId: String, sourceArtistId: String = "", art: String? = null) {
        viewModel.openArtistProfile(name, sourceId, sourceArtistId, art)
        detailOverlay = TvDetailOverlay.ArtistProfile
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        modifier = Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) {
                    when (event.key) {
                        Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause -> {
                            viewModel.playback.togglePlayPause()
                            true
                        }
                        Key.MediaNext -> {
                            viewModel.playback.skipToNext()
                            true
                        }
                        Key.MediaPrevious -> {
                            viewModel.playback.skipToPrevious()
                            true
                        }
                        else -> false
                    }
                } else {
                    false
                }
            },
    ) { padding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            TvNavigationSidebar(
                items = navItems,
                selectedDestination = currentDest,
                currentTrack = playbackState.currentTrack,
                isPlaying = playbackState.isPlaying,
                progressFlow = viewModel.progressState,
                onSelectDestination = { dest ->
                    detailOverlay = null
                    currentDest = dest
                },
                onTogglePlayPause = { viewModel.playback.togglePlayPause() },
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.background),
            ) {
                when (val overlay = detailOverlay) {
                    is TvDetailOverlay.Album -> {
                        AlbumDetailScreen(
                            album = overlay.album,
                            currentTrackId = playbackState.currentTrack?.id,
                            isPlaying = playbackState.isPlaying,
                            onBack = { detailOverlay = null },
                            onOpenArtist = { artistName ->
                                openArtistUnified(artistName, "local")
                            },
                            onPlayTracks = { list, idx, shuf, ctx ->
                                viewModel.playTracks(list, idx, shuf, ctx)
                            },
                            onChangeAlbumCover = { id, uri -> viewModel.setCustomAlbumCover(id, uri) },
                            onResetAlbumCover = { id -> viewModel.removeCustomCover(CustomArtworkManager.TYPE_ALBUM, id) },
                            onToggleFavorite = { viewModel.toggleFavorite(it) },
                            onPlayNext = { viewModel.playback.playNextInQueue(it) },
                            onAddToQueue = { viewModel.playback.addToQueue(it) },
                            onAddToPlaylist = {},
                            onShowDetails = {},
                        )
                    }

                    is TvDetailOverlay.Playlist -> {
                        val pl = playlists.firstOrNull { it.id == overlay.playlistId }
                        if (pl != null) {
                            PlaylistDetailScreen(
                                playlist = pl,
                                allTracks = allTracks,
                                currentTrackId = playbackState.currentTrack?.id,
                                isPlaying = playbackState.isPlaying,
                                onBack = { detailOverlay = null },
                                onPlayAll = { shuf ->
                                    if (pl.tracks.isNotEmpty()) {
                                        val start = if (shuf) pl.tracks.indices.random() else 0
                                        viewModel.playTracks(pl.tracks, start, shuf, "Плейлист • ${pl.name}")
                                    }
                                },
                                onPlayTrackAt = { idx ->
                                    viewModel.playTracks(pl.tracks, idx, false, "Плейлист • ${pl.name}")
                                },
                                onRenamePlaylist = { viewModel.renamePlaylist(pl.id, it) },
                                onDeletePlaylist = {
                                    viewModel.deletePlaylist(pl.id)
                                    detailOverlay = null
                                },
                                onChangePlaylistCover = { viewModel.setCustomPlaylistCover(pl.id, it) },
                                onResetPlaylistCover = { viewModel.removeCustomCover(CustomArtworkManager.TYPE_PLAYLIST, pl.id) },
                                onAddTrackToPlaylist = { viewModel.addTrackToPlaylist(pl.id, it) },
                                onRemoveTrackFromPlaylist = { viewModel.removeTrackFromPlaylist(pl.id, it) },
                                onMoveTrack = { from, to -> viewModel.moveTrackInPlaylist(pl.id, from, to) },
                                onToggleFavorite = { viewModel.toggleFavorite(it) },
                                onPlayNext = { viewModel.playback.playNextInQueue(it) },
                                onAddToQueue = { viewModel.playback.addToQueue(it) },
                                onAddToOtherPlaylist = {},
                                onShowDetails = {},
                            )
                        }
                    }

                    TvDetailOverlay.ArtistProfile -> {
                        ArtistProfileScreen(
                            state = artistProfileState,
                            downloads = downloads,
                            currentTrackId = playbackState.currentTrack?.id,
                            isPlaying = playbackState.isPlaying,
                            onBack = { detailOverlay = null },
                            onRetry = { viewModel.retryArtistProfile() },
                            onToggleFollow = { viewModel.toggleFollowArtist(it) },
                            onPlayTracks = { list, idx, shuf, ctx -> viewModel.playTracks(list, idx, shuf, ctx) },
                            onOpenLocalAlbum = { detailOverlay = TvDetailOverlay.Album(it) },
                            onOpenOnlineAlbum = { alb ->
                                viewModel.openOnlineAlbum(alb)
                                detailOverlay = null
                                currentDest = TvDestination.ONLINE
                            },
                            onOpenOnlineArtist = { art ->
                                openArtistUnified(art.name, art.sourceType.key, art.id, art.artworkUrl)
                            },
                            onOpenLocalArtist = { art ->
                                openArtistUnified(art.name, "local", art = art.sampleTrack.customArtPath ?: art.sampleTrack.albumArtUri)
                            },
                            onToggleFavorite = { viewModel.toggleFavorite(it) },
                            onPlayNext = { viewModel.playback.playNextInQueue(it) },
                            onAddToQueue = { viewModel.playback.addToQueue(it) },
                            onAddToPlaylist = {},
                            onShowDetails = {},
                            onDownloadTrack = { viewModel.downloadTrack(it) },
                        )
                    }

                    TvDetailOverlay.Equalizer -> {
                        EqualizerScreen(
                            state = audioEffectsState,
                            hasActiveTrack = playbackState.currentTrack != null,
                            onBack = { detailOverlay = null },
                            onToggleEnabled = { viewModel.setEqEnabled(it) },
                            onSelectPreset = { viewModel.applyEqPreset(it) },
                            onBandLevelChange = { i, lvl -> viewModel.setEqBandLevel(i, lvl) },
                            onBassBoostChange = { viewModel.setBassBoost(it) },
                            onVirtualizerChange = { viewModel.setVirtualizer(it) },
                        )
                    }

                    null -> {
                        when (currentDest) {
                            TvDestination.HOME -> TvHomeContent(
                                hasPermission = hasPermission,
                                isScanning = isScanning,
                                isOnlineAvailable = isOnlineAvailable,
                                allTracks = allTracks,
                                recentlyPlayed = recentlyPlayed,
                                personalRecommendations = personalRecommendations,
                                trendingOnlineTracks = trendingOnlineTracks,
                                moodCollections = moodCollections,
                                newOnlineAlbums = newOnlineAlbums,
                                playlists = playlists,
                                waveMood = waveState.selectedMood,
                                waveNote = waveState.statusNote,
                                isWaveLoading = waveState.isLoading,
                                isWavePlaying = waveState.isWaveActive && playbackState.isPlaying,
                                currentTrackId = playbackState.currentTrack?.id,
                                onRequestPermission = { permissionLauncher.launch(permissionsToRequest) },
                                onShuffleAll = { viewModel.shuffleAllLibrary() },
                                onRescan = { viewModel.refreshLibrary() },
                                onPlayWave = { viewModel.startMyWave(null) },
                                onSelectWaveMood = { viewModel.selectWaveMood(it) },
                                onPlayTracks = { list, idx, ctx ->
                                    viewModel.playTracks(list, idx, false, ctx)
                                },
                                onPlayMoodCollection = { col ->
                                    if (col.tracks.isNotEmpty()) {
                                        viewModel.playTracks(col.tracks, 0, false, "Подборка • ${col.title}")
                                    } else {
                                        viewModel.startMyWave(col.mood)
                                    }
                                },
                                onOpenOnlineAlbum = { alb ->
                                    viewModel.openOnlineAlbum(alb)
                                    currentDest = TvDestination.ONLINE
                                },
                                onOpenPlaylist = { id -> detailOverlay = TvDetailOverlay.Playlist(id) },
                            )

                            TvDestination.LIBRARY -> TvLibraryContent(
                                hasPermission = hasPermission,
                                allTracks = allTracks,
                                albums = collections.albums,
                                artists = collections.artists,
                                favorites = collections.favorites,
                                playlists = playlists,
                                currentTrackId = playbackState.currentTrack?.id,
                                isPlaying = playbackState.isPlaying,
                                onRequestPermission = { permissionLauncher.launch(permissionsToRequest) },
                                onPlayTracks = { list, idx, shuf ->
                                    viewModel.playTracks(list, idx, shuf, "Библиотека")
                                },
                                onToggleFavorite = { viewModel.toggleFavorite(it) },
                                onOpenAlbum = { detailOverlay = TvDetailOverlay.Album(it) },
                                onOpenArtist = { art ->
                                    openArtistUnified(art.name, "local", art = art.sampleTrack.customArtPath ?: art.sampleTrack.albumArtUri)
                                },
                                onOpenPlaylist = { id -> detailOverlay = TvDetailOverlay.Playlist(id) },
                            )

                            TvDestination.ONLINE -> TvOnlineContent(
                                query = onlineCatalogQuery,
                                trendingTracks = trendingOnlineTracks,
                                isTrendingLoading = isTrendingLoading,
                                searchResults = onlineCatalogResults,
                                isSearching = isOnlineCatalogSearching,
                                drillTitle = onlineDrillTitle,
                                drillTracks = onlineDrillTracks,
                                isDrillLoading = isOnlineDrillLoading,
                                currentTrackId = playbackState.currentTrack?.id,
                                isPlaying = playbackState.isPlaying,
                                onQueryChange = { viewModel.updateOnlineCatalogQuery(it) },
                                onRefresh = { viewModel.refreshOnlineTrending() },
                                onCloseDrill = { viewModel.closeOnlineDrillDown() },
                                onPlayTracks = { list, idx, ctx -> viewModel.playTracks(list, idx, false, ctx) },
                                onToggleFavorite = { viewModel.toggleFavorite(it) },
                                onOpenArtist = { art ->
                                    openArtistUnified(art.name, art.sourceType.key, art.id, art.artworkUrl)
                                },
                                onOpenAlbum = { viewModel.openOnlineAlbum(it) },
                            )

                            TvDestination.SEARCH -> TvSearchContent(
                                query = searchQuery,
                                localTracks = searchResults.tracks,
                                onlineTracks = searchOnlineResults.tracks,
                                isOnlineSearching = isSearchOnlineLoading,
                                currentTrackId = playbackState.currentTrack?.id,
                                isPlaying = playbackState.isPlaying,
                                onQueryChange = {
                                    viewModel.updateSearchQuery(it)
                                    viewModel.setSearchScope(SearchScope.ALL)
                                },
                                onCommitQuery = { viewModel.commitSearchQuery(it) },
                                onPlayTracks = { list, idx, ctx -> viewModel.playTracks(list, idx, false, ctx) },
                                onToggleFavorite = { viewModel.toggleFavorite(it) },
                            )

                            TvDestination.PLAYER -> TvPlayerScreen(
                                playbackState = playbackState,
                                progressFlow = viewModel.progressState,
                                activeLyrics = activeLyrics,
                                isLyricsSearching = isLyricsSearching,
                                onTogglePlayPause = { viewModel.playback.togglePlayPause() },
                                onSkipPrevious = { viewModel.playback.skipToPrevious() },
                                onSkipNext = { viewModel.playback.skipToNext() },
                                onSeekTo = { viewModel.playback.seekTo(it) },
                                onToggleShuffle = { viewModel.playback.toggleShuffle() },
                                onCycleRepeat = { viewModel.playback.cycleRepeatMode() },
                                onToggleFavorite = { viewModel.toggleFavorite(it) },
                                onOpenArtist = { trk ->
                                    val src = if (trk.isOnline) trk.sourceId.ifBlank { "hitmos" } else "local"
                                    val primaryArtist = TrackPersistenceMapper.primaryArtistName(trk.artist)
                                    openArtistUnified(primaryArtist, src, art = trk.onlineArtUrl ?: trk.albumArtUri)
                                },
                                onOpenEqualizer = { detailOverlay = TvDetailOverlay.Equalizer },
                                onOpenSleepTimer = { showSleepTimerDialog = true },
                                onPlaybackSpeedChange = { viewModel.setPlaybackSpeed(it) },
                                onSearchOnlineLyrics = { viewModel.searchLyricsOnlineNow(it) },
                                onSaveLyrics = { t, r, o, s -> viewModel.saveLyrics(t, r, o, s) },
                                onUpdateLyricsOffset = { t, l, o -> viewModel.updateLyricsOffset(t, l, o) },
                                onImportLyricsFile = { t, u, cb -> viewModel.importLyricsFromUri(t, u, cb) },
                                onDeleteLyrics = { viewModel.deleteLyrics(it) },
                                onJumpToQueueIndex = { viewModel.playback.jumpToQueueIndex(it) },
                            )

                            TvDestination.SETTINGS -> SettingsScreen(
                                settings = settings,
                                folders = collections.folders,
                                sleepTimerRemainingMs = playbackState.sleepTimerRemainingMs,
                                artworkCacheSizeBytes = cacheSizeBytes,
                                onSetThemeMode = { viewModel.setThemeMode(it) },
                                onSetAccentPreset = { viewModel.setAccentPreset(it) },
                                onSetAnimationsEnabled = { viewModel.setAnimationsEnabled(it) },
                                onSetEndOfQueueAction = { viewModel.setEndOfQueueAction(it) },
                                onSetShuffleDefault = { viewModel.setDefaultShuffle(it) },
                                onSetRepeatMode = { viewModel.setDefaultRepeatMode(it) },
                                onSetAutoPlayNext = { viewModel.setAutoPlayNext(it) },
                                onSetAutoSearchLyrics = { viewModel.setAutoSearchLyrics(it) },
                                onOpenEqualizer = { detailOverlay = TvDetailOverlay.Equalizer },
                                onSetHideShortTracks = { viewModel.setHideShortTracks(it) },
                                onSetMinDurationSec = { viewModel.setMinDurationSec(it) },
                                onExcludeFolder = { viewModel.excludeFolder(it) },
                                onRemoveExcludedFolder = { viewModel.removeExcludedFolder(it) },
                                onAddSafFolder = { viewModel.addSafFolder(it) },
                                onRemoveSafFolder = { viewModel.removeSafFolder(it) },
                                onRescanLibrary = { viewModel.refreshLibrary() },
                                onOpenSleepTimer = { showSleepTimerDialog = true },
                                onClearArtworkCache = { viewModel.clearArtworkCache() },
                                onClearPlaybackHistory = { viewModel.clearPlaybackHistory() },
                                diagnosticEntryCount = diagnosticLogs.size,
                                onOpenDiagnostics = { showDiagnosticsSheet = true },
                                onSetPlaybackSpeed = { viewModel.setPlaybackSpeed(it) },
                                onSetPreservePitch = { viewModel.setPreservePitch(it) },
                                progressFlow = viewModel.progressState,
                                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvHomeContent(
    hasPermission: Boolean,
    isScanning: Boolean,
    isOnlineAvailable: Boolean,
    allTracks: List<Track>,
    recentlyPlayed: List<Track>,
    personalRecommendations: List<Track>,
    trendingOnlineTracks: List<Track>,
    moodCollections: List<MoodCollection>,
    newOnlineAlbums: List<OnlineAlbumItem>,
    playlists: List<PlaylistWithTracks>,
    waveMood: WaveMood,
    waveNote: String,
    isWaveLoading: Boolean,
    isWavePlaying: Boolean,
    currentTrackId: Long?,
    onRequestPermission: () -> Unit,
    onShuffleAll: () -> Unit,
    onRescan: () -> Unit,
    onPlayWave: () -> Unit,
    onSelectWaveMood: (WaveMood) -> Unit,
    onPlayTracks: (List<Track>, Int, String) -> Unit,
    onPlayMoodCollection: (MoodCollection) -> Unit,
    onOpenOnlineAlbum: (OnlineAlbumItem) -> Unit,
    onOpenPlaylist: (Long) -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 28.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        // Hero Banner: Моя волна + Quick Actions
        item(key = "tv_hero") {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, primary.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    primary.copy(alpha = 0.22f),
                                    MaterialTheme.colorScheme.surfaceContainer,
                                ),
                            ),
                        )
                        .padding(22.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "VYBE ПОТОК • ${waveMood.label}",
                            style = MaterialTheme.typography.labelLarge,
                            color = primary,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Моя волна",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = if (isOnlineAvailable) waveNote else "$waveNote • Офлайн",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            TvFocusablePill(
                                label = if (isWaveLoading) "Загрузка..." else if (isWavePlaying) "Пауза" else "Слушать волну",
                                selected = true,
                                icon = if (isWavePlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                onClick = onPlayWave,
                            )
                            if (hasPermission && allTracks.isNotEmpty()) {
                                TvFocusablePill(
                                    label = "Перемешать (${allTracks.size})",
                                    selected = false,
                                    icon = Icons.Rounded.Shuffle,
                                    onClick = onShuffleAll,
                                )
                            } else if (!hasPermission) {
                                TvFocusablePill(
                                    label = "Доступ к музыке",
                                    selected = false,
                                    icon = Icons.Rounded.LibraryMusic,
                                    onClick = onRequestPermission,
                                )
                            }
                            TvFocusablePill(
                                label = if (isScanning) "Сканирование..." else "Обновить",
                                selected = false,
                                icon = Icons.Rounded.Refresh,
                                onClick = onRescan,
                            )
                        }
                    }
                }
            }
        }

        // Quick Mood selector row
        item(key = "tv_mood_chips") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(WaveMood.entries, key = { it.key }) { mood ->
                    TvFocusablePill(
                        label = mood.label,
                        selected = mood == waveMood,
                        onClick = { onSelectWaveMood(mood) },
                    )
                }
            }
        }

        if (recentlyPlayed.isNotEmpty()) {
            item(key = "tv_recent") {
                TvTrackShelf(
                    title = "Недавно прослушанное",
                    tracks = recentlyPlayed.take(12),
                    currentTrackId = currentTrackId,
                    onPlayAt = { idx -> onPlayTracks(recentlyPlayed, idx, "Недавно прослушанное") },
                )
            }
        }

        if (personalRecommendations.isNotEmpty()) {
            item(key = "tv_recs") {
                TvTrackShelf(
                    title = "Рекомендуем для вас",
                    tracks = personalRecommendations.take(12),
                    currentTrackId = currentTrackId,
                    onPlayAt = { idx -> onPlayTracks(personalRecommendations, idx, "Рекомендуем для вас") },
                )
            }
        }

        if (trendingOnlineTracks.isNotEmpty()) {
            item(key = "tv_trending") {
                TvTrackShelf(
                    title = "Популярное онлайн",
                    tracks = trendingOnlineTracks.take(12),
                    currentTrackId = currentTrackId,
                    onPlayAt = { idx -> onPlayTracks(trendingOnlineTracks, idx, "Онлайн • Популярное") },
                )
            }
        }

        if (moodCollections.isNotEmpty()) {
            item(key = "tv_moods") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = "Подборки по настроению")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(moodCollections, key = { it.id }) { col ->
                            val sample = col.tracks.firstOrNull()
                            TvFocusableCard(
                                onClick = { onPlayMoodCollection(col) },
                                modifier = Modifier.width(184.dp),
                            ) {
                                Box(modifier = Modifier.padding(10.dp)) {
                                    Column {
                                        TrackArtwork(
                                            trackUri = sample?.contentUri,
                                            albumArtUri = sample?.albumArtUri,
                                            trackId = sample?.id ?: col.id.hashCode().toLong(),
                                            customArtPath = sample?.customArtPath,
                                            filePath = sample?.filePath.orEmpty(),
                                            onlineArtUrl = sample?.onlineArtUrl,
                                            title = col.title,
                                            artist = sample?.artist ?: "VYBE",
                                            contentDescription = col.title,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(112.dp),
                                            cornerRadius = 10.dp,
                                            targetSizePx = 220,
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(col.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(col.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (newOnlineAlbums.isNotEmpty()) {
            item(key = "tv_new_albums") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = "Новые альбомы")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(newOnlineAlbums, key = { "${it.sourceType}_${it.id}" }) { alb ->
                            TvFocusableCard(
                                onClick = { onOpenOnlineAlbum(alb) },
                                modifier = Modifier.width(164.dp),
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    TrackArtwork(
                                        trackUri = null,
                                        albumArtUri = alb.artworkUrl,
                                        trackId = -alb.id.hashCode().toLong(),
                                        onlineArtUrl = alb.artworkUrl,
                                        title = alb.title,
                                        artist = alb.artist,
                                        contentDescription = alb.title,
                                        modifier = Modifier.size(144.dp),
                                        cornerRadius = 10.dp,
                                        targetSizePx = 220,
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(alb.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(alb.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }

        if (playlists.isNotEmpty()) {
            item(key = "tv_playlists") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = "Мои плейлисты")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(playlists, key = { "tv_pl_${it.id}" }) { pl ->
                            TvFocusableCard(
                                onClick = { onOpenPlaylist(pl.id) },
                                modifier = Modifier.width(160.dp),
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    PlaylistCoverArtwork(
                                        tracks = pl.tracks,
                                        isSystemFavorites = pl.isSystemFavorites,
                                        customArtPath = pl.customArtPath,
                                        contentDescription = pl.name,
                                        modifier = Modifier.size(140.dp),
                                        cornerRadius = 10.dp,
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(pl.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(Formatters.trackCountLabel(pl.tracks.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
private fun TvTrackShelf(
    title: String,
    tracks: List<Track>,
    currentTrackId: Long?,
    onPlayAt: (Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionHeader(title = title)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            itemsIndexed(tracks, key = { idx, t -> "${title}_${t.id}_$idx" }) { idx, track ->
                val isCur = track.id == currentTrackId
                TvFocusableCard(
                    onClick = { onPlayAt(idx) },
                    modifier = Modifier.width(162.dp),
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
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
                            modifier = Modifier.size(142.dp),
                            cornerRadius = 10.dp,
                            targetSizePx = 220,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = if (isCur) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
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
            }
        }
    }
}

@Composable
private fun TvLibraryContent(
    hasPermission: Boolean,
    allTracks: List<Track>,
    albums: List<AlbumGroup>,
    artists: List<ArtistGroup>,
    favorites: List<Track>,
    playlists: List<PlaylistWithTracks>,
    currentTrackId: Long?,
    isPlaying: Boolean,
    onRequestPermission: () -> Unit,
    onPlayTracks: (List<Track>, Int, Boolean) -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onOpenAlbum: (AlbumGroup) -> Unit,
    onOpenArtist: (ArtistGroup) -> Unit,
    onOpenPlaylist: (Long) -> Unit,
) {
    var category by rememberSaveable { mutableStateOf(LibraryCategory.ALL_SONGS) }
    val cats = remember {
        listOf(
            LibraryCategory.ALL_SONGS,
            LibraryCategory.ALBUMS,
            LibraryCategory.ARTISTS,
            LibraryCategory.FAVORITES,
            LibraryCategory.PLAYLISTS,
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Библиотека", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(cats, key = { it.name }) { c ->
                TvFocusablePill(
                    label = c.label,
                    selected = c == category,
                    onClick = { category = c },
                )
            }
        }

        if (!hasPermission) {
            EmptyStatePanel(
                title = "Нет доступа к аудиофайлам",
                subtitle = "Предоставьте разрешение для чтения локальной музыки с устройства или USB-накопителя.",
                actionLabel = "Разрешить доступ",
                onAction = onRequestPermission,
            )
            return
        }

        when (category) {
            LibraryCategory.ALL_SONGS -> {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(allTracks, key = { _, t -> "tv_lib_${t.id}" }) { idx, track ->
                        TvFocusableTrackRow(
                            track = track,
                            isCurrentTrack = track.id == currentTrackId,
                            isPlaying = isPlaying,
                            onClick = { onPlayTracks(allTracks, idx, false) },
                            onToggleFavorite = { onToggleFavorite(track) },
                        )
                    }
                }
            }

            LibraryCategory.FAVORITES -> {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(favorites, key = { _, t -> "tv_fav_${t.id}" }) { idx, track ->
                        TvFocusableTrackRow(
                            track = track,
                            isCurrentTrack = track.id == currentTrackId,
                            isPlaying = isPlaying,
                            onClick = { onPlayTracks(favorites, idx, false) },
                            onToggleFavorite = { onToggleFavorite(track) },
                        )
                    }
                }
            }

            LibraryCategory.ALBUMS -> {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(albums, key = { "tv_alb_${it.id}_${it.title}" }) { alb ->
                        TvFocusableCard(onClick = { onOpenAlbum(alb) }, modifier = Modifier.fillMaxWidth()) {
                            Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                TrackArtwork(
                                    trackUri = alb.sampleTrack.contentUri,
                                    albumArtUri = alb.sampleTrack.albumArtUri,
                                    trackId = alb.sampleTrack.id,
                                    customArtPath = alb.customArtPath ?: alb.sampleTrack.customArtPath,
                                    filePath = alb.sampleTrack.filePath,
                                    onlineArtUrl = alb.sampleTrack.onlineArtUrl,
                                    contentDescription = alb.title,
                                    modifier = Modifier.size(56.dp),
                                    targetSizePx = 144,
                                )
                                Spacer(modifier = Modifier.width(14.dp))
                                Column {
                                    Text(alb.title, style = MaterialTheme.typography.titleMedium)
                                    Text("${alb.artist} • ${Formatters.trackCountLabel(alb.tracks.size)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }

            LibraryCategory.ARTISTS -> {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(artists, key = { "tv_art_${it.name}" }) { art ->
                        TvFocusableCard(onClick = { onOpenArtist(art) }, modifier = Modifier.fillMaxWidth()) {
                            Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Person, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
                                Spacer(modifier = Modifier.width(14.dp))
                                Column {
                                    Text(art.name, style = MaterialTheme.typography.titleMedium)
                                    Text(Formatters.trackCountLabel(art.tracks.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }

            else -> {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(playlists, key = { "tv_pl_list_${it.id}" }) { pl ->
                        TvFocusableCard(onClick = { onOpenPlaylist(pl.id) }, modifier = Modifier.fillMaxWidth()) {
                            Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                PlaylistCoverArtwork(
                                    tracks = pl.tracks,
                                    isSystemFavorites = pl.isSystemFavorites,
                                    customArtPath = pl.customArtPath,
                                    contentDescription = pl.name,
                                    modifier = Modifier.size(56.dp),
                                )
                                Spacer(modifier = Modifier.width(14.dp))
                                Column {
                                    Text(pl.name, style = MaterialTheme.typography.titleMedium)
                                    Text(Formatters.trackCountLabel(pl.tracks.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
private fun TvOnlineContent(
    query: String,
    trendingTracks: List<Track>,
    isTrendingLoading: Boolean,
    searchResults: com.example.domain.model.OnlineSearchResult,
    isSearching: Boolean,
    drillTitle: String?,
    drillTracks: List<Track>,
    isDrillLoading: Boolean,
    currentTrackId: Long?,
    isPlaying: Boolean,
    onQueryChange: (String) -> Unit,
    onRefresh: () -> Unit,
    onCloseDrill: () -> Unit,
    onPlayTracks: (List<Track>, Int, String) -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onOpenArtist: (com.example.domain.model.OnlineArtistItem) -> Unit,
    onOpenAlbum: (OnlineAlbumItem) -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val quickTags = remember { listOf("Synthwave", "Lo-Fi", "Rock", "Pop", "Ambient") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = drillTitle ?: "Онлайн-каталог",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
            if (drillTitle != null) {
                TvFocusablePill(label = "Назад", selected = false, onClick = onCloseDrill)
            } else {
                TvFocusablePill(label = "Обновить", selected = false, icon = Icons.Rounded.Refresh, onClick = onRefresh)
            }
        }

        if (drillTitle == null) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                placeholder = { Text("Поиск треков, альбомов, исполнителей...") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                modifier = Modifier.fillMaxWidth(),
            )

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(quickTags, key = { it }) { tag ->
                    TvFocusablePill(
                        label = tag,
                        selected = query.equals(tag, ignoreCase = true),
                        onClick = { onQueryChange(tag) },
                    )
                }
            }
        }

        val activeList = when {
            drillTitle != null -> drillTracks
            query.isNotBlank() -> searchResults.tracks
            else -> trendingTracks
        }
        val loading = isDrillLoading || isSearching || (query.isBlank() && isTrendingLoading && trendingTracks.isEmpty())

        if (loading && activeList.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (drillTitle == null && query.isNotBlank() && searchResults.artists.isNotEmpty()) {
                    item(key = "tv_online_artists") {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(searchResults.artists.take(8), key = { "${it.sourceType}_${it.id}" }) { art ->
                                TvFocusablePill(
                                    label = art.name,
                                    selected = false,
                                    icon = Icons.Rounded.Person,
                                    onClick = { onOpenArtist(art) },
                                )
                            }
                        }
                    }
                }
                if (drillTitle == null && query.isNotBlank() && searchResults.albums.isNotEmpty()) {
                    item(key = "tv_online_albums") {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(searchResults.albums.take(8), key = { "${it.sourceType}_${it.id}" }) { alb ->
                                TvFocusablePill(
                                    label = alb.title,
                                    selected = false,
                                    icon = Icons.Rounded.Album,
                                    onClick = { onOpenAlbum(alb) },
                                )
                            }
                        }
                    }
                }
                itemsIndexed(activeList, key = { idx, t -> "tv_onl_${t.id}_$idx" }) { idx, track ->
                    TvFocusableTrackRow(
                        track = track,
                        isCurrentTrack = track.id == currentTrackId,
                        isPlaying = isPlaying,
                        onClick = { onPlayTracks(activeList, idx, drillTitle ?: "Онлайн") },
                        onToggleFavorite = { onToggleFavorite(track) },
                    )
                }
            }
        }
    }
}

@Composable
private fun TvSearchContent(
    query: String,
    localTracks: List<Track>,
    onlineTracks: List<Track>,
    isOnlineSearching: Boolean,
    currentTrackId: Long?,
    isPlaying: Boolean,
    onQueryChange: (String) -> Unit,
    onCommitQuery: (String) -> Unit,
    onPlayTracks: (List<Track>, Int, String) -> Unit,
    onToggleFavorite: (Track) -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val merged = remember(localTracks, onlineTracks) {
        (localTracks + onlineTracks).distinctBy { "${it.sourceId}:${it.id}" }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Поиск музыки", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            placeholder = { Text("Введите название песни или исполнителя") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = {
                    if (query.isNotBlank()) onCommitQuery(query.trim())
                    keyboard?.hide()
                },
            ),
            modifier = Modifier.fillMaxWidth(),
        )

        if (isOnlineSearching && merged.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else if (merged.isEmpty()) {
            EmptyStatePanel(
                title = if (query.isBlank()) "Начните поиск" else "Ничего не найдено",
                subtitle = "Поиск работает одновременно по локальным трекам и онлайн-каталогам.",
            )
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(merged, key = { idx, t -> "tv_srch_${t.id}_$idx" }) { idx, track ->
                    TvFocusableTrackRow(
                        track = track,
                        isCurrentTrack = track.id == currentTrackId,
                        isPlaying = isPlaying,
                        onClick = { onPlayTracks(merged, idx, "Поиск: $query") },
                        onToggleFavorite = { onToggleFavorite(track) },
                    )
                }
            }
        }
    }
}
