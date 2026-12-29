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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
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
import com.example.ui.account.AccountDialog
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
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

    var selectedLibraryCategory by rememberSaveable { mutableStateOf(LibraryCategory.ALL_SONGS) }
    var isFullPlayerVisible by rememberSaveable { mutableStateOf(false) }

    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var trackForPlaylistDialog by remember { mutableStateOf<Track?>(null) }
    var trackForDetailsDialog by remember { mutableStateOf<Track?>(null) }
    var showSleepTimerDialog by remember { mutableStateOf(false) }
    var showDiagnosticsSheet by remember { mutableStateOf(false) }
    var showAccountDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val accountState by viewModel.accountState.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.attemptSilentSignIn(context)
    }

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
        if (openPlayerInitially && viewModel.playbackState.value.currentTrack != null) {
            isFullPlayerVisible = true
            onConsumeOpenPlayerSignal()
        }
    }

    SnackbarObserverHost(
        viewModel = viewModel,
        snackbarHostState = snackbarHostState,
    )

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

    if (showCreatePlaylistDialog) {
        CreateOrRenamePlaylistDialog(
            title = "Создать плейлист",
            confirmLabel = "Создать",
            onConfirm = { name -> viewModel.createPlaylist(name) },
            onDismiss = { showCreatePlaylistDialog = false },
        )
    }

    trackForPlaylistDialog?.let { targetTrack ->
        AddToPlaylistDialogHost(
            viewModel = viewModel,
            targetTrack = targetTrack,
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
        SleepTimerDialogHost(
            viewModel = viewModel,
            onDismiss = { showSleepTimerDialog = false },
        )
    }

    if (showDiagnosticsSheet) {
        OnlineDiagnosticsHost(
            viewModel = viewModel,
            onDismiss = { showDiagnosticsSheet = false },
        )
    }

    if (showAccountDialog) {
        AccountDialog(
            state = accountState,
            onSignInClick = { viewModel.signInWithGoogle(context) },
            onSyncNowClick = { viewModel.syncCloudNow() },
            onSignOutClick = {
                viewModel.signOut(context)
                showAccountDialog = false
            },
            onDismiss = { showAccountDialog = false },
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            contentWindowInsets = WindowInsets.statusBars,
            bottomBar = {
                if (!useNavRail && !isEqualizerRoute) {
                    Column {
                        MiniPlayerHost(
                            viewModel = viewModel,
                            onExpand = { isFullPlayerVisible = true },
                        )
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
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Clip,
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
                            composable<HomeRoute> {
                                HomeRouteHost(
                                    viewModel = viewModel,
                                    onRequestPermission = { permissionLauncher.launch(permissionsToRequest) },
                                    onOpenFullPlayer = { isFullPlayerVisible = true },
                                    onOpenAlbum = { album -> navController.navigate(AlbumDetailRoute(album.id)) },
                                    onOpenOnlineTab = { navigateTopTab(OnlineRoute) },
                                    onOpenArtist = { name, srcId, artId, artUrl ->
                                        openUnifiedArtist(name, srcId, artId, artUrl)
                                    },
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
                                    onOpenAccount = { showAccountDialog = true },
                                )
                            }

                            composable<LibraryRoute> {
                                LibraryRouteHost(
                                    viewModel = viewModel,
                                    selectedCategory = selectedLibraryCategory,
                                    onSelectCategory = { selectedLibraryCategory = it },
                                    onRequestPermission = { permissionLauncher.launch(permissionsToRequest) },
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
                                OnlineRouteHost(
                                    viewModel = viewModel,
                                    onOpenArtist = { name, srcId, artId, artUrl ->
                                        openUnifiedArtist(name, srcId, artId, artUrl)
                                    },
                                    onAddToPlaylist = { trackForPlaylistDialog = it },
                                    onShowDetails = { trackForDetailsDialog = it },
                                    onOpenDownloads = { navController.navigate(DownloadsRoute) },
                                    onOpenDiagnostics = { showDiagnosticsSheet = true },
                                )
                            }

                            composable<DownloadsRoute> {
                                DownloadsRouteHost(
                                    viewModel = viewModel,
                                    onBack = { navController.popBackStack() },
                                )
                            }

                            composable<SearchRoute> {
                                SearchRouteHost(
                                    viewModel = viewModel,
                                    onOpenAlbum = { alb -> navController.navigate(AlbumDetailRoute(alb.id)) },
                                    onOpenArtist = { name, srcId, artId, artUrl ->
                                        openUnifiedArtist(name, srcId, artId, artUrl)
                                    },
                                    onOpenPlaylist = { pl -> navController.navigate(PlaylistDetailRoute(pl.id)) },
                                    onOpenOnlineTab = { navigateTopTab(OnlineRoute) },
                                    onOpenDiagnostics = { showDiagnosticsSheet = true },
                                    onAddToPlaylist = { trackForPlaylistDialog = it },
                                    onShowDetails = { trackForDetailsDialog = it },
                                )
                            }

                            composable<SettingsRoute> {
                                SettingsRouteHost(
                                    viewModel = viewModel,
                                    onOpenEqualizer = { navController.navigate(EqualizerRoute) },
                                    onOpenSleepTimer = { showSleepTimerDialog = true },
                                    onOpenDiagnostics = { showDiagnosticsSheet = true },
                                )
                            }

                            composable<PlaylistDetailRoute> { entry ->
                                val route = entry.toRoute<PlaylistDetailRoute>()
                                PlaylistDetailRouteHost(
                                    viewModel = viewModel,
                                    playlistId = route.playlistId,
                                    onBack = { navController.popBackStack() },
                                    onAddToOtherPlaylist = { trackForPlaylistDialog = it },
                                    onShowDetails = { trackForDetailsDialog = it },
                                )
                            }

                            composable<AlbumDetailRoute> { entry ->
                                val route = entry.toRoute<AlbumDetailRoute>()
                                AlbumDetailRouteHost(
                                    viewModel = viewModel,
                                    albumId = route.albumId,
                                    onBack = { navController.popBackStack() },
                                    onOpenArtist = { artistName ->
                                        openUnifiedArtist(artistName, "local")
                                    },
                                    onAddToPlaylist = { trackForPlaylistDialog = it },
                                    onShowDetails = { trackForDetailsDialog = it },
                                )
                            }

                            composable<ArtistProfileRoute> { entry ->
                                val route = entry.toRoute<ArtistProfileRoute>()
                                ArtistProfileRouteHost(
                                    viewModel = viewModel,
                                    route = route,
                                    onBack = { navController.popBackStack() },
                                    onOpenLocalAlbum = { alb -> navController.navigate(AlbumDetailRoute(alb.id)) },
                                    onOpenOnlineTab = { navigateTopTab(OnlineRoute) },
                                    onOpenArtist = { name, srcId, artId, artUrl ->
                                        openUnifiedArtist(name, srcId, artId, artUrl)
                                    },
                                    onAddToPlaylist = { trackForPlaylistDialog = it },
                                    onShowDetails = { trackForDetailsDialog = it },
                                )
                            }

                            composable<ArtistDetailRoute> { entry ->
                                val route = entry.toRoute<ArtistDetailRoute>()
                                ArtistDetailRouteHost(
                                    viewModel = viewModel,
                                    artistName = route.artistName,
                                    onBack = { navController.popBackStack() },
                                    onOpenAlbum = { album -> navController.navigate(AlbumDetailRoute(album.id)) },
                                    onAddToPlaylist = { trackForPlaylistDialog = it },
                                    onShowDetails = { trackForDetailsDialog = it },
                                )
                            }

                            composable<EqualizerRoute> {
                                EqualizerRouteHost(
                                    viewModel = viewModel,
                                    onBack = { navController.popBackStack() },
                                )
                            }
                        }
                    }

                    if (useNavRail && !isEqualizerRoute) {
                        MiniPlayerHost(
                            viewModel = viewModel,
                            onExpand = { isFullPlayerVisible = true },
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
            FullPlayerHost(
                viewModel = viewModel,
                onCollapse = { isFullPlayerVisible = false },
                onOpenEqualizer = {
                    isFullPlayerVisible = false
                    navController.navigate(EqualizerRoute)
                },
                onOpenSleepTimer = { showSleepTimerDialog = true },
                onAddToPlaylist = { trackForPlaylistDialog = it },
                onShowTrackDetails = { trackForDetailsDialog = it },
                onOpenArtist = { name, srcId, artUrl ->
                    isFullPlayerVisible = false
                    openUnifiedArtist(name, srcId, artworkUrl = artUrl)
                },
                onOpenAlbum = { albumId ->
                    isFullPlayerVisible = false
                    navController.navigate(AlbumDetailRoute(albumId))
                },
            )
        }
    }
}

@Composable
private fun SnackbarObserverHost(
    viewModel: VybeViewModel,
    snackbarHostState: SnackbarHostState,
) {
    val playbackError by remember(viewModel) {
        viewModel.playbackState.map { it.errorMessage }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()

    LaunchedEffect(playbackError) {
        val msg = playbackError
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
}

@Composable
private fun AddToPlaylistDialogHost(
    viewModel: VybeViewModel,
    targetTrack: Track,
    onDismiss: () -> Unit,
) {
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    AddToPlaylistDialog(
        track = targetTrack,
        playlists = playlists,
        onSelectPlaylist = { plId -> viewModel.addTrackToPlaylist(plId, targetTrack) },
        onCreateNewPlaylist = { name -> viewModel.createPlaylist(name, initialTrack = targetTrack) },
        onDismiss = onDismiss,
    )
}

@Composable
private fun SleepTimerDialogHost(
    viewModel: VybeViewModel,
    onDismiss: () -> Unit,
) {
    val remainingMs by remember(viewModel) {
        viewModel.progressState.map { it.sleepTimerRemainingMs }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)
    SleepTimerDialog(
        remainingMs = remainingMs,
        onSelectMinutes = { mins -> viewModel.playback.startSleepTimer(mins) },
        onCancelTimer = { viewModel.playback.cancelSleepTimer() },
        onDismiss = onDismiss,
    )
}

@Composable
private fun OnlineDiagnosticsHost(
    viewModel: VybeViewModel,
    onDismiss: () -> Unit,
) {
    val diagnosticLogs by viewModel.diagnosticLogs.collectAsStateWithLifecycle()
    OnlineDiagnosticsSheet(
        entries = diagnosticLogs,
        reportText = viewModel.formatDiagnosticsReport(),
        onCopyReport = { viewModel.notifyDiagnosticsCopied() },
        onClear = { viewModel.clearDiagnostics() },
        onDismiss = onDismiss,
    )
}

@Composable
private fun MiniPlayerHost(
    viewModel: VybeViewModel,
    onExpand: () -> Unit,
) {
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    if (playbackState.currentTrack != null) {
        MiniPlayerBar(
            playbackState = playbackState,
            onExpand = onExpand,
            onTogglePlayPause = { viewModel.playback.togglePlayPause() },
            onSkipNext = { viewModel.playback.skipToNext() },
            onToggleFavorite = { viewModel.toggleFavorite(it) },
            onSkipPrevious = { viewModel.playback.skipToPrevious() },
            progressFlow = viewModel.progressState,
        )
    }
}

@Composable
private fun FullPlayerHost(
    viewModel: VybeViewModel,
    onCollapse: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onShowTrackDetails: (Track) -> Unit,
    onOpenArtist: (String, String, String?) -> Unit,
    onOpenAlbum: (Long) -> Unit,
) {
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val activeLyrics by viewModel.activeLyrics.collectAsStateWithLifecycle()
    val isLyricsSearching by viewModel.isLyricsSearching.collectAsStateWithLifecycle()
    val isWaveActive by remember(viewModel) {
        viewModel.waveState.map { it.isWaveActive }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)

    FullPlayerScreen(
        playbackState = playbackState,
        activeLyrics = activeLyrics,
        isLyricsSearching = isLyricsSearching,
        onCollapse = onCollapse,
        onTogglePlayPause = { viewModel.playback.togglePlayPause() },
        onSkipPrevious = { viewModel.playback.skipToPrevious() },
        onSkipNext = { viewModel.playback.skipToNext() },
        onSeekTo = { viewModel.playback.seekTo(it) },
        onToggleShuffle = { viewModel.playback.toggleShuffle() },
        onCycleRepeat = { viewModel.playback.cycleRepeatMode() },
        onToggleFavorite = { viewModel.toggleFavorite(it) },
        onOpenEqualizer = onOpenEqualizer,
        onOpenSleepTimer = onOpenSleepTimer,
        onAddToPlaylist = onAddToPlaylist,
        onShowTrackDetails = onShowTrackDetails,
        onOpenArtist = { artistName ->
            val current = playbackState.currentTrack
            val srcId = if (current?.isOnline == true) current.sourceId.ifBlank { "online" } else "local"
            val primaryName = com.example.data.repository.TrackPersistenceMapper.primaryArtistName(artistName)
            onOpenArtist(primaryName, srcId, current?.onlineArtUrl ?: current?.albumArtUri)
        },
        onOpenAlbum = onOpenAlbum,
        onSearchOnlineLyrics = { trk -> viewModel.searchLyricsOnlineNow(trk) },
        onDownloadTrack = { trk -> viewModel.downloadTrack(trk) },
        onSaveLyrics = { trk, raw, offset, src -> viewModel.saveLyrics(trk, raw, offset, src) },
        onUpdateLyricsOffset = { trk, cur, newOff -> viewModel.updateLyricsOffset(trk, cur, newOff) },
        onImportLyricsFile = { trk, uri, cb -> viewModel.importLyricsFromUri(trk, uri, cb) },
        onDeleteLyrics = { trk -> viewModel.deleteLyrics(trk) },
        onChangeTrackCover = { trackId, uri -> viewModel.setCustomTrackCover(trackId, uri) },
        onResetTrackCover = { trackId -> viewModel.removeCustomCover(CustomArtworkManager.TYPE_TRACK, trackId) },
        onJumpToQueueIndex = { viewModel.playback.jumpToQueueIndex(it) },
        onRemoveQueueItem = { viewModel.playback.removeFromQueue(it) },
        onMoveQueueItem = { from, to -> viewModel.playback.moveQueueItem(from, to) },
        onClearQueue = { viewModel.playback.clearQueue() },
        onVolumeChange = { viewModel.playback.setVolume(it) },
        onPlaybackSpeedChange = { viewModel.setPlaybackSpeed(it) },
        onPreservePitchChange = { viewModel.setPreservePitch(it) },
        isWaveContext = isWaveActive,
        onWaveFeedback = { trk, fb -> viewModel.submitWaveFeedback(trk, fb) },
        progressFlow = viewModel.progressState,
    )
}

@Composable
private fun HomeRouteHost(
    viewModel: VybeViewModel,
    onRequestPermission: () -> Unit,
    onOpenFullPlayer: () -> Unit,
    onOpenAlbum: (com.example.domain.model.AlbumGroup) -> Unit,
    onOpenOnlineTab: () -> Unit,
    onOpenArtist: (String, String, String, String?) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onShowDetails: (Track) -> Unit,
    onOpenPlaylist: (Long) -> Unit,
    onCreatePlaylistClick: () -> Unit,
    onOpenAllSongs: () -> Unit,
    onOpenFavorites: () -> Unit,
    onOpenAccount: () -> Unit,
) {
    val hasPermission by viewModel.hasAudioPermission.collectAsStateWithLifecycle()
    val isScanning by viewModel.isScanning.collectAsStateWithLifecycle()
    val isOnlineAvailable by viewModel.isOnlineAvailable.collectAsStateWithLifecycle()
    val allTracks by viewModel.allTracks.collectAsStateWithLifecycle()
    val recentlyPlayed by viewModel.recentlyPlayed.collectAsStateWithLifecycle()
    val personalRecommendations by viewModel.personalRecommendations.collectAsStateWithLifecycle()
    val trendingOnlineTracks by viewModel.trendingOnlineTracks.collectAsStateWithLifecycle()
    val newOnlineAlbums by viewModel.newOnlineAlbums.collectAsStateWithLifecycle()
    val favoriteArtists by viewModel.favoriteArtists.collectAsStateWithLifecycle()
    val moodCollections by viewModel.moodCollections.collectAsStateWithLifecycle()
    val waveState by viewModel.waveState.collectAsStateWithLifecycle()
    val collections by viewModel.libraryCollections.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val activePlayback by remember(viewModel) {
        viewModel.playbackState.map { it.currentTrack to it.isPlaying }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null to false)
    val accountState by viewModel.accountState.collectAsStateWithLifecycle()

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
        currentTrack = activePlayback.first,
        isPlaying = activePlayback.second,
        onRequestPermission = onRequestPermission,
        onRescan = { viewModel.refreshLibrary() },
        onShuffleAll = { viewModel.shuffleAllLibrary() },
        onContinueLast = {
            if (activePlayback.first != null) {
                onOpenFullPlayer()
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
        onOpenAlbum = onOpenAlbum,
        onOpenOnlineAlbum = { album ->
            viewModel.openOnlineAlbum(album)
            onOpenOnlineTab()
        },
        onOpenFavoriteArtist = { fav ->
            onOpenArtist(fav.name, fav.sourceId, fav.sourceArtistId, fav.artworkUrl)
        },
        onToggleFavorite = { trk -> viewModel.toggleFavorite(trk) },
        onPlayNext = { viewModel.playback.playNextInQueue(it) },
        onAddToQueue = { viewModel.playback.addToQueue(it) },
        onAddToPlaylist = onAddToPlaylist,
        onShowDetails = onShowDetails,
        onOpenPlaylist = onOpenPlaylist,
        onCreatePlaylistClick = onCreatePlaylistClick,
        onOpenAllSongs = onOpenAllSongs,
        onOpenFavorites = onOpenFavorites,
        onOpenOnlineTab = onOpenOnlineTab,
        radioStations = viewModel.allRadioStations,
        onPlayRadioStation = { station -> viewModel.playRadioStation(station) },
        accountState = accountState,
        onOpenAccount = onOpenAccount,
    )
}

@Composable
private fun LibraryRouteHost(
    viewModel: VybeViewModel,
    selectedCategory: LibraryCategory,
    onSelectCategory: (LibraryCategory) -> Unit,
    onRequestPermission: () -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onShowDetails: (Track) -> Unit,
    onOpenAlbum: (com.example.domain.model.AlbumGroup) -> Unit,
    onOpenArtist: (com.example.domain.model.ArtistGroup) -> Unit,
    onOpenPlaylist: (Long) -> Unit,
    onCreatePlaylist: () -> Unit,
    onOpenDownloads: () -> Unit,
) {
    val hasPermission by viewModel.hasAudioPermission.collectAsStateWithLifecycle()
    val allTracks by viewModel.allTracks.collectAsStateWithLifecycle()
    val collections by viewModel.libraryCollections.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val sortPrefs by remember(viewModel) {
        viewModel.settings.map { it.sortOption to it.sortAscending }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = viewModel.settings.value.sortOption to viewModel.settings.value.sortAscending)
    val activeDownloadCount by viewModel.activeDownloadCount.collectAsStateWithLifecycle()
    val activeTrackState by remember(viewModel) {
        viewModel.playbackState.map { it.currentTrack?.id to it.isPlaying }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null to false)

    LibraryScreen(
        selectedCategory = selectedCategory,
        onSelectCategory = onSelectCategory,
        hasPermission = hasPermission,
        allTracks = allTracks,
        collections = collections,
        playlists = playlists,
        sortOption = sortPrefs.first,
        sortAscending = sortPrefs.second,
        activeDownloadCount = activeDownloadCount,
        currentTrackId = activeTrackState.first,
        isPlaying = activeTrackState.second,
        onRequestPermission = onRequestPermission,
        onChangeSort = { opt, asc -> viewModel.setSort(opt, asc) },
        onPlayTracks = { list, idx, shuf -> viewModel.playTracks(list, idx, shuf, "Библиотека") },
        onToggleFavorite = { viewModel.toggleFavorite(it) },
        onPlayNext = { viewModel.playback.playNextInQueue(it) },
        onAddToQueue = { viewModel.playback.addToQueue(it) },
        onAddToPlaylist = onAddToPlaylist,
        onShowDetails = onShowDetails,
        onOpenAlbum = onOpenAlbum,
        onOpenArtist = onOpenArtist,
        onOpenPlaylist = onOpenPlaylist,
        onCreatePlaylist = onCreatePlaylist,
        onOpenDownloads = onOpenDownloads,
    )
}

@Composable
private fun OnlineRouteHost(
    viewModel: VybeViewModel,
    onOpenArtist: (String, String, String, String?) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onShowDetails: (Track) -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenDiagnostics: () -> Unit,
) {
    val onlineCatalogQuery by viewModel.onlineCatalogQuery.collectAsStateWithLifecycle()
    val onlineCatalogFilter by viewModel.onlineCatalogFilter.collectAsStateWithLifecycle()
    val trendingOnlineTracks by viewModel.trendingOnlineTracks.collectAsStateWithLifecycle()
    val isTrendingLoading by viewModel.isTrendingLoading.collectAsStateWithLifecycle()
    val trendingError by viewModel.trendingError.collectAsStateWithLifecycle()
    val onlineCatalogResults by viewModel.onlineCatalogResults.collectAsStateWithLifecycle()
    val isOnlineCatalogSearching by viewModel.isOnlineCatalogSearching.collectAsStateWithLifecycle()
    val onlineDrillTitle by viewModel.onlineDrillTitle.collectAsStateWithLifecycle()
    val onlineDrillSubtitle by viewModel.onlineDrillSubtitle.collectAsStateWithLifecycle()
    val onlineDrillTracks by viewModel.onlineDrillTracks.collectAsStateWithLifecycle()
    val isOnlineDrillLoading by viewModel.isOnlineDrillLoading.collectAsStateWithLifecycle()
    val onlineDrillError by viewModel.onlineDrillError.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val activeDownloadCount by viewModel.activeDownloadCount.collectAsStateWithLifecycle()
    val radioStations by viewModel.radioStations.collectAsStateWithLifecycle()
    val selectedRadioCategory by viewModel.selectedRadioCategory.collectAsStateWithLifecycle()
    val activeTrackState by remember(viewModel) {
        viewModel.playbackState.map { it.currentTrack?.id to it.isPlaying }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null to false)
    val activeRadioId by remember(viewModel) {
        viewModel.playbackState.map { st ->
            if (st.currentTrack?.isLive == true) st.currentTrack.sourceTrackId else null
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)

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
        currentTrackId = activeTrackState.first,
        isPlaying = activeTrackState.second,
        radioStations = radioStations,
        selectedRadioCategory = selectedRadioCategory,
        activeRadioStationId = activeRadioId,
        onSelectRadioCategory = { viewModel.selectRadioCategory(it) },
        onPlayRadioStation = { station -> viewModel.playRadioStation(station, selectedRadioCategory) },
        onQueryChange = { viewModel.updateOnlineCatalogQuery(it) },
        onSelectFilter = { viewModel.setOnlineCatalogFilter(it) },
        onRefreshTrending = { viewModel.refreshOnlineTrending() },
        onPlayTracks = { list, idx, ctx -> viewModel.playTracks(list, idx, false, ctx) },
        onOpenAlbum = { viewModel.openOnlineAlbum(it) },
        onOpenArtist = { art ->
            onOpenArtist(art.name, art.sourceType.key, art.id, art.artworkUrl)
        },
        onOpenPlaylist = { viewModel.openOnlinePlaylist(it) },
        onCloseDrillDown = { viewModel.closeOnlineDrillDown() },
        onToggleFavorite = { viewModel.toggleFavorite(it) },
        onPlayNext = { viewModel.playback.playNextInQueue(it) },
        onAddToQueue = { viewModel.playback.addToQueue(it) },
        onAddToPlaylist = onAddToPlaylist,
        onShowDetails = onShowDetails,
        onDownloadTrack = { viewModel.downloadTrack(it) },
        onOpenDownloads = onOpenDownloads,
        onOpenDiagnostics = onOpenDiagnostics,
    )
}

@Composable
private fun DownloadsRouteHost(
    viewModel: VybeViewModel,
    onBack: () -> Unit,
) {
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val allTracks by viewModel.allTracks.collectAsStateWithLifecycle()

    DownloadsScreen(
        downloads = downloads,
        onBack = onBack,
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

@Composable
private fun SearchRouteHost(
    viewModel: VybeViewModel,
    onOpenAlbum: (com.example.domain.model.AlbumGroup) -> Unit,
    onOpenArtist: (String, String, String, String?) -> Unit,
    onOpenPlaylist: (com.example.domain.model.PlaylistWithTracks) -> Unit,
    onOpenOnlineTab: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onShowDetails: (Track) -> Unit,
) {
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val searchScope by viewModel.searchScope.collectAsStateWithLifecycle()
    val searchResults by viewModel.searchResults.collectAsStateWithLifecycle()
    val searchOnlineResults by viewModel.searchOnlineResults.collectAsStateWithLifecycle()
    val isSearchOnlineLoading by viewModel.isSearchOnlineLoading.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val searchHistory by viewModel.searchHistory.collectAsStateWithLifecycle()
    val activeTrackState by remember(viewModel) {
        viewModel.playbackState.map { it.currentTrack?.id to it.isPlaying }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null to false)

    SearchScreen(
        query = searchQuery,
        searchScope = searchScope,
        results = searchResults,
        onlineResults = searchOnlineResults,
        isOnlineSearching = isSearchOnlineLoading,
        downloads = downloads,
        searchHistory = searchHistory,
        currentTrackId = activeTrackState.first,
        isPlaying = activeTrackState.second,
        onQueryChange = { viewModel.updateSearchQuery(it) },
        onSelectScope = { viewModel.setSearchScope(it) },
        onCommitQuery = { viewModel.commitSearchQuery(it) },
        onDeleteHistoryItem = { viewModel.deleteSearchQuery(it) },
        onClearHistory = { viewModel.clearSearchHistory() },
        onPlayTracks = { list, idx, ctx -> viewModel.playTracks(list, idx, false, ctx) },
        onPlayAlbum = onOpenAlbum,
        onPlayArtist = { art ->
            onOpenArtist(art.name, "local", "", art.sampleTrack.customArtPath ?: art.sampleTrack.albumArtUri)
        },
        onOpenPlaylist = onOpenPlaylist,
        onOpenOnlineAlbum = { alb ->
            viewModel.openOnlineAlbum(alb)
            onOpenOnlineTab()
        },
        onOpenOnlineArtist = { art ->
            onOpenArtist(art.name, art.sourceType.key, art.id, art.artworkUrl)
        },
        onOpenOnlinePlaylist = { pl ->
            viewModel.openOnlinePlaylist(pl)
            onOpenOnlineTab()
        },
        onOpenOnlineDiagnostics = onOpenDiagnostics,
        onToggleFavorite = { viewModel.toggleFavorite(it) },
        onPlayNext = { viewModel.playback.playNextInQueue(it) },
        onAddToQueue = { viewModel.playback.addToQueue(it) },
        onAddToPlaylist = onAddToPlaylist,
        onShowDetails = onShowDetails,
        onDownloadTrack = { viewModel.downloadTrack(it) },
    )
}

@Composable
private fun SettingsRouteHost(
    viewModel: VybeViewModel,
    onOpenEqualizer: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onOpenDiagnostics: () -> Unit,
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val folders by remember(viewModel) {
        viewModel.libraryCollections.map { it.folders }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    val cacheSizeBytes by viewModel.artworkCacheSizeBytes.collectAsStateWithLifecycle()
    val diagnosticCount by remember(viewModel) {
        viewModel.diagnosticLogs.map { it.size }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = 0)
    val sleepTimerRemainingMs by remember(viewModel) {
        viewModel.progressState.map { it.sleepTimerRemainingMs }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)
    val accountState by viewModel.accountState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    SettingsScreen(
        settings = settings,
        folders = folders,
        sleepTimerRemainingMs = sleepTimerRemainingMs,
        artworkCacheSizeBytes = cacheSizeBytes,
        onSetThemeMode = { viewModel.setThemeMode(it) },
        onSetAccentPreset = { viewModel.setAccentPreset(it) },
        onSetAnimationsEnabled = { viewModel.setAnimationsEnabled(it) },
        onSetEndOfQueueAction = { viewModel.setEndOfQueueAction(it) },
        onSetShuffleDefault = { viewModel.setDefaultShuffle(it) },
        onSetRepeatMode = { viewModel.setDefaultRepeatMode(it) },
        onSetAutoPlayNext = { viewModel.setAutoPlayNext(it) },
        onSetAutoSearchLyrics = { viewModel.setAutoSearchLyrics(it) },
        onOpenEqualizer = onOpenEqualizer,
        onSetHideShortTracks = { viewModel.setHideShortTracks(it) },
        onSetMinDurationSec = { viewModel.setMinDurationSec(it) },
        onExcludeFolder = { viewModel.excludeFolder(it) },
        onRemoveExcludedFolder = { viewModel.removeExcludedFolder(it) },
        onAddSafFolder = { viewModel.addSafFolder(it) },
        onRemoveSafFolder = { viewModel.removeSafFolder(it) },
        onRescanLibrary = { viewModel.refreshLibrary() },
        onOpenSleepTimer = onOpenSleepTimer,
        onClearArtworkCache = { viewModel.clearArtworkCache() },
        onClearPlaybackHistory = { viewModel.clearPlaybackHistory() },
        diagnosticEntryCount = diagnosticCount,
        onOpenDiagnostics = onOpenDiagnostics,
        onSetPlaybackSpeed = { viewModel.setPlaybackSpeed(it) },
        onSetPreservePitch = { viewModel.setPreservePitch(it) },
        accountState = accountState,
        onAccountSignInClick = { viewModel.signInWithGoogle(context) },
        onAccountSyncClick = { viewModel.syncCloudNow() },
        onAccountSignOutClick = { viewModel.signOut(context) },
        progressFlow = viewModel.progressState,
    )
}

@Composable
private fun PlaylistDetailRouteHost(
    viewModel: VybeViewModel,
    playlistId: Long,
    onBack: () -> Unit,
    onAddToOtherPlaylist: (Track) -> Unit,
    onShowDetails: (Track) -> Unit,
) {
    val playlist by remember(viewModel, playlistId) {
        viewModel.playlists.map { list -> list.firstOrNull { it.id == playlistId } }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)
    val allTracks by viewModel.allTracks.collectAsStateWithLifecycle()
    val activeTrackState by remember(viewModel) {
        viewModel.playbackState.map { it.currentTrack?.id to it.isPlaying }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null to false)

    val pl = playlist
    if (pl != null) {
        PlaylistDetailScreen(
            playlist = pl,
            allTracks = allTracks,
            currentTrackId = activeTrackState.first,
            isPlaying = activeTrackState.second,
            onBack = onBack,
            onPlayAll = { shuffle ->
                if (pl.tracks.isNotEmpty()) {
                    val start = if (shuffle) pl.tracks.indices.random() else 0
                    viewModel.playTracks(pl.tracks, start, shuffle, "Плейлист • ${pl.name}")
                }
            },
            onPlayTrackAt = { idx ->
                viewModel.playTracks(pl.tracks, idx, false, "Плейлист • ${pl.name}")
            },
            onRenamePlaylist = { newName -> viewModel.renamePlaylist(pl.id, newName) },
            onDeletePlaylist = { viewModel.deletePlaylist(pl.id) },
            onChangePlaylistCover = { uri -> viewModel.setCustomPlaylistCover(pl.id, uri) },
            onResetPlaylistCover = {
                viewModel.removeCustomCover(CustomArtworkManager.TYPE_PLAYLIST, pl.id)
            },
            onAddTrackToPlaylist = { trackId -> viewModel.addTrackToPlaylist(pl.id, trackId) },
            onRemoveTrackFromPlaylist = { trackId -> viewModel.removeTrackFromPlaylist(pl.id, trackId) },
            onMoveTrack = { from, to -> viewModel.moveTrackInPlaylist(pl.id, from, to) },
            onToggleFavorite = { viewModel.toggleFavorite(it) },
            onPlayNext = { viewModel.playback.playNextInQueue(it) },
            onAddToQueue = { viewModel.playback.addToQueue(it) },
            onAddToOtherPlaylist = onAddToOtherPlaylist,
            onShowDetails = onShowDetails,
        )
    }
}

@Composable
private fun AlbumDetailRouteHost(
    viewModel: VybeViewModel,
    albumId: Long,
    onBack: () -> Unit,
    onOpenArtist: (String) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onShowDetails: (Track) -> Unit,
) {
    val album by remember(viewModel, albumId) {
        viewModel.libraryCollections.map { col -> col.albums.firstOrNull { it.id == albumId } }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)
    val activeTrackState by remember(viewModel) {
        viewModel.playbackState.map { it.currentTrack?.id to it.isPlaying }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null to false)

    val alb = album
    if (alb != null) {
        AlbumDetailScreen(
            album = alb,
            currentTrackId = activeTrackState.first,
            isPlaying = activeTrackState.second,
            onBack = onBack,
            onOpenArtist = onOpenArtist,
            onPlayTracks = { list, idx, shuf, ctx -> viewModel.playTracks(list, idx, shuf, ctx) },
            onChangeAlbumCover = { albId, uri -> viewModel.setCustomAlbumCover(albId, uri) },
            onResetAlbumCover = { albId -> viewModel.removeCustomCover(CustomArtworkManager.TYPE_ALBUM, albId) },
            onToggleFavorite = { viewModel.toggleFavorite(it) },
            onPlayNext = { viewModel.playback.playNextInQueue(it) },
            onAddToQueue = { viewModel.playback.addToQueue(it) },
            onAddToPlaylist = onAddToPlaylist,
            onShowDetails = onShowDetails,
        )
    }
}

@Composable
private fun ArtistProfileRouteHost(
    viewModel: VybeViewModel,
    route: ArtistProfileRoute,
    onBack: () -> Unit,
    onOpenLocalAlbum: (com.example.domain.model.AlbumGroup) -> Unit,
    onOpenOnlineTab: () -> Unit,
    onOpenArtist: (String, String, String, String?) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onShowDetails: (Track) -> Unit,
) {
    val artistProfileState by viewModel.artistProfileState.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val activeTrackState by remember(viewModel) {
        viewModel.playbackState.map { it.currentTrack?.id to it.isPlaying }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null to false)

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
        currentTrackId = activeTrackState.first,
        isPlaying = activeTrackState.second,
        onBack = onBack,
        onRetry = { viewModel.retryArtistProfile() },
        onToggleFollow = { profile -> viewModel.toggleFollowArtist(profile) },
        onPlayTracks = { list, idx, shuf, ctx -> viewModel.playTracks(list, idx, shuf, ctx) },
        onOpenLocalAlbum = onOpenLocalAlbum,
        onOpenOnlineAlbum = { alb ->
            viewModel.openOnlineAlbum(alb)
            onOpenOnlineTab()
        },
        onOpenOnlineArtist = { art ->
            onOpenArtist(art.name, art.sourceType.key, art.id, art.artworkUrl)
        },
        onOpenLocalArtist = { art ->
            onOpenArtist(art.name, "local", "", art.sampleTrack.customArtPath ?: art.sampleTrack.albumArtUri)
        },
        onToggleFavorite = { trk -> viewModel.toggleFavorite(trk) },
        onPlayNext = { viewModel.playback.playNextInQueue(it) },
        onAddToQueue = { viewModel.playback.addToQueue(it) },
        onAddToPlaylist = onAddToPlaylist,
        onShowDetails = onShowDetails,
        onDownloadTrack = { viewModel.downloadTrack(it) },
    )
}

@Composable
private fun ArtistDetailRouteHost(
    viewModel: VybeViewModel,
    artistName: String,
    onBack: () -> Unit,
    onOpenAlbum: (com.example.domain.model.AlbumGroup) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onShowDetails: (Track) -> Unit,
) {
    val collections by viewModel.libraryCollections.collectAsStateWithLifecycle()
    val activeTrackState by remember(viewModel) {
        viewModel.playbackState.map { it.currentTrack?.id to it.isPlaying }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null to false)

    val artist = remember(collections.artists, artistName) {
        collections.artists.firstOrNull { it.name.equals(artistName, ignoreCase = true) }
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
            currentTrackId = activeTrackState.first,
            isPlaying = activeTrackState.second,
            onBack = onBack,
            onOpenAlbum = onOpenAlbum,
            onPlayTracks = { list, idx, shuf, ctx -> viewModel.playTracks(list, idx, shuf, ctx) },
            onToggleFavorite = { viewModel.toggleFavorite(it) },
            onPlayNext = { viewModel.playback.playNextInQueue(it) },
            onAddToQueue = { viewModel.playback.addToQueue(it) },
            onAddToPlaylist = onAddToPlaylist,
            onShowDetails = onShowDetails,
        )
    }
}

@Composable
private fun EqualizerRouteHost(
    viewModel: VybeViewModel,
    onBack: () -> Unit,
) {
    val audioEffectsState by viewModel.audioEffectsState.collectAsStateWithLifecycle()
    val hasActiveTrack by remember(viewModel) {
        viewModel.playbackState.map { it.currentTrack != null }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)

    EqualizerScreen(
        state = audioEffectsState,
        hasActiveTrack = hasActiveTrack,
        onBack = onBack,
        onToggleEnabled = { viewModel.setEqEnabled(it) },
        onSelectPreset = { viewModel.applyEqPreset(it) },
        onBandLevelChange = { idx, level -> viewModel.setEqBandLevel(idx, level) },
        onBassBoostChange = { viewModel.setBassBoost(it) },
        onVirtualizerChange = { viewModel.setVirtualizer(it) },
    )
}
