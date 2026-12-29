package com.example.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import coil.annotation.ExperimentalCoilApi
import coil.imageLoader
import com.example.VybeApplication
import com.example.data.cloud.GoogleAuthHelper
import com.example.data.cloud.GoogleSignInOutcome
import com.example.data.cloud.userFacingFirestoreError
import com.example.data.online.DiagnosticLogEntry
import com.example.data.online.DownloadEnqueueResult
import com.example.data.online.OnlineDiagnosticsLogger
import com.example.data.prefs.UserSettings
import com.example.data.repository.CustomArtworkManager
import com.example.domain.model.AccentPreset
import com.example.domain.model.AlbumGroup
import com.example.domain.model.ArtistGroup
import com.example.domain.model.ArtistProfileData
import com.example.domain.model.AudioEffectsState
import com.example.domain.model.DownloadRecord
import com.example.domain.model.DownloadStatus
import com.example.domain.model.EndOfQueueAction
import com.example.domain.model.EqualizerPreset
import com.example.domain.model.FavoriteArtistItem
import com.example.domain.model.FolderGroup
import com.example.domain.model.GenreGroup
import com.example.domain.model.LocalMix
import com.example.domain.model.LyricsSource
import com.example.domain.model.MoodCollection
import com.example.domain.model.OnlineAlbumItem
import com.example.domain.model.OnlineArtistItem
import com.example.domain.model.OnlineCatalogFilter
import com.example.domain.model.OnlineErrorType
import com.example.domain.model.OnlinePlaylistItem
import com.example.domain.model.OnlineSearchResult
import com.example.domain.model.OnlineSourceType
import com.example.domain.model.PlaybackProgressState
import com.example.domain.model.PlaybackUiState
import com.example.domain.model.PlaylistWithTracks
import com.example.data.radio.RadioCatalog
import com.example.domain.model.RadioCategory
import com.example.domain.model.RadioStation
import com.example.domain.model.RepeatModeOption
import com.example.domain.model.SearchScope
import com.example.domain.model.SortOption
import com.example.domain.model.ThemeMode
import com.example.domain.model.Track
import com.example.domain.model.TrackLyrics
import com.example.domain.model.WaveFeedbackType
import com.example.domain.model.WaveMood
import com.example.domain.model.WaveUiState
import com.example.data.repository.TrackPersistenceMapper
import com.example.ui.account.AccountUiState
import com.example.ui.artist.ArtistProfileUiState
import com.example.util.DeviceProfile
import com.example.util.VybeImageLoaderFactory
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
data class SearchResults(
    val tracks: List<Track> = emptyList(),
    val albums: List<AlbumGroup> = emptyList(),
    val artists: List<ArtistGroup> = emptyList(),
    val playlists: List<PlaylistWithTracks> = emptyList(),
)

