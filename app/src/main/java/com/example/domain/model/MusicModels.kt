package com.example.domain.model

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

@Immutable
data class Track(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val durationMs: Long,
    val contentUri: String,
    val albumArtUri: String?,
    val filePath: String,
    val folderName: String,
    val folderPath: String,
    val genre: String?,
    val sizeBytes: Long,
    val format: String,
    val dateAddedSec: Long,
    val year: Int? = null,
    val customArtPath: String? = null,
    val isFavorite: Boolean = false,
    val playCount: Int = 0,
    val lastPlayedAt: Long = 0L,
    val isOnline: Boolean = false,
    val sourceId: String = "local",
    val sourceTrackId: String = "",
    val sourceName: String = "Локальный файл",
    val streamUrl: String? = null,
    val downloadUrl: String? = null,
    val isDownloadable: Boolean = false,
    val isPreview: Boolean = false,
    val playbackAvailability: PlaybackAvailability = PlaybackAvailability.FULL_STREAM_AND_DOWNLOAD,
    val onlineArtUrl: String? = null,
    val licenseInfo: String? = null,
    val isFullTrack: Boolean = true,
    val localOfflineUri: String? = null,
    val isLive: Boolean = false,
)

enum class PlaybackAvailability(val label: String) {
    FULL_STREAM_AND_DOWNLOAD("Полный трек + загрузка"),
    FULL_STREAM_ONLY("Полный трек (поток)"),
    PREVIEW_ONLY("Фрагмент"),
    UNAVAILABLE("Недоступно"),
}

enum class OnlineEntityType(val label: String) {
    TRACK("Track"),
    ARTIST("Artist"),
    ALBUM("Album"),
    PLAYLIST("Playlist"),
}

enum class OnlineErrorType(val title: String, val defaultMessage: String) {
    SOURCE_UNAVAILABLE(
        title = "Источник недоступен",
        defaultMessage = "Онлайн-каталог временно не отвечает или нет подключения к сети.",
    ),
    SEARCH_ERROR(
        title = "Ошибка поиска",
        defaultMessage = "Не удалось выполнить поисковый запрос к каталогу.",
    ),
    PARSE_ERROR(
        title = "Ошибка разбора ответа",
        defaultMessage = "Каталог вернул неожиданный формат данных.",
    ),
    TRACK_NOT_FOUND(
        title = "Композиция не найдена",
        defaultMessage = "По вашему запросу композиции не найдены.",
    ),
    FULL_VERSION_UNAVAILABLE(
        title = "Трек недоступен",
        defaultMessage = "Аудиопотоки по этому запросу сейчас недоступны.",
    ),
    PREVIEW_ONLY_SOURCE(
        title = "Недоступный формат",
        defaultMessage = "Для этого трека сейчас нет доступного аудиопотока.",
    ),
    PLAYBACK_ERROR(
        title = "Ошибка воспроизведения",
        defaultMessage = "Не удалось воспроизвести выбранный аудиопоток.",
    ),
}

enum class OnlineSourceType(val key: String, val displayName: String, val priority: Int) {
    HITMOS("hitmos", "Каталог", 1),
    LMUSIC("lmusic", "LMusic", 2);

    companion object {
        fun fromKey(key: String?): OnlineSourceType =
            entries.firstOrNull { it.key == key } ?: HITMOS
    }
}

enum class OnlineCatalogFilter(val label: String) {
    ALL("Всё"),
    TRACKS("Песни"),
    ALBUMS("Альбомы"),
    ARTISTS("Исполнители"),
    PLAYLISTS("Плейлисты"),
}

enum class SearchScope(val label: String) {
    ALL("Все источники"),
    LOCAL("Локальная"),
    ONLINE("Онлайн"),
}

@Immutable
data class OnlineAlbumItem(
    val id: String,
    val title: String,
    val artist: String,
    val artworkUrl: String?,
    val year: Int? = null,
    val trackCount: Int = 0,
    val sourceId: String = "",
    val sourceName: String,
    val sourceType: OnlineSourceType,
    val entityType: OnlineEntityType = OnlineEntityType.ALBUM,
)

@Immutable
data class OnlineArtistItem(
    val id: String,
    val name: String,
    val artworkUrl: String?,
    val genre: String? = null,
    val sourceId: String = "",
    val sourceName: String,
    val sourceType: OnlineSourceType,
    val entityType: OnlineEntityType = OnlineEntityType.ARTIST,
)

@Immutable
data class OnlinePlaylistItem(
    val id: String,
    val title: String,
    val creator: String,
    val artworkUrl: String?,
    val trackCount: Int = 0,
    val sourceId: String = "",
    val sourceName: String,
    val sourceType: OnlineSourceType,
    val entityType: OnlineEntityType = OnlineEntityType.PLAYLIST,
)

