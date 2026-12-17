package com.example

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.data.repository.CustomArtworkManager
import com.example.domain.model.Track
import com.example.service.VybePlaybackService
import com.example.ui.VybeViewModel
import com.example.ui.artist.ArtistProfileScreen
import com.example.ui.components.AddToPlaylistDialog
import com.example.ui.components.CreateOrRenamePlaylistDialog
import com.example.ui.components.SleepTimerDialog
import com.example.ui.components.TrackDetailsDialog
import com.example.ui.details.AlbumDetailScreen
import com.example.ui.details.ArtistDetailScreen
import com.example.ui.equalizer.EqualizerScreen
import com.example.ui.home.HomeScreen
import com.example.ui.library.LibraryCategory
import com.example.ui.library.LibraryScreen
import com.example.ui.online.DownloadsScreen
import com.example.ui.online.OnlineDiagnosticsSheet
import com.example.ui.online.OnlineScreen
import com.example.ui.player.FullPlayerScreen
import com.example.ui.player.MiniPlayerBar
import com.example.ui.playlist.PlaylistDetailScreen
import com.example.ui.search.SearchScreen
import com.example.ui.settings.SettingsScreen
import com.example.ui.theme.VybeTheme
import com.example.ui.tv.TvAppRoot
import com.example.util.DeviceProfile
import kotlinx.serialization.Serializable

@Serializable object HomeRoute
@Serializable object LibraryRoute
@Serializable object OnlineRoute
@Serializable object SearchRoute
@Serializable object SettingsRoute
@Serializable object DownloadsRoute
@Serializable data class PlaylistDetailRoute(val playlistId: Long)
@Serializable data class AlbumDetailRoute(val albumId: Long)
@Serializable data class ArtistDetailRoute(val artistName: String)
@Serializable data class ArtistProfileRoute(
    val artistName: String,
    val sourceId: String = "local",
    val sourceArtistId: String = "",
    val artworkUrl: String? = null,
)
@Serializable object EqualizerRoute

private data class TopTab(
    val route: Any,
    val routeKey: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
)

class MainActivity : ComponentActivity() {

    private val viewModel: VybeViewModel by viewModels()
    private val openPlayerSignal = mutableStateOf(false)

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (intent?.getBooleanExtra(VybePlaybackService.EXTRA_OPEN_PLAYER, false) == true) {
            openPlayerSignal.value = true
        }

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val isTv = remember { DeviceProfile.isTelevision(this@MainActivity) }
            val windowSizeClass = calculateWindowSizeClass(this)
            val useNavRail = windowSizeClass.widthSizeClass != WindowWidthSizeClass.Compact