@Immutable
data class LibraryCollections(
    val albums: List<AlbumGroup> = emptyList(),
    val newAlbums: List<AlbumGroup> = emptyList(),
    val artists: List<ArtistGroup> = emptyList(),
    val favoriteArtists: List<ArtistGroup> = emptyList(),
    val folders: List<FolderGroup> = emptyList(),
    val genres: List<GenreGroup> = emptyList(),
    val favorites: List<Track> = emptyList(),
    val recentlyAdded: List<Track> = emptyList(),
    val mostPlayed: List<Track> = emptyList(),
    val localMixes: List<LocalMix> = emptyList(),
)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class VybeViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as VybeApplication
    private val repository = app.musicRepository
    private val onlineRepository = app.onlineMusicRepository
    private val myWaveEngine = app.myWaveEngine
    private val downloadManager = app.downloadManager
    private val lyricsRepository = app.lyricsRepository
    private val customArtworkManager = app.customArtworkManager
    private val preferences = app.preferences
    private val cloudRepository = app.cloudRepository
    val playback = app.playbackController
    val audioEffects = app.audioEffectManager
    val isLowRamDevice: Boolean = DeviceProfile.isLowRam(application)
    val isTvDevice: Boolean = DeviceProfile.isTelevision(application)

    private val _accountState = MutableStateFlow(AccountUiState())
    val accountState: StateFlow<AccountUiState> = _accountState.asStateFlow()
    private var authStateListener: FirebaseAuth.AuthStateListener? = null
    private var cloudSyncJob: Job? = null
    private var lastSyncedRecentTrackKey: String? = null

    private val _hasAudioPermission = MutableStateFlow(repository.hasAudioPermission())
    val hasAudioPermission: StateFlow<Boolean> = _hasAudioPermission

    private val _isOnlineAvailable = MutableStateFlow(onlineRepository.isOnlineAvailable)
    val isOnlineAvailable: StateFlow<Boolean> = _isOnlineAvailable.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery

    private val _searchScope = MutableStateFlow(SearchScope.ALL)
    val searchScope: StateFlow<SearchScope> = _searchScope.asStateFlow()

    private val _onlineCatalogQuery = MutableStateFlow("")
    val onlineCatalogQuery: StateFlow<String> = _onlineCatalogQuery.asStateFlow()

    private val _onlineCatalogFilter = MutableStateFlow(OnlineCatalogFilter.ALL)
    val onlineCatalogFilter: StateFlow<OnlineCatalogFilter> = _onlineCatalogFilter.asStateFlow()

    private val _selectedRadioCategory = MutableStateFlow(RadioCategory.ALL)
    val selectedRadioCategory: StateFlow<RadioCategory> = _selectedRadioCategory.asStateFlow()

    val radioStations: StateFlow<List<RadioStation>> = _selectedRadioCategory
        .map { category -> RadioCatalog.filterByCategory(category) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), RadioCatalog.stations)

    val allRadioStations: List<RadioStation> = RadioCatalog.stations

    private val _rawOnlineCatalogResults = MutableStateFlow(OnlineSearchResult())
    private val _isOnlineCatalogSearching = MutableStateFlow(false)
    val isOnlineCatalogSearching: StateFlow<Boolean> = _isOnlineCatalogSearching.asStateFlow()

    private val _rawSearchOnlineResults = MutableStateFlow(OnlineSearchResult())
    private val _isSearchOnlineLoading = MutableStateFlow(false)
    val isSearchOnlineLoading: StateFlow<Boolean> = _isSearchOnlineLoading.asStateFlow()

    private val _onlineDrillTitle = MutableStateFlow<String?>(null)
    val onlineDrillTitle: StateFlow<String?> = _onlineDrillTitle.asStateFlow()

    private val _onlineDrillSubtitle = MutableStateFlow<String?>(null)
    val onlineDrillSubtitle: StateFlow<String?> = _onlineDrillSubtitle.asStateFlow()

    private val _rawOnlineDrillTracks = MutableStateFlow<List<Track>>(emptyList())
    private val _isOnlineDrillLoading = MutableStateFlow(false)
    val isOnlineDrillLoading: StateFlow<Boolean> = _isOnlineDrillLoading.asStateFlow()

    private val _onlineDrillError = MutableStateFlow<OnlineErrorType?>(null)
    val onlineDrillError: StateFlow<OnlineErrorType?> = _onlineDrillError.asStateFlow()

    val diagnosticLogs: StateFlow<List<DiagnosticLogEntry>> = OnlineDiagnosticsLogger.entries

    val waveState: StateFlow<WaveUiState> = myWaveEngine.waveState

    val personalRecommendations: StateFlow<List<Track>> = myWaveEngine.personalRecommendationsFlow
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList(),
        )

    val moodCollections: StateFlow<List<MoodCollection>> = myWaveEngine.moodCollectionsFlow
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList(),
        )

    private val _newOnlineAlbums = MutableStateFlow<List<OnlineAlbumItem>>(emptyList())
    val newOnlineAlbums: StateFlow<List<OnlineAlbumItem>> = _newOnlineAlbums.asStateFlow()

    private val _rawArtistProfileState = MutableStateFlow<ArtistProfileUiState>(ArtistProfileUiState.Idle)
    private var lastArtistRequest: Triple<String, String, Pair<String, String?>>? = null
    private var artistProfileJob: Job? = null

    val artistProfileState: StateFlow<ArtistProfileUiState> = combine(
        _rawArtistProfileState,
        repository.allArtistStatsFlow,
        repository.trackStatsMapFlow,
        repository.completedDownloadsByUrlFlow,
    ) { rawState, artistStats, trackStats, downloadsByUrl ->
        if (rawState !is ArtistProfileUiState.Ready) {
            rawState
        } else {
            val profile = rawState.profile
            val followed = artistStats.firstOrNull { it.artistKey == profile.artistKey }?.isFavorite
                ?: profile.isFollowed
            fun enrichTrack(t: Track): Track {
                val st = trackStats[t.id]
                val dl = t.downloadUrl?.let { downloadsByUrl[it] } ?: t.streamUrl?.let { downloadsByUrl[it] }
                val offlineUri = dl?.let {
                    TrackPersistenceMapper.resolveVerifiedOfflineUri(
                        TrackPersistenceMapper.toSavedEntity(t),
                        it,
                    )
                } ?: t.localOfflineUri
                return t.copy(
                    isFavorite = st?.isFavorite ?: t.isFavorite,
                    playCount = st?.playCount ?: t.playCount,
                    localOfflineUri = offlineUri,
                )
            }
            ArtistProfileUiState.Ready(
                profile.copy(
                    isFollowed = followed,
                    topTracks = profile.topTracks.map(::enrichTrack),
                    allTracks = profile.allTracks.map(::enrichTrack),
                ),
            )
        }
    }.flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ArtistProfileUiState.Idle)

    val onlineCatalogResults: StateFlow<OnlineSearchResult> = combine(
        _rawOnlineCatalogResults,
        onlineRepository.favoriteIdsFlow,
    ) { res, favIds ->
        res.copy(tracks = res.tracks.map { t -> t.copy(isFavorite = t.id in favIds) })
    }.flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), OnlineSearchResult())

    val searchOnlineResults: StateFlow<OnlineSearchResult> = combine(
        _rawSearchOnlineResults,
        onlineRepository.favoriteIdsFlow,
    ) { res, favIds ->
        res.copy(tracks = res.tracks.map { t -> t.copy(isFavorite = t.id in favIds) })
    }.flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), OnlineSearchResult())

    val onlineDrillTracks: StateFlow<List<Track>> = combine(
        _rawOnlineDrillTracks,
        onlineRepository.favoriteIdsFlow,
    ) { tracks, favIds ->
        tracks.map { t -> t.copy(isFavorite = t.id in favIds) }
    }.flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _isLyricsSearching = MutableStateFlow(false)
    val isLyricsSearching: StateFlow<Boolean> = _isLyricsSearching.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _artworkCacheSizeBytes = MutableStateFlow(
        VybeImageLoaderFactory.getArtworkCacheSizeBytes(application),
    )
    val artworkCacheSizeBytes: StateFlow<Long> = _artworkCacheSizeBytes

    val isScanning: StateFlow<Boolean> = repository.isScanning
    val hasScannedOnce: StateFlow<Boolean> = repository.hasScannedOnce

    val trendingOnlineTracks: StateFlow<List<Track>> = onlineRepository.trendingTracksFlow
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList(),
        )
    val isTrendingLoading: StateFlow<Boolean> = onlineRepository.isTrendingLoading
    val trendingError: StateFlow<String?> = onlineRepository.trendingError

    val downloads: StateFlow<List<DownloadRecord>> = downloadManager.downloadsFlow
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList(),
        )
    val activeDownloadCount: StateFlow<Int> = downloads
        .map { list -> list.count { it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.DOWNLOADING } }
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = 0,
        )

    val settings: StateFlow<UserSettings> = repository.settingsFlow
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = UserSettings(),
        )

    val allTracks: StateFlow<List<Track>> = repository.allTracksFlow
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList(),
        )

    val recentlyPlayed: StateFlow<List<Track>> = repository.recentHistoryTracksFlow
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList(),
        )

    val playlists: StateFlow<List<PlaylistWithTracks>> = repository.playlistsFlow
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList(),
        )

    val searchHistory: StateFlow<List<String>> = repository.searchHistoryFlow
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList(),
        )

    val playbackState: StateFlow<PlaybackUiState> = playback.uiState
    val progressState: StateFlow<PlaybackProgressState> = playback.progressState
    val audioEffectsState: StateFlow<AudioEffectsState> = audioEffects.state

    val activeLyrics: StateFlow<TrackLyrics?> = playbackState
        .map { it.currentTrack }
        .distinctUntilChangedBy { it?.let { t -> "${t.sourceId}:${t.id}" } }
        .flatMapLatest { track -> lyricsRepository.observeLyricsForTrack(track) }
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = null,
        )

    val libraryCollections: StateFlow<LibraryCollections> = combine(
        allTracks,
        customArtworkManager.observeAllCustomArtwork(),
    ) { tracks, customArts ->
        val albumCustomMap = customArts
            .filter { it.targetType == CustomArtworkManager.TYPE_ALBUM }
            .associate { it.targetId to it.imagePath }
        buildCollections(tracks, albumCustomMap)
    }.flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = LibraryCollections(),
        )

    val favoriteArtists: StateFlow<List<FavoriteArtistItem>> = combine(
        repository.allArtistStatsFlow,
        libraryCollections,
        repository.savedTracksFlow,
    ) { storedStats, collections, savedTracks ->
        val merged = LinkedHashMap<String, FavoriteArtistItem>()
        val localByKey = collections.artists.associateBy { TrackPersistenceMapper.artistKey(it.name) }
        val savedByKey = savedTracks.groupBy {
            TrackPersistenceMapper.artistKey(TrackPersistenceMapper.primaryArtistName(it.artist))
        }

        storedStats.forEach { item ->
            val local = localByKey[item.artistKey]
            val savedSample = savedByKey[item.artistKey]?.firstOrNull()
            merged[item.artistKey] = item.copy(
                artworkUrl = item.artworkUrl ?: local?.sampleTrack?.albumArtUri ?: savedSample?.onlineArtUrl,
                trackCount = maxOf(item.trackCount, local?.tracks?.size ?: savedByKey[item.artistKey]?.size ?: 0),
                sampleTrack = local?.sampleTrack ?: savedSample,
            )
        }

        collections.favoriteArtists.forEach { local ->
            val key = TrackPersistenceMapper.artistKey(local.name)
            val existing = merged[key]
            if (existing == null) {
                merged[key] = FavoriteArtistItem(
                    artistKey = key,
                    name = local.name,
                    sourceId = "local",
                    sourceArtistId = "",
                    artworkUrl = local.sampleTrack.customArtPath ?: local.sampleTrack.albumArtUri,
                    isFavorite = local.tracks.any { it.isFavorite },
                    playCount = local.tracks.sumOf { it.playCount },
                    trackCount = local.tracks.size,
                    sampleTrack = local.sampleTrack,
                )
            } else {
                merged[key] = existing.copy(
                    trackCount = maxOf(existing.trackCount, local.tracks.size),
                    sampleTrack = existing.sampleTrack ?: local.sampleTrack,
                )
            }
        }

        merged.values
            .sortedWith(
                compareByDescending<FavoriteArtistItem> { it.isFavorite }
                    .thenByDescending { it.playCount }
                    .thenByDescending { it.trackCount },
            )
            .take(16)
    }.flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList(),
        )

    val searchResults: StateFlow<SearchResults> = combine(
        _searchQuery,
        allTracks,
        libraryCollections,
        playlists,
    ) { query, tracks, collections, allPlaylists ->
        val q = query.trim()
        if (q.isEmpty()) {
            SearchResults()
        } else {
            SearchResults(
                tracks = tracks.filter {
                    it.title.contains(q, ignoreCase = true) ||
                        it.artist.contains(q, ignoreCase = true) ||
                        it.album.contains(q, ignoreCase = true)
                },
                albums = collections.albums.filter {
                    it.title.contains(q, ignoreCase = true) ||
                        it.artist.contains(q, ignoreCase = true)
                },
                artists = collections.artists.filter {
                    it.name.contains(q, ignoreCase = true)
                },
                playlists = allPlaylists.filter {
                    it.name.contains(q, ignoreCase = true)
                },
            )
        }
    }.flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = SearchResults(),
        )

    init {
        viewModelScope.launch {
            repository.ensureSystemFavoritesPlaylist()
            if (repository.hasAudioPermission()) {
                repository.scanLibrary()
            }
        }
        viewModelScope.launch {
            _isOnlineAvailable.value = onlineRepository.isOnlineAvailable
            onlineRepository.loadTrending()
            if (onlineRepository.isOnlineAvailable) {
                if (isLowRamDevice) {
                    delay(450L)
                }
                val seedQueries = listOf("top album", "synthwave", "new release")
                _newOnlineAlbums.value = runCatching {
                    onlineRepository.searchAlbumsForDiscovery(
                        queries = seedQueries,
                        limit = if (isLowRamDevice) 6 else 10,
                    )
                }.getOrDefault(emptyList())
            }
        }
        viewModelScope.launch {
            playbackState
                .map { it.contextTitle }
                .collectLatest { ctx ->
                    myWaveEngine.setWaveActive(ctx.startsWith("Моя волна"))
                }
        }
        initFirebaseAuthListener()
        // VYBE Smart Lyrics: automatic online lyrics lookup when current track changes
        viewModelScope.launch {
            playbackState
                .map { it.currentTrack }
                .distinctUntilChangedBy { it?.let { t -> "${t.sourceId}:${t.id}" } }
                .collectLatest { track ->
                    if (track != null) {
                        val currentSettings = preferences.settingsFlow.first()
                        lyricsRepository.autoFetchOnlineLyricsIfNeeded(
                            track = track,
                            autoSearchEnabled = currentSettings.autoSearchLyrics,
                        )
                        mirrorRecentTrackToCloud(track)
                    }
                }
        }
        // Debounced cancellable online search for Unified Search Screen
        viewModelScope.launch {
            combine(_searchQuery, _searchScope) { q, scope -> q.trim() to scope }
                .debounce(350L)
                .collectLatest { (q, scope) ->
                    if (q.isEmpty() || scope == SearchScope.LOCAL) {
                        _rawSearchOnlineResults.value = OnlineSearchResult()
                        _isSearchOnlineLoading.value = false
                    } else {
                        _isSearchOnlineLoading.value = true
                        try {
                            _rawSearchOnlineResults.value = onlineRepository.searchCatalog(q)
                        } finally {
                            _isSearchOnlineLoading.value = false
                        }
                    }
                }
        }
        // Debounced cancellable search for Online Catalog Screen
        viewModelScope.launch {
            _onlineCatalogQuery
                .map { it.trim() }
                .debounce(350L)
                .collectLatest { q ->
                    if (q.isEmpty()) {
                        _rawOnlineCatalogResults.value = OnlineSearchResult()
                        _isOnlineCatalogSearching.value = false
                    } else {
                        _isOnlineCatalogSearching.value = true
                        try {
                            _rawOnlineCatalogResults.value = onlineRepository.searchCatalog(q)
                        } finally {
                            _isOnlineCatalogSearching.value = false
                        }
                    }
                }
        }
    }

    fun onPermissionUpdated() {
        val granted = repository.hasAudioPermission()
        _hasAudioPermission.value = granted
        _isOnlineAvailable.value = onlineRepository.isOnlineAvailable
        if (granted) {
            refreshLibrary()
        }
    }

    fun refreshConnectivity() {
        _isOnlineAvailable.value = onlineRepository.isOnlineAvailable
    }

    fun refreshLibrary() {
        viewModelScope.launch {
            _hasAudioPermission.value = repository.hasAudioPermission()
            _isOnlineAvailable.value = onlineRepository.isOnlineAvailable
            repository.scanLibrary()
            _artworkCacheSizeBytes.value = VybeImageLoaderFactory.getArtworkCacheSizeBytes(app)
        }
    }

    fun refreshOnlineTrending() {
        viewModelScope.launch {
            _isOnlineAvailable.value = onlineRepository.isOnlineAvailable
            onlineRepository.loadTrending(forceRefresh = true)
            if (onlineRepository.isOnlineAvailable) {
                val queries = favoriteArtists.value.take(2).map { it.name }.ifEmpty {
                    listOf("top album", "synthwave")
                }
                _newOnlineAlbums.value = runCatching {
                    onlineRepository.searchAlbumsForDiscovery(queries, limit = 10)
                }.getOrDefault(_newOnlineAlbums.value)
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setSearchScope(scope: SearchScope) {
        _searchScope.value = scope
    }

    fun updateOnlineCatalogQuery(query: String) {
        _onlineCatalogQuery.value = query
        if (query.isBlank()) {
            _onlineDrillTitle.value = null
            _rawOnlineDrillTracks.value = emptyList()
        }
    }

    fun setOnlineCatalogFilter(filter: OnlineCatalogFilter) {
        _onlineCatalogFilter.value = filter
    }

    fun openOnlineAlbum(album: OnlineAlbumItem) {
        viewModelScope.launch {
            _onlineDrillTitle.value = album.title
            _onlineDrillSubtitle.value = "Альбом • ${album.artist} • ${album.sourceName}"
            _rawOnlineDrillTracks.value = emptyList()
            _onlineDrillError.value = null
            _isOnlineDrillLoading.value = true
            try {
                val tracks = onlineRepository.fetchAlbumTracks(album)
                _rawOnlineDrillTracks.value = tracks
                if (tracks.isEmpty()) {
                    _onlineDrillError.value = OnlineErrorType.FULL_VERSION_UNAVAILABLE
                }
            } finally {
                _isOnlineDrillLoading.value = false
            }
        }
    }

    fun openOnlineArtist(artist: OnlineArtistItem) {
        viewModelScope.launch {
            _onlineDrillTitle.value = artist.name
            _onlineDrillSubtitle.value = "Исполнитель • Онлайн"
            _rawOnlineDrillTracks.value = emptyList()
            _onlineDrillError.value = null
            _isOnlineDrillLoading.value = true
            try {
                val tracks = onlineRepository.fetchArtistTracks(artist)
                _rawOnlineDrillTracks.value = tracks
                if (tracks.isEmpty()) {
                    _onlineDrillError.value = OnlineErrorType.FULL_VERSION_UNAVAILABLE
                }
            } finally {
                _isOnlineDrillLoading.value = false
            }
        }
    }

    fun openOnlinePlaylist(playlist: OnlinePlaylistItem) {
        viewModelScope.launch {
            _onlineDrillTitle.value = playlist.title
            _onlineDrillSubtitle.value = "Плейлист • ${playlist.creator} • ${playlist.sourceName}"
            _rawOnlineDrillTracks.value = emptyList()
            _onlineDrillError.value = null
            _isOnlineDrillLoading.value = true
            try {
                val tracks = onlineRepository.fetchPlaylistTracks(playlist)
                _rawOnlineDrillTracks.value = tracks
                if (tracks.isEmpty()) {
                    _onlineDrillError.value = OnlineErrorType.FULL_VERSION_UNAVAILABLE
                }
            } finally {
                _isOnlineDrillLoading.value = false
            }
        }
    }

    fun closeOnlineDrillDown() {
        _onlineDrillTitle.value = null
        _onlineDrillSubtitle.value = null
        _onlineDrillError.value = null
        _rawOnlineDrillTracks.value = emptyList()
    }

    fun formatDiagnosticsReport(): String = OnlineDiagnosticsLogger.formatReport()

    fun clearDiagnostics() {
        OnlineDiagnosticsLogger.clear()
        _statusMessage.value = "Журнал диагностики очищен"
    }

    fun notifyDiagnosticsCopied() {
        _statusMessage.value = "Диагностический отчёт скопирован"
    }

    fun downloadTrack(track: Track) {
        viewModelScope.launch {
            when (val res = downloadManager.enqueueDownload(track)) {
                is DownloadEnqueueResult.Started -> {
                    _statusMessage.value = "Загрузка начата: ${track.title}"
                }
                is DownloadEnqueueResult.AlreadyExists -> {
                    _statusMessage.value = res.message
                }
                is DownloadEnqueueResult.NotPermitted -> {
                    _statusMessage.value = res.message
                }
            }
        }
    }

    fun cancelDownload(downloadId: Long) = downloadManager.cancelDownload(downloadId)
    fun retryDownload(downloadId: Long) = downloadManager.retryDownload(downloadId)
    fun deleteDownloadRecord(downloadId: Long) = downloadManager.deleteDownloadRecord(downloadId)
    fun clearFinishedDownloads() = downloadManager.clearFinishedDownloads()

    fun searchLyricsOnlineNow(track: Track) {
        viewModelScope.launch {
            _isLyricsSearching.value = true
            try {
                val res = lyricsRepository.searchOnlineLyricsNow(track)
                res.onSuccess { found ->
                    if (found == null) {
                        _statusMessage.value = "Текст песни не найден"
                    } else {
                        _statusMessage.value = "Текст найден (${found.source.label})"
                    }
                }.onFailure { err ->
                    _statusMessage.value = err.message ?: "Не удалось найти текст"
                }
            } finally {
                _isLyricsSearching.value = false
            }
        }
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun commitSearchQuery(query: String) {
        viewModelScope.launch {
            repository.saveSearchQuery(query)
        }
    }

    fun deleteSearchQuery(query: String) {
        viewModelScope.launch {
            repository.deleteSearchQuery(query)
        }
    }

    fun clearSearchHistory() {
        viewModelScope.launch {
            repository.clearSearchHistory()
        }
    }

    fun openArtistProfile(
        name: String,
        sourceId: String = "local",
        sourceArtistId: String = "",
        artworkUrl: String? = null,
    ) {
        val cleanName = name.trim().ifBlank { return }
        lastArtistRequest = Triple(cleanName, sourceId, sourceArtistId to artworkUrl)
        artistProfileJob?.cancel()
        artistProfileJob = viewModelScope.launch {
            _rawArtistProfileState.value = ArtistProfileUiState.Loading(cleanName, artworkUrl)
            try {
                val srcType = OnlineSourceType.fromKey(sourceId)
                val queryArtist = OnlineArtistItem(
                    id = sourceArtistId.ifBlank { "artist_q_${Uri.encode(cleanName)}" },
                    name = cleanName,
                    artworkUrl = artworkUrl,
                    sourceId = sourceId.ifBlank { "online" },
                    sourceName = if (sourceId == "local") "Локальная библиотека" else "Онлайн",
                    sourceType = srcType,
                )
                val cols = libraryCollections.value
                val profile = onlineRepository.fetchArtistProfile(
                    artist = queryArtist,
                    localTracks = allTracks.value,
                    localAlbums = cols.albums,
                    allLocalArtists = cols.artists,
                )
                _rawArtistProfileState.value = ArtistProfileUiState.Ready(profile)
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (e: Exception) {
                _rawArtistProfileState.value = ArtistProfileUiState.Error(
                    artistName = cleanName,
                    message = e.message ?: "Не удалось загрузить профиль исполнителя",
                )
            }
        }
    }

    fun retryArtistProfile() {
        val req = lastArtistRequest ?: return
        openArtistProfile(req.first, req.second, req.third.first, req.third.second)
    }

    fun selectRadioCategory(category: RadioCategory) {
        _selectedRadioCategory.value = category
    }

    fun playRadioStation(station: RadioStation, queueCategory: RadioCategory = RadioCategory.ALL) {
        val stationsPool = RadioCatalog.filterByCategory(queueCategory).ifEmpty { RadioCatalog.stations }
        val startIndex = stationsPool.indexOfFirst { it.id == station.id }.coerceAtLeast(0)
        val radioTracks = stationsPool.map { RadioCatalog.toTrack(it) }
        playback.playQueue(
            tracks = radioTracks,
            startIndex = startIndex,
            shuffle = false,
            contextTitle = "Радио • ${station.category.label}",
        )
    }

    fun toggleFollowArtist(profile: ArtistProfileData) {
        viewModelScope.launch {
            val followed = repository.toggleFavoriteArtist(
                name = profile.name,
                sourceId = profile.sourceId,
                sourceArtistId = profile.sourceArtistId,
                artworkUrl = profile.artworkUrl,
                bio = profile.bio,
                genres = profile.genres.takeIf { it.isNotEmpty() }?.joinToString(", "),
            )
            _statusMessage.value = if (followed) {
                "${profile.name} добавлен в любимые исполнители"
            } else {
                "${profile.name} удалён из любимых исполнителей"
            }
            if (_accountState.value.isSignedIn) {
                repository.getArtistStats(profile.name)?.let { entity ->
                    cloudRepository.upsertFavoriteArtist(entity)
                }
            }
        }
    }

    fun startMyWave(mood: WaveMood? = null) {
        val currentState = waveState.value
        val activePlayback = playbackState.value
        if (mood == null &&
            activePlayback.contextTitle.startsWith("Моя волна") &&
            activePlayback.currentTrack != null &&
            currentState.queue.isNotEmpty()
        ) {
            playback.togglePlayPause()
            return
        }
        viewModelScope.launch {
            val targetMood = mood ?: currentState.selectedMood
            val queue = myWaveEngine.startOrRefreshWave(mood = targetMood, forceRefresh = mood != null)
            if (queue.isNotEmpty()) {
                playback.playQueue(queue, 0, false, "Моя волна • ${targetMood.label}")
            } else {
                _statusMessage.value = myWaveEngine.waveState.value.statusNote
            }
        }
    }

    fun selectWaveMood(mood: WaveMood) {
        startMyWave(mood)
    }

    fun submitWaveFeedback(track: Track, type: WaveFeedbackType) {
        viewModelScope.launch {
            myWaveEngine.submitFeedback(
                track = track,
                type = type,
                onSkipToNext = {
                    val queue = playbackState.value.queue
                    if (queue.size > 1) {
                        playback.skipToNext()
                    }
                },
            )
            _statusMessage.value = type.label
        }
    }

    fun unblockWaveArtist(artistName: String) {
        viewModelScope.launch {
            myWaveEngine.unblockArtist(artistName)
        }
    }

    fun toggleFavorite(track: Track) {
        viewModelScope.launch {
            val isNowFav = repository.toggleFavorite(track)
            if (_accountState.value.isSignedIn) {
                if (isNowFav) {
                    cloudRepository.upsertFavoriteTrack(track)
                } else {
                    cloudRepository.deleteFavoriteTrack(track.id)
                }
            }
        }
    }

    fun toggleFavorite(trackId: Long) {
        viewModelScope.launch {
            val fallback = resolveKnownTrackById(trackId)
            val isNowFav = repository.toggleFavorite(trackId, fallback)
            if (_accountState.value.isSignedIn) {
                if (isNowFav && fallback != null) {
                    cloudRepository.upsertFavoriteTrack(fallback)
                } else if (!isNowFav) {
                    cloudRepository.deleteFavoriteTrack(trackId)
                }
            }
        }
    }

    private fun resolveKnownTrackById(trackId: Long): Track? {
        val profileTracks = (artistProfileState.value as? ArtistProfileUiState.Ready)?.profile?.allTracks.orEmpty()
        return playbackState.value.currentTrack?.takeIf { it.id == trackId }
            ?: allTracks.value.firstOrNull { it.id == trackId }
            ?: trendingOnlineTracks.value.firstOrNull { it.id == trackId }
            ?: onlineCatalogResults.value.tracks.firstOrNull { it.id == trackId }
            ?: searchOnlineResults.value.tracks.firstOrNull { it.id == trackId }
            ?: onlineDrillTracks.value.firstOrNull { it.id == trackId }
            ?: personalRecommendations.value.firstOrNull { it.id == trackId }
            ?: waveState.value.queue.firstOrNull { it.id == trackId }
            ?: profileTracks.firstOrNull { it.id == trackId }
            ?: playbackState.value.queue.firstOrNull { it.id == trackId }
            ?: onlineRepository.getKnownOnlineTrack(trackId)
    }

    fun createPlaylist(name: String, initialTrackId: Long? = null) {
        viewModelScope.launch {
            val id = repository.createPlaylist(name)
            if (initialTrackId != null) {
                val track = resolveKnownTrackById(initialTrackId)
                if (track != null) {
                    repository.addTrackToPlaylist(id, track)
                } else {
                    repository.addTrackToPlaylist(id, initialTrackId)
                }
            }
        }
    }

    fun createPlaylist(name: String, initialTrack: Track) {
        viewModelScope.launch {
            val id = repository.createPlaylist(name)
            repository.addTrackToPlaylist(id, initialTrack)
        }
    }

    fun renamePlaylist(playlistId: Long, newName: String) {
        viewModelScope.launch {
            repository.renamePlaylist(playlistId, newName)
            mirrorPlaylistToCloud(playlistId)
        }
    }

    fun deletePlaylist(playlistId: Long) {
        viewModelScope.launch {
            customArtworkManager.removeCustomCover(CustomArtworkManager.TYPE_PLAYLIST, playlistId)
            repository.deletePlaylist(playlistId)
            if (_accountState.value.isSignedIn) {
                cloudRepository.deletePlaylist(playlistId)
            }
        }
    }

    fun addTrackToPlaylist(playlistId: Long, track: Track) {
        viewModelScope.launch {
            repository.addTrackToPlaylist(playlistId, track)
            mirrorPlaylistToCloud(playlistId)
        }
    }

    fun addTrackToPlaylist(playlistId: Long, trackId: Long) {
        viewModelScope.launch {
            val track = resolveKnownTrackById(trackId)
            if (track != null) {
                repository.addTrackToPlaylist(playlistId, track)
            } else {
                repository.addTrackToPlaylist(playlistId, trackId)
            }
            mirrorPlaylistToCloud(playlistId)
        }
    }

    fun removeTrackFromPlaylist(playlistId: Long, trackId: Long) {
        viewModelScope.launch {
            repository.removeTrackFromPlaylist(playlistId, trackId)
            mirrorPlaylistToCloud(playlistId)
        }
    }

    fun moveTrackInPlaylist(playlistId: Long, fromIndex: Int, toIndex: Int) {
        viewModelScope.launch {
            repository.moveTrackInPlaylist(playlistId, fromIndex, toIndex)
            mirrorPlaylistToCloud(playlistId)
        }
    }

    fun playTracks(
        tracks: List<Track>,
        startIndex: Int = 0,
        shuffle: Boolean = false,
        contextTitle: String = "",
    ) {
        playback.playQueue(tracks, startIndex, shuffle, contextTitle)
    }

    fun shuffleAllLibrary() {
        val list = allTracks.value
        if (list.isNotEmpty()) {
            val startIdx = list.indices.random()
            playback.playQueue(list, startIndex = startIdx, shuffle = true, contextTitle = "Вся медиатека")
        }
    }

    // Lyrics mutations
    fun saveLyrics(
        track: Track,
        rawContent: String,
        offsetMs: Long,
        source: LyricsSource = LyricsSource.MANUAL,
    ) {
        viewModelScope.launch {
            lyricsRepository.saveLyrics(track, rawContent, offsetMs, source)
        }
    }

    fun updateLyricsOffset(track: Track, currentLyrics: TrackLyrics, newOffsetMs: Long) {
        viewModelScope.launch {
            lyricsRepository.updateOffset(track, currentLyrics, newOffsetMs)
        }
    }

    fun importLyricsFromUri(
        track: Track,
        uri: Uri,
        onResult: (Result<TrackLyrics>) -> Unit,
    ) {
        viewModelScope.launch {
            val displayName = resolveUriFileName(uri)
            val result = lyricsRepository.importLyricsFromUri(track, uri, displayName)
            onResult(result)
        }
    }

    fun deleteLyrics(track: Track) {
        viewModelScope.launch {
            lyricsRepository.deleteLyrics(track)
        }
    }

    // Custom artwork overrides via Photo Picker (zero storage permission)
    fun setCustomTrackCover(trackId: Long, imageUri: Uri, onComplete: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val res = customArtworkManager.saveCustomCover(CustomArtworkManager.TYPE_TRACK, trackId, imageUri)
            if (res.isSuccess) {
                withContext(Dispatchers.IO) {
                    app.imageLoader.memoryCache?.clear()
                    VybeImageLoaderFactory.clearLocalCaches(app)
                }
                _artworkCacheSizeBytes.value = withContext(Dispatchers.IO) {
                    VybeImageLoaderFactory.getArtworkCacheSizeBytes(app)
                }
            }
            onComplete(res.isSuccess)
        }
    }

    fun setCustomAlbumCover(albumId: Long, imageUri: Uri, onComplete: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val res = customArtworkManager.saveCustomCover(CustomArtworkManager.TYPE_ALBUM, albumId, imageUri)
            if (res.isSuccess) {
                withContext(Dispatchers.IO) {
                    app.imageLoader.memoryCache?.clear()
                    VybeImageLoaderFactory.clearLocalCaches(app)
                }
                _artworkCacheSizeBytes.value = withContext(Dispatchers.IO) {
                    VybeImageLoaderFactory.getArtworkCacheSizeBytes(app)
                }
            }
            onComplete(res.isSuccess)
        }
    }

    fun setCustomPlaylistCover(playlistId: Long, imageUri: Uri, onComplete: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val res = customArtworkManager.saveCustomCover(CustomArtworkManager.TYPE_PLAYLIST, playlistId, imageUri)
            if (res.isSuccess) {
                withContext(Dispatchers.IO) {
                    app.imageLoader.memoryCache?.clear()
                    VybeImageLoaderFactory.clearLocalCaches(app)
                }
                _artworkCacheSizeBytes.value = withContext(Dispatchers.IO) {
                    VybeImageLoaderFactory.getArtworkCacheSizeBytes(app)
                }
            }
            onComplete(res.isSuccess)
        }
    }

    fun removeCustomCover(type: String, targetId: Long) {
        viewModelScope.launch {
            customArtworkManager.removeCustomCover(type, targetId)
            withContext(Dispatchers.IO) {
                app.imageLoader.memoryCache?.clear()
                VybeImageLoaderFactory.clearLocalCaches(app)
            }
            _artworkCacheSizeBytes.value = withContext(Dispatchers.IO) {
                VybeImageLoaderFactory.getArtworkCacheSizeBytes(app)
            }
        }
    }

    // Settings mutations
    fun setThemeMode(mode: ThemeMode) = viewModelScope.launch { preferences.setThemeMode(mode) }
    fun setAccentPreset(preset: AccentPreset) = viewModelScope.launch { preferences.setAccentPreset(preset) }
    fun setAnimationsEnabled(enabled: Boolean) = viewModelScope.launch { preferences.setAnimationsEnabled(enabled) }
    fun setEndOfQueueAction(action: EndOfQueueAction) = viewModelScope.launch { preferences.setEndOfQueueAction(action) }
    fun setAutoPlayNext(enabled: Boolean) = viewModelScope.launch { preferences.setAutoPlayNext(enabled) }
    fun setAutoSearchLyrics(enabled: Boolean) = viewModelScope.launch { preferences.setAutoSearchLyrics(enabled) }

    fun setSort(option: SortOption, ascending: Boolean) = viewModelScope.launch {
        preferences.setSort(option, ascending)
    }

    fun setHideShortTracks(hide: Boolean) = viewModelScope.launch {
        preferences.setHideShortTracks(hide)
        repository.scanLibrary()
    }

    fun setMinDurationSec(seconds: Int) = viewModelScope.launch {
        preferences.setMinDurationSec(seconds)
        repository.scanLibrary()
    }

    fun excludeFolder(folderPath: String) = viewModelScope.launch {
        preferences.addExcludedFolder(folderPath)
        repository.scanLibrary()
    }

    fun removeExcludedFolder(folderPath: String) = viewModelScope.launch {
        preferences.removeExcludedFolder(folderPath)
        repository.scanLibrary()
    }

    fun addSafFolder(treeUri: Uri) = viewModelScope.launch {
        runCatching {
            app.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        preferences.addSafFolderUri(treeUri.toString())
        repository.scanLibrary()
    }

    fun removeSafFolder(uriStr: String) = viewModelScope.launch {
        preferences.removeSafFolderUri(uriStr)
        repository.scanLibrary()
    }

    fun clearPlaybackHistory() = viewModelScope.launch {
        repository.clearPlaybackHistory()
        if (_accountState.value.isSignedIn) {
            cloudRepository.clearRecentTracks()
        }
    }

    // ---- Firebase Auth & Cloud Sync ----
    private fun initFirebaseAuthListener() {
        if (!GoogleAuthHelper.isFirebaseAvailable(app)) return
        val listener = FirebaseAuth.AuthStateListener { auth ->
            val user = auth.currentUser
            updateAccountFromUser(user)
            if (user != null) {
                syncCloudNow()
            } else {
                cloudSyncJob?.cancel()
                lastSyncedRecentTrackKey = null
            }
        }
        authStateListener = listener
        runCatching { Firebase.auth.addAuthStateListener(listener) }
        updateAccountFromUser(GoogleAuthHelper.currentUserOrNull(app))
    }

    private fun updateAccountFromUser(user: FirebaseUser?) {
        if (user == null) {
            _accountState.value = AccountUiState()
        } else {
            val prev = _accountState.value
            val sameUser = prev.uid == user.uid
            _accountState.value = AccountUiState(
                uid = user.uid,
                displayName = user.displayName,
                email = user.email,
                photoUrl = user.photoUrl?.toString(),
                isSigningIn = false,
                isSyncing = if (sameUser) prev.isSyncing else false,
                lastSyncedAtMs = if (sameUser) prev.lastSyncedAtMs else null,
                errorMessage = null,
                syncedFavoriteTracks = if (sameUser) prev.syncedFavoriteTracks else 0,
                syncedFavoriteArtists = if (sameUser) prev.syncedFavoriteArtists else 0,
                syncedRecentTracks = if (sameUser) prev.syncedRecentTracks else 0,
            )
        }
    }

    fun attemptSilentSignIn(activityContext: Context) {
        if (_accountState.value.isSignedIn || _accountState.value.isSigningIn) return
        if (!GoogleAuthHelper.isFirebaseAvailable(app)) return
        viewModelScope.launch {
            when (val outcome = GoogleAuthHelper.attemptAutoSignIn(activityContext)) {
                is GoogleSignInOutcome.Success -> {
                    updateAccountFromUser(outcome.user)
                }
                else -> Unit
            }
        }
    }

    fun signInWithGoogle(activityContext: Context) {
        if (_accountState.value.isSigningIn) return
        _accountState.value = _accountState.value.copy(isSigningIn = true, errorMessage = null)
        viewModelScope.launch {
            when (val outcome = GoogleAuthHelper.signInWithGoogle(activityContext)) {
                is GoogleSignInOutcome.Success -> {
                    updateAccountFromUser(outcome.user)
                    _statusMessage.value = "Вход выполнен: ${outcome.user.displayName ?: outcome.user.email.orEmpty()}"
                    syncCloudNow()
                }
                GoogleSignInOutcome.Cancelled -> {
                    _accountState.value = _accountState.value.copy(isSigningIn = false)
                }
                GoogleSignInOutcome.NoAuthorizedCredential -> {
                    _accountState.value = _accountState.value.copy(
                        isSigningIn = false,
                        errorMessage = "Не удалось найти сохранённый аккаунт Google",
                    )
                }
                is GoogleSignInOutcome.Failure -> {
                    _accountState.value = _accountState.value.copy(
                        isSigningIn = false,
                        errorMessage = outcome.message,
                    )
                }
            }
        }
    }

    fun signOut(context: Context) {
        _accountState.value = _accountState.value.copy(isSigningIn = true, errorMessage = null)
        cloudSyncJob?.cancel()
        viewModelScope.launch {
            val result = GoogleAuthHelper.signOut(context)
            result.onSuccess {
                _accountState.value = AccountUiState()
                _statusMessage.value = "Вы вышли из аккаунта"
            }.onFailure { err ->
                _accountState.value = _accountState.value.copy(
                    isSigningIn = false,
                    errorMessage = err.message ?: "Не удалось выйти из аккаунта",
                )
            }
        }
    }

    fun syncCloudNow() {
        val user = GoogleAuthHelper.currentUserOrNull(app) ?: return
        cloudSyncJob?.cancel()
        cloudSyncJob = viewModelScope.launch {
            _accountState.value = _accountState.value.copy(isSyncing = true, errorMessage = null)
            try {
                // 1. Pull cloud data and merge non-destructively into local Room
                val snapshotRes = cloudRepository.fetchLibrarySnapshot()
                snapshotRes.onSuccess { snap ->
                    snap.favoriteTracks.forEach { cloudTrack ->
                        repository.mergeCloudFavoriteTrack(cloudTrack.toDomainTrack())
                    }
                    snap.favoriteArtists.forEach { cloudArtist ->
                        repository.mergeCloudFavoriteArtist(
                            artistKey = cloudArtist.artistKey,
                            name = cloudArtist.name,
                            artworkUrl = cloudArtist.artworkUrl,
                            genres = cloudArtist.genres,
                            sourceId = cloudArtist.sourceId,
                            sourceArtistId = cloudArtist.sourceArtistId,
                            playCount = cloudArtist.playCount.toInt(),
                            followed = cloudArtist.followed,
                        )
                    }
                    snap.recentTracks.forEach { cloudRecent ->
                        repository.mergeCloudRecentTrack(
                            track = cloudRecent.toDomainTrack(),
                            playCount = cloudRecent.playCount.toInt(),
                            playedAtMs = cloudRecent.playedAtMs,
                        )
                    }
                    snap.playlists.filter { !it.systemFavorites }.forEach { cloudPl ->
                        repository.mergeCloudPlaylist(cloudPl.name, cloudPl.trackIds)
                    }
                }

                // 2. Push merged local state back up to Firestore
                val localFavTracks = repository.playlistsFlow.first()
                    .firstOrNull { it.isSystemFavorites }
                    ?.tracks
                    .orEmpty()
                val localArtists = repository.getAllArtistEntitiesSnapshot()
                val localRecents = repository.recentHistoryTracksFlow.first()
                val localPlaylists = repository.playlistsFlow.first()

                val pushRes = cloudRepository.pushLocalSnapshot(
                    user = user,
                    favoriteTracks = localFavTracks,
                    favoriteArtists = localArtists,
                    recentTracks = localRecents,
                    playlists = localPlaylists,
                )

                val error = pushRes.exceptionOrNull() ?: snapshotRes.exceptionOrNull()
                _accountState.value = _accountState.value.copy(
                    isSyncing = false,
                    lastSyncedAtMs = if (error == null) System.currentTimeMillis() else _accountState.value.lastSyncedAtMs,
                    errorMessage = error?.let { userFacingFirestoreError(it) },
                    syncedFavoriteTracks = localFavTracks.size,
                    syncedFavoriteArtists = localArtists.count { it.isFavorite },
                    syncedRecentTracks = localRecents.size,
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _accountState.value = _accountState.value.copy(
                    isSyncing = false,
                    errorMessage = userFacingFirestoreError(e),
                )
            }
        }
    }

    private fun mirrorRecentTrackToCloud(track: Track) {
        if (!_accountState.value.isSignedIn || track.isLive) return
        val key = "${track.sourceId}:${track.id}"
        if (lastSyncedRecentTrackKey == key) return
        lastSyncedRecentTrackKey = key
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val plays = (track.playCount + 1).coerceAtLeast(1)
            cloudRepository.upsertRecentTrack(track, plays, now)
        }
    }

    private fun mirrorPlaylistToCloud(playlistId: Long) {
        if (!_accountState.value.isSignedIn) return
        viewModelScope.launch {
            val pl = repository.playlistsFlow.first().firstOrNull { it.id == playlistId } ?: return@launch
            if (!pl.isSystemFavorites) {
                cloudRepository.upsertPlaylist(pl)
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        authStateListener?.let { listener ->
            runCatching { Firebase.auth.removeAuthStateListener(listener) }
        }
    }

    @OptIn(ExperimentalCoilApi::class)
    fun clearArtworkCache() = viewModelScope.launch(Dispatchers.IO) {
        val loader = app.imageLoader
        loader.memoryCache?.clear()
        loader.diskCache?.clear()
        VybeImageLoaderFactory.clearLocalCaches(app)
        _artworkCacheSizeBytes.value = VybeImageLoaderFactory.getArtworkCacheSizeBytes(app)
    }

    // Equalizer controls
    fun setEqEnabled(enabled: Boolean) = audioEffects.setEnabled(enabled)
    fun setEqBandLevel(bandIndex: Int, levelMb: Int) = audioEffects.setBandLevel(bandIndex, levelMb)
    fun applyEqPreset(preset: EqualizerPreset) = audioEffects.applyPreset(preset)
    fun setBassBoost(strength: Int) = audioEffects.setBassBoost(strength)
    fun setVirtualizer(strength: Int) = audioEffects.setVirtualizer(strength)

    // Repeat/Shuffle/Speed settings sync
    fun setDefaultShuffle(enabled: Boolean) = playback.setShuffleEnabled(enabled)
    fun setDefaultRepeatMode(mode: RepeatModeOption) = playback.setRepeatMode(mode)
    fun setPlaybackSpeed(speed: Float) = playback.setPlaybackSpeed(speed)
    fun setPreservePitch(preserve: Boolean) = playback.setPreservePitch(preserve)

    private fun resolveUriFileName(uri: Uri): String? {
        return runCatching {
            app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    private fun buildCollections(
        tracks: List<Track>,
        albumCustomMap: Map<Long, String>,
    ): LibraryCollections {
        val albums = tracks.groupBy { it.albumId to it.album }
            .map { (key, list) ->
                val sorted = list.sortedBy { it.title.lowercase() }
                val year = sorted.firstNotNullOfOrNull { it.year }
                AlbumGroup(
                    id = key.first,
                    title = key.second,
                    artist = sorted.first().artist,
                    sampleTrack = sorted.first(),
                    tracks = sorted,
                    year = year,
                    customArtPath = albumCustomMap[key.first],
                )
            }
            .sortedBy { it.title.lowercase() }

        val newAlbums = albums
            .sortedWith(
                compareByDescending<AlbumGroup> { alb -> alb.tracks.maxOfOrNull { it.dateAddedSec } ?: 0L }
                    .thenByDescending { it.year ?: 0 },
            )
            .take(14)

        val artists = tracks.groupBy { it.artist }
            .map { (name, list) ->
                ArtistGroup(
                    name = name,
                    albumCount = list.map { it.album }.distinct().size,
                    sampleTrack = list.first(),
                    tracks = list,
                )
            }
            .sortedBy { it.name.lowercase() }

        val favoriteArtists = artists
            .sortedWith(
                compareByDescending<ArtistGroup> { art -> art.tracks.count { it.isFavorite } }
                    .thenByDescending { art -> art.tracks.sumOf { it.playCount } }
                    .thenByDescending { it.tracks.size },
            )
            .take(12)

        val folders = tracks.groupBy { it.folderPath }
            .map { (path, list) ->
                FolderGroup(
                    name = list.first().folderName,
                    path = path,
                    sampleTrack = list.first(),
                    tracks = list,
                )
            }
            .sortedBy { it.name.lowercase() }

        val genres = tracks.filter { !it.genre.isNullOrBlank() }
            .groupBy { it.genre!!.trim() }
            .map { (name, list) ->
                GenreGroup(
                    name = name,
                    sampleTrack = list.first(),
                    tracks = list,
                )
            }
            .sortedBy { it.name.lowercase() }

        val favorites = tracks.filter { it.isFavorite }
        val recentlyAdded = tracks.sortedByDescending { it.dateAddedSec }.take(20)
        val mostPlayed = tracks.filter { it.playCount > 0 }.sortedByDescending { it.playCount }.take(20)

        // Build local mixes strictly from real device tracks
        val localMixes = buildList {
            val lossless = tracks.filter { it.format == "FLAC" || it.format == "WAV" }
            if (lossless.isNotEmpty()) {
                add(
                    LocalMix(
                        id = "mix_lossless",
                        title = "Lossless & Hi-Res",
                        subtitle = "Чистый звук без сжатия",
                        badge = "FLAC / WAV",
                        tracks = lossless,
                    ),
                )
            }
            if (mostPlayed.size >= 3) {
                add(
                    LocalMix(
                        id = "mix_top_plays",
                        title = "На повторе",
                        subtitle = "Ваши самые частые треки",
                        badge = "ТОП",
                        tracks = mostPlayed,
                    ),
                )
            }
            if (recentlyAdded.size >= 3) {
                add(
                    LocalMix(
                        id = "mix_fresh",
                        title = "Новое в памяти",
                        subtitle = "Недавно добавленные файлы",
                        badge = "СВЕЖЕЕ",
                        tracks = recentlyAdded,
                    ),
                )
            }
            val topGenre = genres.maxByOrNull { it.tracks.size }
            if (topGenre != null && topGenre.tracks.size >= 3) {
                add(
                    LocalMix(
                        id = "mix_genre_${topGenre.name}",
                        title = "Микс: ${topGenre.name}",
                        subtitle = "Локальная подборка по жанру",
                        badge = "ЖАНР",
                        tracks = topGenre.tracks,
                    ),
                )
            }
            val longTracks = tracks.filter { it.durationMs >= 240_000L }
            if (longTracks.size >= 3) {
                add(
                    LocalMix(
                        id = "mix_deep_listen",
                        title = "Длинные композиции",
                        subtitle = "Треки от 4 минут для погружения",
                        badge = "4+ МИН",
                        tracks = longTracks.sortedByDescending { it.durationMs },
                    ),
                )
            }
        }

        return LibraryCollections(
            albums = albums,
            newAlbums = newAlbums,
            artists = artists,
            favoriteArtists = favoriteArtists,
            folders = folders,
            genres = genres,
            favorites = favorites,
            recentlyAdded = recentlyAdded,
            mostPlayed = mostPlayed,
            localMixes = localMixes,
        )
    }
}