@Immutable
data class OnlineSearchResult(
    val tracks: List<Track> = emptyList(),
    val albums: List<OnlineAlbumItem> = emptyList(),
    val artists: List<OnlineArtistItem> = emptyList(),
    val playlists: List<OnlinePlaylistItem> = emptyList(),
    val errorType: OnlineErrorType? = null,
    val errorTitle: String? = null,
    val errorMessage: String? = null,
    val isOffline: Boolean = false,
    val fullTrackNotFound: Boolean = false,
)

enum class DownloadStatus(val key: String, val label: String) {
    QUEUED("queued", "В очереди"),
    DOWNLOADING("downloading", "Загружается"),
    COMPLETED("completed", "Завершено"),
    FAILED("failed", "Ошибка"),
    CANCELLED("cancelled", "Отменено");

    companion object {
        fun fromKey(key: String?): DownloadStatus =
            entries.firstOrNull { it.key == key } ?: FAILED
    }
}

@Immutable
data class DownloadRecord(
    val id: Long,
    val trackKey: String,
    val title: String,
    val artist: String,
    val album: String,
    val sourceName: String,
    val downloadUrl: String,
    val artworkUrl: String?,
    val format: String,
    val durationMs: Long,
    val status: DownloadStatus,
    val progressPercent: Int,
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val localContentUri: String?,
    val localFilePath: String?,
    val errorMessage: String?,
    val createdAt: Long,
    val updatedAt: Long,
)

@Immutable
data class AlbumGroup(
    val id: Long,
    val title: String,
    val artist: String,
    val sampleTrack: Track,
    val tracks: List<Track>,
    val year: Int? = null,
    val customArtPath: String? = null,
)

@Immutable
data class ArtistGroup(
    val name: String,
    val albumCount: Int,
    val sampleTrack: Track,
    val tracks: List<Track>,
)

@Immutable
data class FolderGroup(
    val name: String,
    val path: String,
    val sampleTrack: Track,
    val tracks: List<Track>,
)

@Immutable
data class GenreGroup(
    val name: String,
    val sampleTrack: Track,
    val tracks: List<Track>,
)

@Immutable
data class LocalMix(
    val id: String,
    val title: String,
    val subtitle: String,
    val badge: String,
    val tracks: List<Track>,
)

enum class LyricsSource(val key: String, val label: String) {
    EMBEDDED("embedded", "Из тегов файла"),
    LOCAL_LRC("local_lrc", "Локальный .lrc"),
    IMPORTED_LRC("imported_lrc", "Импортированный .lrc"),
    IMPORTED_TXT("imported_txt", "Импортированный .txt"),
    ONLINE_LRCLIB("online_lrclib", "Smart Lyrics (LRCLIB)"),
    MANUAL("manual", "Вручную");

    companion object {
        fun fromKey(key: String?): LyricsSource =
            entries.firstOrNull { it.key == key } ?: MANUAL
    }
}

@Immutable
data class LyricLine(
    val timestampMs: Long,
    val text: String,
)

@Immutable
data class TrackLyrics(
    val trackKey: String,
    val rawContent: String,
    val lines: List<LyricLine>,
    val isSynced: Boolean,
    val offsetMs: Long = 0L,
    val source: LyricsSource = LyricsSource.MANUAL,
    val updatedAt: Long = 0L,
)

@Immutable
data class PlaylistInfo(
    val id: Long,
    val name: String,
    val isSystemFavorites: Boolean,
    val coverTrackUri: String?,
    val coverAlbumArtUri: String?,
    val trackCount: Int,
    val createdAt: Long,
)

@Immutable
data class PlaylistWithTracks(
    val id: Long,
    val name: String,
    val isSystemFavorites: Boolean,
    val createdAt: Long,
    val tracks: List<Track>,
    val customArtPath: String? = null,
)

enum class ThemeMode(val key: String, val label: String) {
    AMOLED("amoled", "AMOLED"),
    DARK("dark", "Тёмная"),
    LIGHT("light", "Светлая"),
    SYSTEM("system", "Системная");

    companion object {
        fun fromKey(key: String?): ThemeMode = entries.firstOrNull { it.key == key } ?: AMOLED
    }
}