            VybeTheme(
                themeMode = settings.themeMode,
                accentPreset = settings.accentPreset,
                animationsEnabled = settings.animationsEnabled,
            ) {
                if (isTv) {
                    TvAppRoot(
                        viewModel = viewModel,
                        openPlayerInitially = openPlayerSignal.value,
                        onConsumeOpenPlayerSignal = { openPlayerSignal.value = false },
                    )
                } else {
                    VybeAppRoot(
                        viewModel = viewModel,
                        useNavRail = useNavRail,
                        openPlayerInitially = openPlayerSignal.value,
                        onConsumeOpenPlayerSignal = { openPlayerSignal.value = false },
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        (application as VybeApplication).playbackController.connect()
        viewModel.onPermissionUpdated()
    }

    override fun onStop() {
        super.onStop()
        (application as VybeApplication).playbackController.disconnect()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(VybePlaybackService.EXTRA_OPEN_PLAYER, false)) {
            openPlayerSignal.value = true
        }
    }
}

@Composable
private fun VybeAppRoot(
    viewModel: VybeViewModel,
    useNavRail: Boolean,
    openPlayerInitially: Boolean,
    onConsumeOpenPlayerSignal: () -> Unit,
) {
    val navController = rememberNavController()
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
    val searchHistory by viewModel.searchHistory.collectAsStateWithLifecycle()
    val cacheSizeBytes by viewModel.artworkCacheSizeBytes.collectAsStateWithLifecycle()
    val trendingOnlineTracks by viewModel.trendingOnlineTracks.collectAsStateWithLifecycle()
    val isTrendingLoading by viewModel.isTrendingLoading.collectAsStateWithLifecycle()
    val trendingError by viewModel.trendingError.collectAsStateWithLifecycle()
    val onlineCatalogQuery by viewModel.onlineCatalogQuery.collectAsStateWithLifecycle()
    val onlineCatalogFilter by viewModel.onlineCatalogFilter.collectAsStateWithLifecycle()
    val onlineCatalogResults by viewModel.onlineCatalogResults.collectAsStateWithLifecycle()
    val isOnlineCatalogSearching by viewModel.isOnlineCatalogSearching.collectAsStateWithLifecycle()
    val onlineDrillTitle by viewModel.onlineDrillTitle.collectAsStateWithLifecycle()
    val onlineDrillSubtitle by viewModel.onlineDrillSubtitle.collectAsStateWithLifecycle()
    val onlineDrillTracks by viewModel.onlineDrillTracks.collectAsStateWithLifecycle()
    val isOnlineDrillLoading by viewModel.isOnlineDrillLoading.collectAsStateWithLifecycle()
    val onlineDrillError by viewModel.onlineDrillError.collectAsStateWithLifecycle()
    val diagnosticLogs by viewModel.diagnosticLogs.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val activeDownloadCount by viewModel.activeDownloadCount.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()

    var selectedLibraryCategory by rememberSaveable { mutableStateOf(LibraryCategory.ALL_SONGS) }
    var isFullPlayerVisible by rememberSaveable { mutableStateOf(false) }

    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var trackForPlaylistDialog by remember { mutableStateOf<Track?>(null) }
    var trackForDetailsDialog by remember { mutableStateOf<Track?>(null) }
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
            isFullPlayerVisible = true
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

    val tabs = remember {
        listOf(
            TopTab(HomeRoute, "HomeRoute", "Главная", Icons.Rounded.Home, Icons.Outlined.Home),
            TopTab(LibraryRoute, "LibraryRoute", "Библиотека", Icons.Rounded.LibraryMusic, Icons.Outlined.LibraryMusic),
            TopTab(OnlineRoute, "OnlineRoute", "Онлайн", Icons.Rounded.Explore, Icons.Outlined.Explore),
            TopTab(SearchRoute, "SearchRoute", "Поиск", Icons.Rounded.Search, Icons.Outlined.Search),
            TopTab(SettingsRoute, "SettingsRoute", "Настройки", Icons.Rounded.Settings, Icons.Outlined.Settings),
        )
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRouteName = navBackStackEntry?.destination?.route.orEmpty()
    val isEqualizerRoute = currentRouteName.contains("EqualizerRoute")

    fun navigateTopTab(route: Any) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    if (showCreatePlaylistDialog) {
        CreateOrRenamePlaylistDialog(
            title = "Создать плейлист",
            confirmLabel = "Создать",
            onConfirm = { name -> viewModel.createPlaylist(name) },
            onDismiss = { showCreatePlaylistDialog = false },
        )
    }

    trackForPlaylistDialog?.let { targetTrack ->
        AddToPlaylistDialog(
            track = targetTrack,
            playlists = playlists,
            onSelectPlaylist = { plId -> viewModel.addTrackToPlaylist(plId, targetTrack) },
            onCreateNewPlaylist = { name -> viewModel.createPlaylist(name, initialTrack = targetTrack) },
            onDismiss = { trackForPlaylistDialog = null },
        )
    }

    trackForDetailsDialog?.let { targetTrack ->
        TrackDetailsDialog(
            track = targetTrack,
            onDismiss = { trackForDetailsDialog = null },
        )
    }

    if (showSleepTimerDialog) {
        val progressState by viewModel.progressState.collectAsStateWithLifecycle()
        SleepTimerDialog(
            remainingMs = progressState.sleepTimerRemainingMs,
            onSelectMinutes = { mins -> viewModel.playback.startSleepTimer(mins) },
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

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            contentWindowInsets = WindowInsets.statusBars,
            bottomBar = {
                if (!useNavRail && !isEqualizerRoute) {
                    Column {
                        if (playbackState.currentTrack != null) {
                            MiniPlayerBar(
                                playbackState = playbackState,
                                onExpand = { isFullPlayerVisible = true },
                                onTogglePlayPause = { viewModel.playback.togglePlayPause() },
                                onSkipNext = { viewModel.playback.skipToNext() },
                                onToggleFavorite = { viewModel.toggleFavorite(it) },
                                onSkipPrevious = { viewModel.playback.skipToPrevious() },
                                progressFlow = viewModel.progressState,
                            )
                        }
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                        ) {
                            tabs.forEach { tab ->
                                val selected = currentRouteName.contains(tab.routeKey)
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateTopTab(tab.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = tab.label,
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = tab.label,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    modifier = Modifier.testTag("nav_${tab.routeKey.lowercase()}"),
                                )
                            }
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useNavRail && !isEqualizerRoute) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight(),
                    ) {
                        tabs.forEach { tab ->
                            val selected = currentRouteName.contains(tab.routeKey)
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTopTab(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label,
                                    )
                                },
                                label = { Text(tab.label, maxLines = 1) },
                            )
                        }
                    }
                }

                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    Box(modifier = Modifier.weight(1f)) {
                        NavHost(
                            navController = navController,
                            startDestination = HomeRoute,
                        ) {
                            fun openUnifiedArtist(
                                name: String,
                                sourceId: String = "local",
                                sourceArtistId: String = "",
                                artworkUrl: String? = null,
                            ) {
                                viewModel.openArtistProfile(name, sourceId, sourceArtistId, artworkUrl)
                                navController.navigate(
                                    ArtistProfileRoute(
                                        artistName = name,
                                        sourceId = sourceId,
                                        sourceArtistId = sourceArtistId,
                                        artworkUrl = artworkUrl,
                                    ),
                                )
                            }

                            composable<HomeRoute> {
                                HomeScreen(
                                    hasPermission = hasPermission,
                                    isScanning = isScanning,
                                    isOnlineAvailable = isOnlineAvailable,
                                    allTracks = allTracks,
                                    recentlyPlayed = recentlyPlayed,
                                    personalRecommendations = personalRecommendations,
                                    trendingOnlineTracks = trendingOnlineTracks,
                                    newOnlineAlbums = newOnlineAlbums,
                                    favoriteArtists = favoriteArtists,
                                    moodCollections = moodCollections,
                                    waveState = waveState,
                                    collections = collections,
                                    playlists = playlists,
                                    currentTrack = playbackState.currentTrack,
                                    isPlaying = playbackState.isPlaying,
                                    onRequestPermission = { permissionLauncher.launch(permissionsToRequest) },
                                    onRescan = { viewModel.refreshLibrary() },
                                    onShuffleAll = { viewModel.shuffleAllLibrary() },
                                    onContinueLast = {
                                        if (playbackState.currentTrack != null) {
                                            isFullPlayerVisible = true
                                        } else if (allTracks.isNotEmpty()) {
                                            viewModel.playTracks(allTracks, 0, false, "Вся медиатека")
                                        }
                                    },
                                    onTogglePlayPause = { viewModel.playback.togglePlayPause() },
                                    onStartMyWave = { mood -> viewModel.startMyWave(mood) },
                                    onWaveFeedback = { trk, fb -> viewModel.submitWaveFeedback(trk, fb) },
                                    onUnblockWaveArtist = { viewModel.unblockWaveArtist(it) },
                                    onPlayMoodCollection = { col ->
                                        if (col.tracks.isNotEmpty()) {
                                            viewModel.playTracks(col.tracks, 0, false, "Подборка • ${col.title}")
                                        } else {
                                            viewModel.startMyWave(col.mood)
                                        }
                                    },
                                    onPlayTracks = { list, idx, ctx -> viewModel.playTracks(list, idx, false, ctx) },
                                    onOpenAlbum = { album -> navController.navigate(AlbumDetailRoute(album.id)) },
                                    onOpenOnlineAlbum = { album ->
                                        viewModel.openOnlineAlbum(album)
                                        navigateTopTab(OnlineRoute)
                                    },
                                    onOpenFavoriteArtist = { fav ->
                                        openUnifiedArtist(
                                            name = fav.name,
                                            sourceId = fav.sourceId,
                                            sourceArtistId = fav.sourceArtistId,
                                            artworkUrl = fav.artworkUrl,
                                        )
                                    },
                                    onToggleFavorite = { trk -> viewModel.toggleFavorite(trk) },
                                    onPlayNext = { viewModel.playback.playNextInQueue(it) },
                                    onAddToQueue = { viewModel.playback.addToQueue(it) },
                                    onAddToPlaylist = { trackForPlaylistDialog = it },
                                    onShowDetails = { trackForDetailsDialog = it },
                                    onOpenPlaylist = { plId -> navController.navigate(PlaylistDetailRoute(plId)) },
                                    onCreatePlaylistClick = { showCreatePlaylistDialog = true },
                                    onOpenAllSongs = {
                                        selectedLibraryCategory = LibraryCategory.ALL_SONGS
                                        navigateTopTab(LibraryRoute)
                                    },
                                    onOpenFavorites = {
                                        selectedLibraryCategory = LibraryCategory.FAVORITES
                                        navigateTopTab(LibraryRoute)
                                    },
                                    onOpenOnlineTab = { navigateTopTab(OnlineRoute) },
                                )
                            }

                            composable<LibraryRoute> {
                                LibraryScreen(
                                    selectedCategory = selectedLibraryCategory,
                                    onSelectCategory = { selectedLibraryCategory = it },
                                    hasPermission = hasPermission,
                                    allTracks = allTracks,
                                    collections = collections,
                                    playlists = playlists,
                                    sortOption = settings.sortOption,
                                    sortAscending = settings.sortAscending,
                                    activeDownloadCount = activeDownloadCount,
                                    currentTrackId = playbackState.currentTrack?.id,
                                    isPlaying = playbackState.isPlaying,
                                    onRequestPermission = { permissionLauncher.launch(permissionsToRequest) },
                                    onChangeSort = { opt, asc -> viewModel.setSort(opt, asc) },
                                    onPlayTracks = { list, idx, shuf -> viewModel.playTracks(list, idx, shuf, "Библиотека") },
                                    onToggleFavorite = { viewModel.toggleFavorite(it) },
                                    onPlayNext = { viewModel.playback.playNextInQueue(it) },
                                    onAddToQueue = { viewModel.playback.addToQueue(it) },
                                    onAddToPlaylist = { trackForPlaylistDialog = it },
                                    onShowDetails = { trackForDetailsDialog = it },
                                    onOpenAlbum = { album -> navController.navigate(AlbumDetailRoute(album.id)) },
                                    onOpenArtist = { artist ->
                                        openUnifiedArtist(
                                            name = artist.name,
                                            sourceId = "local",
                                            artworkUrl = artist.sampleTrack.customArtPath ?: artist.sampleTrack.albumArtUri,
                                        )
                                    },
                                    onOpenPlaylist = { plId -> navController.navigate(PlaylistDetailRoute(plId)) },
                                    onCreatePlaylist = { showCreatePlaylistDialog = true },
                                    onOpenDownloads = { navController.navigate(DownloadsRoute) },
                                )
                            }

                            composable<OnlineRoute> {
                                OnlineScreen(
                                    query = onlineCatalogQuery,
                                    filter = onlineCatalogFilter,
                                    trendingTracks = trendingOnlineTracks,
                                    isTrendingLoading = isTrendingLoading,
                                    trendingError = trendingError,
                                    searchResults = onlineCatalogResults,
                                    isSearching = isOnlineCatalogSearching,
                                    drillTitle = onlineDrillTitle,
                                    drillSubtitle = onlineDrillSubtitle,
                                    drillTracks = onlineDrillTracks,
                                    isDrillLoading = isOnlineDrillLoading,
                                    drillError = onlineDrillError,
                                    downloads = downloads,
                                    activeDownloadCount = activeDownloadCount,
                                    currentTrackId = playbackState.currentTrack?.id,
                                    isPlaying = playbackState.isPlaying,
                                    onQueryChange = { viewModel.updateOnlineCatalogQuery(it) },
                                    onSelectFilter = { viewModel.setOnlineCatalogFilter(it) },
                                    onRefreshTrending = { viewModel.refreshOnlineTrending() },
                                    onPlayTracks = { list, idx, ctx -> viewModel.playTracks(list, idx, false, ctx) },
                                    onOpenAlbum = { viewModel.openOnlineAlbum(it) },
                                    onOpenArtist = { art ->
                                        openUnifiedArtist(
                                            name = art.name,
                                            sourceId = art.sourceType.key,
                                            sourceArtistId = art.id,
                                            artworkUrl = art.artworkUrl,
                                        )
                                    },
                                    onOpenPlaylist = { viewModel.openOnlinePlaylist(it) },
                                    onCloseDrillDown = { viewModel.closeOnlineDrillDown() },
                                    onToggleFavorite = { viewModel.toggleFavorite(it) },
                                    onPlayNext = { viewModel.playback.playNextInQueue(it) },
                                    onAddToQueue = { viewModel.playback.addToQueue(it) },
                                    onAddToPlaylist = { trackForPlaylistDialog = it },
                                    onShowDetails = { trackForDetailsDialog = it },
                                    onDownloadTrack = { viewModel.downloadTrack(it) },
                                    onOpenDownloads = { navController.navigate(DownloadsRoute) },
                                    onOpenDiagnostics = { showDiagnosticsSheet = true },
                                )
                            }

                            composable<DownloadsRoute> {
                                DownloadsScreen(
                                    downloads = downloads,
                                    onBack = { navController.popBackStack() },
                                    onCancelDownload = { viewModel.cancelDownload(it) },
                                    onRetryDownload = { viewModel.retryDownload(it) },
                                    onDeleteRecord = { viewModel.deleteDownloadRecord(it) },
                                    onClearFinished = { viewModel.clearFinishedDownloads() },
                                    onPlayCompleted = { record ->
                                        val matched = allTracks.firstOrNull { tr ->
                                            (!record.localContentUri.isNullOrBlank() && tr.contentUri == record.localContentUri) ||
                                                (!record.localFilePath.isNullOrBlank() && tr.filePath == record.localFilePath)
                                        }
                                        val playable = matched ?: record.localContentUri?.let { uri ->
                                            Track(
                                                id = -record.id - 10_000L,
                                                title = record.title,
                                                artist = record.artist,
                                                album = record.album,
                                                albumId = -1L,
                                                durationMs = record.durationMs,
                                                contentUri = uri,
                                                albumArtUri = null,
                                                filePath = record.localFilePath.orEmpty(),
                                                folderName = "VYBE",
                                                folderPath = "Music/VYBE",
                                                genre = null,
                                                sizeBytes = record.bytesDownloaded,
                                                format = record.format,
                                                dateAddedSec = record.createdAt / 1000L,
                                                onlineArtUrl = record.artworkUrl,
                                            )
                                        }
                                        if (playable != null) {
                                            viewModel.playTracks(listOf(playable), 0, false, "Загрузки")
                                        }
                                    },
                                )
                            }

                            composable<SearchRoute> {
                                SearchScreen(
                                    query = searchQuery,
                                    searchScope = searchScope,
                                    results = searchResults,
                                    onlineResults = searchOnlineResults,
                                    isOnlineSearching = isSearchOnlineLoading,
                                    downloads = downloads,
                                    searchHistory = searchHistory,
                                    currentTrackId = playbackState.currentTrack?.id,
                                    isPlaying = playbackState.isPlaying,
                                    onQueryChange = { viewModel.updateSearchQuery(it) },
                                    onSelectScope = { viewModel.setSearchScope(it) },
                                    onCommitQuery = { viewModel.commitSearchQuery(it) },
                                    onDeleteHistoryItem = { viewModel.deleteSearchQuery(it) },
                                    onClearHistory = { viewModel.clearSearchHistory() },
                                    onPlayTracks = { list, idx, ctx -> viewModel.playTracks(list, idx, false, ctx) },
                                    onPlayAlbum = { alb -> navController.navigate(AlbumDetailRoute(alb.id)) },
                                    onPlayArtist = { art ->
                                        openUnifiedArtist(
                                            name = art.name,
                                            sourceId = "local",
                                            artworkUrl = art.sampleTrack.customArtPath ?: art.sampleTrack.albumArtUri,
                                        )
                                    },
                                    onOpenPlaylist = { pl -> navController.navigate(PlaylistDetailRoute(pl.id)) },
                                    onOpenOnlineAlbum = { alb ->
                                        viewModel.openOnlineAlbum(alb)
                                        navigateTopTab(OnlineRoute)
                                    },
                                    onOpenOnlineArtist = { art ->
                                        openUnifiedArtist(
                                            name = art.name,
                                            sourceId = art.sourceType.key,
                                            sourceArtistId = art.id,
                                            artworkUrl = art.artworkUrl,
                                        )
                                    },
                                    onOpenOnlinePlaylist = { pl ->
                                        viewModel.openOnlinePlaylist(pl)
                                        navigateTopTab(OnlineRoute)
                                    },
                                    onOpenOnlineDiagnostics = { showDiagnosticsSheet = true },
                                    onToggleFavorite = { viewModel.toggleFavorite(it) },
                                    onPlayNext = { viewModel.playback.playNextInQueue(it) },
                                    onAddToQueue = { viewModel.playback.addToQueue(it) },
                                    onAddToPlaylist = { trackForPlaylistDialog = it },
                                    onShowDetails = { trackForDetailsDialog = it },
                                    onDownloadTrack = { viewModel.downloadTrack(it) },
                                )
                            }

                            composable<SettingsRoute> {
                                SettingsScreen(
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
                                    onOpenEqualizer = { navController.navigate(EqualizerRoute) },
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
                                )
                            }

                            composable<PlaylistDetailRoute> { entry ->
                                val route = entry.toRoute<PlaylistDetailRoute>()
                                val playlist = playlists.firstOrNull { it.id == route.playlistId }
                                if (playlist != null) {
                                    PlaylistDetailScreen(
                                        playlist = playlist,
                                        allTracks = allTracks,
                                        currentTrackId = playbackState.currentTrack?.id,
                                        isPlaying = playbackState.isPlaying,
                                        onBack = { navController.popBackStack() },
                                        onPlayAll = { shuffle ->
                                            if (playlist.tracks.isNotEmpty()) {
                                                val start = if (shuffle) playlist.tracks.indices.random() else 0
                                                viewModel.playTracks(
                                                    playlist.tracks,
                                                    start,
                                                    shuffle,
                                                    "Плейлист • ${playlist.name}",
                                                )
                                            }
                                        },
                                        onPlayTrackAt = { idx ->
                                            viewModel.playTracks(
                                                playlist.tracks,
                                                idx,
                                                false,
                                                "Плейлист • ${playlist.name}",
                                            )
                                        },
                                        onRenamePlaylist = { newName -> viewModel.renamePlaylist(playlist.id, newName) },
                                        onDeletePlaylist = { viewModel.deletePlaylist(playlist.id) },
                                        onChangePlaylistCover = { uri -> viewModel.setCustomPlaylistCover(playlist.id, uri) },
                                        onResetPlaylistCover = {
                                            viewModel.removeCustomCover(CustomArtworkManager.TYPE_PLAYLIST, playlist.id)
                                        },
                                        onAddTrackToPlaylist = { trackId -> viewModel.addTrackToPlaylist(playlist.id, trackId) },
                                        onRemoveTrackFromPlaylist = { trackId -> viewModel.removeTrackFromPlaylist(playlist.id, trackId) },
                                        onMoveTrack = { from, to -> viewModel.moveTrackInPlaylist(playlist.id, from, to) },
                                        onToggleFavorite = { viewModel.toggleFavorite(it) },
                                        onPlayNext = { viewModel.playback.playNextInQueue(it) },
                                        onAddToQueue = { viewModel.playback.addToQueue(it) },
                                        onAddToOtherPlaylist = { trackForPlaylistDialog = it },
                                        onShowDetails = { trackForDetailsDialog = it },
                                    )
                                }
                            }

                            composable<AlbumDetailRoute> { entry ->
                                val route = entry.toRoute<AlbumDetailRoute>()
                                val album = collections.albums.firstOrNull { it.id == route.albumId }
                                if (album != null) {
                                    AlbumDetailScreen(
                                        album = album,
                                        currentTrackId = playbackState.currentTrack?.id,
                                        isPlaying = playbackState.isPlaying,
                                        onBack = { navController.popBackStack() },
                                        onOpenArtist = { artistName ->
                                            viewModel.openArtistProfile(artistName, "local")
                                            navController.navigate(ArtistProfileRoute(artistName = artistName, sourceId = "local"))
                                        },
                                        onPlayTracks = { list, idx, shuf, ctx ->
                                            viewModel.playTracks(list, idx, shuf, ctx)
                                        },
                                        onChangeAlbumCover = { albId, uri ->
                                            viewModel.setCustomAlbumCover(albId, uri)
                                        },
                                        onResetAlbumCover = { albId ->
                                            viewModel.removeCustomCover(CustomArtworkManager.TYPE_ALBUM, albId)
                                        },
                                        onToggleFavorite = { viewModel.toggleFavorite(it) },
                                        onPlayNext = { viewModel.playback.playNextInQueue(it) },
                                        onAddToQueue = { viewModel.playback.addToQueue(it) },
                                        onAddToPlaylist = { trackForPlaylistDialog = it },
                                        onShowDetails = { trackForDetailsDialog = it },
                                    )
                                }
                            }

                            composable<ArtistProfileRoute> { entry ->
                                val route = entry.toRoute<ArtistProfileRoute>()
                                LaunchedEffect(route.artistName, route.sourceId, route.sourceArtistId) {
                                    if (artistProfileState is com.example.ui.artist.ArtistProfileUiState.Idle) {
                                        viewModel.openArtistProfile(
                                            name = route.artistName,
                                            sourceId = route.sourceId,
                                            sourceArtistId = route.sourceArtistId,
                                            artworkUrl = route.artworkUrl,
                                        )
                                    }
                                }
                                ArtistProfileScreen(
                                    state = artistProfileState,
                                    downloads = downloads,
                                    currentTrackId = playbackState.currentTrack?.id,
                                    isPlaying = playbackState.isPlaying,
                                    onBack = { navController.popBackStack() },
                                    onRetry = { viewModel.retryArtistProfile() },
                                    onToggleFollow = { profile -> viewModel.toggleFollowArtist(profile) },
                                    onPlayTracks = { list, idx, shuf, ctx ->
                                        viewModel.playTracks(list, idx, shuf, ctx)
                                    },
                                    onOpenLocalAlbum = { alb -> navController.navigate(AlbumDetailRoute(alb.id)) },
                                    onOpenOnlineAlbum = { alb ->
                                        viewModel.openOnlineAlbum(alb)
                                        navigateTopTab(OnlineRoute)
                                    },
                                    onOpenOnlineArtist = { art ->
                                        viewModel.openArtistProfile(
                                            name = art.name,
                                            sourceId = art.sourceType.key,
                                            sourceArtistId = art.id,
                                            artworkUrl = art.artworkUrl,
                                        )
                                        navController.navigate(
                                            ArtistProfileRoute(
                                                artistName = art.name,
                                                sourceId = art.sourceType.key,
                                                sourceArtistId = art.id,
                                                artworkUrl = art.artworkUrl,
                                            ),
                                        )
                                    },
                                    onOpenLocalArtist = { art ->
                                        viewModel.openArtistProfile(
                                            name = art.name,
                                            sourceId = "local",
                                            artworkUrl = art.sampleTrack.customArtPath ?: art.sampleTrack.albumArtUri,
                                        )
                                        navController.navigate(
                                            ArtistProfileRoute(
                                                artistName = art.name,
                                                sourceId = "local",
                                                artworkUrl = art.sampleTrack.customArtPath ?: art.sampleTrack.albumArtUri,
                                            ),
                                        )
                                    },
                                    onToggleFavorite = { trk -> viewModel.toggleFavorite(trk) },
                                    onPlayNext = { viewModel.playback.playNextInQueue(it) },
                                    onAddToQueue = { viewModel.playback.addToQueue(it) },
                                    onAddToPlaylist = { trackForPlaylistDialog = it },
                                    onShowDetails = { trackForDetailsDialog = it },
                                    onDownloadTrack = { viewModel.downloadTrack(it) },
                                )
                            }

                            composable<ArtistDetailRoute> { entry ->
                                val route = entry.toRoute<ArtistDetailRoute>()
                                val artist = collections.artists.firstOrNull {
                                    it.name.equals(route.artistName, ignoreCase = true)
                                }
                                if (artist != null) {
                                    val artistAlbums = remember(collections.albums, artist.name) {
                                        collections.albums.filter {
                                            it.artist.equals(artist.name, ignoreCase = true) ||
                                                it.tracks.any { t -> t.artist.equals(artist.name, ignoreCase = true) }
                                        }
                                    }
                                    ArtistDetailScreen(
                                        artist = artist,
                                        artistAlbums = artistAlbums,
                                        currentTrackId = playbackState.currentTrack?.id,
                                        isPlaying = playbackState.isPlaying,
                                        onBack = { navController.popBackStack() },
                                        onOpenAlbum = { album ->
                                            navController.navigate(AlbumDetailRoute(album.id))
                                        },
                                        onPlayTracks = { list, idx, shuf, ctx ->
                                            viewModel.playTracks(list, idx, shuf, ctx)
                                        },
                                        onToggleFavorite = { viewModel.toggleFavorite(it) },
                                        onPlayNext = { viewModel.playback.playNextInQueue(it) },
                                        onAddToQueue = { viewModel.playback.addToQueue(it) },
                                        onAddToPlaylist = { trackForPlaylistDialog = it },
                                        onShowDetails = { trackForDetailsDialog = it },
                                    )
                                }
                            }

                            composable<EqualizerRoute> {
                                EqualizerScreen(
                                    state = audioEffectsState,
                                    hasActiveTrack = playbackState.currentTrack != null,
                                    onBack = { navController.popBackStack() },
                                    onToggleEnabled = { viewModel.setEqEnabled(it) },
                                    onSelectPreset = { viewModel.applyEqPreset(it) },
                                    onBandLevelChange = { idx, level -> viewModel.setEqBandLevel(idx, level) },
                                    onBassBoostChange = { viewModel.setBassBoost(it) },
                                    onVirtualizerChange = { viewModel.setVirtualizer(it) },
                                )
                            }
                        }
                    }

                    if (useNavRail && playbackState.currentTrack != null && !isEqualizerRoute) {
                        MiniPlayerBar(
                            playbackState = playbackState,
                            onExpand = { isFullPlayerVisible = true },
                            onTogglePlayPause = { viewModel.playback.togglePlayPause() },
                            onSkipNext = { viewModel.playback.skipToNext() },
                            onToggleFavorite = { viewModel.toggleFavorite(it) },
                            onSkipPrevious = { viewModel.playback.skipToPrevious() },
                            progressFlow = viewModel.progressState,
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = isFullPlayerVisible,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
        ) {
            FullPlayerScreen(
                playbackState = playbackState,
                activeLyrics = activeLyrics,
                isLyricsSearching = isLyricsSearching,
                onCollapse = { isFullPlayerVisible = false },
                onTogglePlayPause = { viewModel.playback.togglePlayPause() },
                onSkipPrevious = { viewModel.playback.skipToPrevious() },
                onSkipNext = { viewModel.playback.skipToNext() },
                onSeekTo = { viewModel.playback.seekTo(it) },
                onToggleShuffle = { viewModel.playback.toggleShuffle() },
                onCycleRepeat = { viewModel.playback.cycleRepeatMode() },
                onToggleFavorite = { viewModel.toggleFavorite(it) },
                onOpenEqualizer = {
                    isFullPlayerVisible = false
                    navController.navigate(EqualizerRoute)
                },
                onOpenSleepTimer = { showSleepTimerDialog = true },
                onAddToPlaylist = { trackForPlaylistDialog = it },
                onShowTrackDetails = { trackForDetailsDialog = it },
                onOpenArtist = { artistName ->
                    val current = playbackState.currentTrack
                    val srcId = if (current?.isOnline == true) current.sourceId.ifBlank { "hitmos" } else "local"
                    val primaryName = com.example.data.repository.TrackPersistenceMapper.primaryArtistName(artistName)
                    isFullPlayerVisible = false
                    viewModel.openArtistProfile(
                        name = primaryName,
                        sourceId = srcId,
                        artworkUrl = current?.onlineArtUrl ?: current?.albumArtUri,
                    )
                    navController.navigate(
                        ArtistProfileRoute(
                            artistName = primaryName,
                            sourceId = srcId,
                            artworkUrl = current?.onlineArtUrl ?: current?.albumArtUri,
                        ),
                    )
                },
                onOpenAlbum = { albumId ->
                    isFullPlayerVisible = false
                    navController.navigate(AlbumDetailRoute(albumId))
                },
                onSearchOnlineLyrics = { trk -> viewModel.searchLyricsOnlineNow(trk) },
                onDownloadTrack = { trk -> viewModel.downloadTrack(trk) },
                onSaveLyrics = { trk, raw, offset, src ->
                    viewModel.saveLyrics(trk, raw, offset, src)
                },
                onUpdateLyricsOffset = { trk, cur, newOff ->
                    viewModel.updateLyricsOffset(trk, cur, newOff)
                },
                onImportLyricsFile = { trk, uri, cb ->
                    viewModel.importLyricsFromUri(trk, uri, cb)
                },
                onDeleteLyrics = { trk ->
                    viewModel.deleteLyrics(trk)
                },
                onChangeTrackCover = { trackId, uri ->
                    viewModel.setCustomTrackCover(trackId, uri)
                },
                onResetTrackCover = { trackId ->
                    viewModel.removeCustomCover(CustomArtworkManager.TYPE_TRACK, trackId)
                },
                onJumpToQueueIndex = { viewModel.playback.jumpToQueueIndex(it) },
                onRemoveQueueItem = { viewModel.playback.removeFromQueue(it) },
                onMoveQueueItem = { from, to -> viewModel.playback.moveQueueItem(from, to) },
                onClearQueue = { viewModel.playback.clearQueue() },
                onVolumeChange = { viewModel.playback.setVolume(it) },
                onPlaybackSpeedChange = { viewModel.setPlaybackSpeed(it) },
                onPreservePitchChange = { viewModel.setPreservePitch(it) },
                isWaveContext = waveState.isWaveActive,
                onWaveFeedback = { trk, fb -> viewModel.submitWaveFeedback(trk, fb) },
                progressFlow = viewModel.progressState,
            )
        }
    }
}