enum class AccentPreset(
    val key: String,
    val label: String,
    val darkPrimary: Color,
    val lightPrimary: Color,
    val darkContainer: Color,
    val lightContainer: Color,
    val onPrimaryDark: Color = Color.White,
    val onPrimaryLight: Color = Color.White,
) {
    YANDEX_GOLD(
        key = "yandex_gold",
        label = "Яндекс Золото",
        darkPrimary = Color(0xFFFFDB4D),
        lightPrimary = Color(0xFFD99E00),
        darkContainer = Color(0xFF3A3110),
        lightContainer = Color(0xFFFFF2B8),
        onPrimaryDark = Color(0xFF000000),
        onPrimaryLight = Color(0xFF000000),
    ),
    ELECTRIC_BLUE(
        key = "electric_blue",
        label = "Электрический синий",
        darkPrimary = Color(0xFF2D7BFF),
        lightPrimary = Color(0xFF1A63EB),
        darkContainer = Color(0xFF162C4F),
        lightContainer = Color(0xFFD9E6FF),
    ),
    ICE_CYAN(
        key = "ice_cyan",
        label = "Ледяной циан",
        darkPrimary = Color(0xFF1CC8E8),
        lightPrimary = Color(0xFF008CA8),
        darkContainer = Color(0xFF103540),
        lightContainer = Color(0xFFD2F3FA),
        onPrimaryDark = Color(0xFF00141A),
    ),
    COBALT_INDIGO(
        key = "cobalt_indigo",
        label = "Кобальт",
        darkPrimary = Color(0xFF5C7CFA),
        lightPrimary = Color(0xFF3B5BDB),
        darkContainer = Color(0xFF1E284D),
        lightContainer = Color(0xFFDFE6FF),
    ),
    EMERALD(
        key = "emerald",
        label = "Изумруд",
        darkPrimary = Color(0xFF2ECC8B),
        lightPrimary = Color(0xFF159963),
        darkContainer = Color(0xFF12382A),
        lightContainer = Color(0xFFD4F5E6),
        onPrimaryDark = Color(0xFF001C10),
    ),
    AMBER(
        key = "amber",
        label = "Тёплый янтарь",
        darkPrimary = Color(0xFFF0A830),
        lightPrimary = Color(0xFFC97D0C),
        darkContainer = Color(0xFF3E2D12),
        lightContainer = Color(0xFFFFECC9),
        onPrimaryDark = Color(0xFF1A1000),
    ),
    CRIMSON(
        key = "crimson",
        label = "Студийный красный",
        darkPrimary = Color(0xFFF04E58),
        lightPrimary = Color(0xFFD12A35),
        darkContainer = Color(0xFF42191E),
        lightContainer = Color(0xFFFFD9DC),
    );

    companion object {
        fun fromKey(key: String?): AccentPreset =
            entries.firstOrNull { it.key == key } ?: YANDEX_GOLD
    }
}

enum class SortOption(val key: String, val label: String) {
    TITLE("title", "По названию"),
    ARTIST("artist", "По исполнителю"),
    ALBUM("album", "По альбому"),
    DATE_ADDED("date_added", "По дате добавления"),
    DURATION("duration", "По продолжительности");

    companion object {
        fun fromKey(key: String?): SortOption = entries.firstOrNull { it.key == key } ?: TITLE
    }
}

enum class EndOfQueueAction(val key: String, val label: String) {
    STOP("stop", "Остановить воспроизведение"),
    REPEAT_ALL("repeat_all", "Повторять по кругу"),
    PLAY_RANDOM("play_random", "Включить случайный трек");

    companion object {
        fun fromKey(key: String?): EndOfQueueAction =
            entries.firstOrNull { it.key == key } ?: REPEAT_ALL
    }
}

enum class RepeatModeOption(val key: String, val label: String) {
    OFF("off", "Выключен"),
    ALL("all", "Вся очередь"),
    ONE("one", "Один трек");

    companion object {
        fun fromKey(key: String?): RepeatModeOption =
            entries.firstOrNull { it.key == key } ?: OFF
    }
}

enum class EqualizerPreset(val index: Int, val title: String) {
    NORMAL(0, "Normal"),
    BASS(1, "Bass"),
    ROCK(2, "Rock"),
    POP(3, "Pop"),
    CLASSICAL(4, "Classical"),
    JAZZ(5, "Jazz"),
    VOCAL(6, "Vocal"),
    CUSTOM(7, "Custom");

    companion object {
        fun fromIndex(index: Int): EqualizerPreset =
            entries.firstOrNull { it.index == index } ?: NORMAL
    }
}

@Immutable
data class AudioEffectsState(
    val enabled: Boolean = false,
    val equalizerSupported: Boolean = false,
    val bassBoostSupported: Boolean = false,
    val virtualizerSupported: Boolean = false,
    val bandCount: Int = 5,
    val minBandLevelMb: Int = -1500,
    val maxBandLevelMb: Int = 1500,
    val centerFreqsHz: List<Int> = listOf(60, 230, 910, 3600, 14000),
    val bandLevelsMb: List<Int> = listOf(0, 0, 0, 0, 0),
    val preset: EqualizerPreset = EqualizerPreset.NORMAL,
    val bassBoostStrength: Int = 0, // 0..1000
    val virtualizerStrength: Int = 0, // 0..1000
)

@Immutable
data class PlaybackUiState(
    val currentTrack: Track? = null,
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val contextTitle: String = "",
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatModeOption = RepeatModeOption.OFF,
    val sleepTimerRemainingMs: Long? = null,
    val errorMessage: String? = null,
    val isConnected: Boolean = false,
    val volume: Float = 1f,
    val playbackSpeed: Float = 1f,
    val preservePitch: Boolean = true,
    val isLive: Boolean = false,
)

@Immutable
data class PlaybackProgressState(
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val sleepTimerRemainingMs: Long? = null,
)

enum class WaveMood(
    val key: String,
    val label: String,
    val subtitle: String,
    val seedQueries: List<String>,
) {
    POPULAR("popular", "Популярное", "Главные хиты под ваш вкус", listOf("top hits", "популярное", "хиты")),
    FAVORITES("favorites", "Любимое", "Опирается на ваши лайки", emptyList()),
    CALM("calm", "Спокойное", "Атмосферные и мягкие треки", listOf("ambient", "chillout", "lo-fi")),
    ENERGETIC("energetic", "Бодрое", "Энергичный ритм и темп", listOf("electronic", "dance", "rock")),
    NIGHT_DRIVE("night_drive", "Ночной драйв", "Synthwave и ночная дорога", listOf("synthwave", "phonk", "deep house")),
    DISCOVERY("discovery", "Открытия", "Новые имена и свежие релизы", listOf("indie", "new release", "alt pop")),
    ;

    companion object {
        fun fromKey(key: String?): WaveMood =
            entries.firstOrNull { it.key == key } ?: POPULAR
    }
}

enum class WaveFeedbackType(val key: String, val scoreDelta: Int, val label: String) {
    LIKED("LIKED", 5, "Нравится"),
    DISLIKED("DISLIKED", -6, "Не нравится"),
    MORE_LIKE_THIS("MORE_LIKE_THIS", 4, "Больше такого"),
    LESS_LIKE_THIS("LESS_LIKE_THIS", -4, "Меньше такого"),
    BLOCKED_ARTIST("BLOCKED_ARTIST", -100, "Не рекомендовать исполнителя");

    companion object {
        fun fromKey(key: String?): WaveFeedbackType? =
            entries.firstOrNull { it.key == key }
    }
}

@Immutable
data class MoodCollection(
    val id: String,
    val title: String,
    val subtitle: String,
    val badge: String,
    val mood: WaveMood,
    val tracks: List<Track>,
)

@Immutable
data class FavoriteArtistItem(
    val artistKey: String,
    val name: String,
    val sourceId: String,
    val sourceArtistId: String,
    val artworkUrl: String?,
    val bio: String? = null,
    val genres: String? = null,
    val isFavorite: Boolean = true,
    val playCount: Int = 0,
    val lastPlayedAt: Long = 0L,
    val trackCount: Int = 0,
    val sampleTrack: Track? = null,
)

@Immutable
data class ArtistProfileData(
    val artistKey: String,
    val name: String,
    val sourceId: String,
    val sourceArtistId: String,
    val sourceName: String,
    val artworkUrl: String?,
    val bio: String? = null,
    val listenersLabel: String? = null,
    val genres: List<String> = emptyList(),
    val isOnline: Boolean = false,
    val isFollowed: Boolean = false,
    val totalPlays: Int = 0,
    val topTracks: List<Track> = emptyList(),
    val allTracks: List<Track> = emptyList(),
    val localAlbums: List<AlbumGroup> = emptyList(),
    val onlineAlbums: List<OnlineAlbumItem> = emptyList(),
    val similarArtists: List<OnlineArtistItem> = emptyList(),
    val similarLocalArtists: List<ArtistGroup> = emptyList(),
)

@Immutable
data class WaveUiState(
    val selectedMood: WaveMood = WaveMood.POPULAR,
    val isLoading: Boolean = false,
    val isWaveActive: Boolean = false,
    val isOfflineMode: Boolean = false,
    val queue: List<Track> = emptyList(),
    val statusNote: String = "Персональный поток под ваш вкус",
    val blockedArtists: Set<String> = emptySet(),
    val likedFeedbackCount: Int = 0,
)

enum class RadioCategory(val key: String, val label: String) {
    ALL("all", "Все"),
    POP("pop", "Поп"),
    ELECTRONIC("electronic", "Электроника"),
    PHONK("phonk", "Фонк и рэп"),
    CHILL("chill", "Чилл и Lo-Fi"),
    ROCK("rock", "Рок"),
    RUSSIAN("russian", "Русское"),
    RETRO("retro", "Ретро"),
}

@Immutable
data class RadioStation(
    val id: String,
    val name: String,
    val subtitle: String,
    val streamUrl: String,
    val category: RadioCategory,
    val bitrateLabel: String = "MP3 • 128 kbps",
    val artworkUrl: String? = null,
    val accentColor: Color = Color(0xFFFFDB4D),
)
