package com.example.ui.player

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.model.LyricsSource
import com.example.domain.model.PlaybackProgressState
import com.example.domain.model.PlaybackUiState
import com.example.domain.model.RepeatModeOption
import com.example.domain.model.Track
import com.example.domain.model.TrackLyrics
import com.example.domain.model.WaveFeedbackType
import com.example.ui.components.FormatPill
import com.example.ui.components.TrackArtwork
import com.example.ui.lyrics.LyricsEditorDialog
import com.example.ui.lyrics.PlayerLyricsPanel
import com.example.ui.theme.LocalAnimationsEnabled
import com.example.ui.theme.VybeMonoBody
import com.example.util.Formatters
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val PLAYBACK_SPEED_PRESETS = listOf(0.5f, 0.75f, 0.85f, 1.0f, 1.15f, 1.25f, 1.5f, 2.0f)

private fun formatSpeedLabel(speed: Float): String {
    val rounded = (speed * 100f).roundToInt() / 100f
    return if (abs(rounded * 10f - (rounded * 10f).roundToInt()) < 0.01f) {
        String.format(Locale.US, "%.1fx", rounded)
    } else {
        String.format(Locale.US, "%.2fx", rounded)
    }
}

private enum class NowPlayingCenterTab(val label: String) {
    COVER("Обложка"),
    LYRICS("Текст песни"),
}

@Composable
fun MiniPlayerBar(
    playbackState: PlaybackUiState,
    onExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onToggleFavorite: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onSkipPrevious: () -> Unit = {},
    progressFlow: StateFlow<PlaybackProgressState> = remember(playbackState.positionMs, playbackState.durationMs) {
        MutableStateFlow(PlaybackProgressState(playbackState.positionMs, playbackState.durationMs))
    },
) {
    val track = playbackState.currentTrack ?: return

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onExpand)
            .testTag("mini_player_bar"),
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 2.dp,
    ) {
        Column {
            MiniPlayerProgressLine(
                progressFlow = progressFlow,
                fallbackDurationMs = playbackState.durationMs,
                isLive = track.isLive,
                isPlaying = playbackState.isPlaying,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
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
                    modifier = Modifier.size(42.dp),
                    cornerRadius = 8.dp,
                    targetSizePx = 144,
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val miniSubtitle = when {
                        track.isLive -> "В эфире • ${track.album.ifBlank { "Радио" }}"
                        else -> track.artist
                    }
                    Text(
                        text = miniSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (track.isLive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(
                    onClick = { onToggleFavorite(track.id) },
                    modifier = Modifier.minimumInteractiveComponentSize(),
                ) {
                    Icon(
                        imageVector = if (track.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = "Избранное",
                        tint = if (track.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
                IconButton(
                    onClick = onSkipPrevious,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("mini_player_prev"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = "Предыдущий трек",
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
                IconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("mini_player_play_pause"),
                ) {
                    Icon(
                        imageVector = if (playbackState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (playbackState.isPlaying) "Пауза" else "Воспроизвести",
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
                IconButton(
                    onClick = onSkipNext,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("mini_player_next"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "Следующий трек",
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun MiniPlayerProgressLine(
    progressFlow: StateFlow<PlaybackProgressState>,
    fallbackDurationMs: Long,
    isLive: Boolean = false,
    isPlaying: Boolean = false,
) {
    if (isLive) {
        if (isPlaying) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.outlineVariant,
            )
        } else {
            LinearProgressIndicator(
                progress = { 1f },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
                trackColor = MaterialTheme.colorScheme.outlineVariant,
            )
        }
        return
    }
    val progressState by progressFlow.collectAsStateWithLifecycle()
    val duration = progressState.durationMs.takeIf { it > 0L } ?: fallbackDurationMs
    val progress = if (duration > 0L) {
        (progressState.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    LinearProgressIndicator(
        progress = { progress },
        modifier = Modifier
            .fillMaxWidth()
            .height(2.dp),
        color = MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.outlineVariant,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FullPlayerScreen(
    playbackState: PlaybackUiState,
    activeLyrics: TrackLyrics?,
    isLyricsSearching: Boolean,
    onCollapse: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleFavorite: (Long) -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onShowTrackDetails: (Track) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenAlbum: (Long) -> Unit,
    onSearchOnlineLyrics: (Track) -> Unit,
    onDownloadTrack: (Track) -> Unit,
    onSaveLyrics: (Track, String, Long, LyricsSource) -> Unit,
    onUpdateLyricsOffset: (Track, TrackLyrics, Long) -> Unit,
    onImportLyricsFile: (Track, Uri, (Result<TrackLyrics>) -> Unit) -> Unit,
    onDeleteLyrics: (Track) -> Unit,
    onChangeTrackCover: (Long, Uri) -> Unit,
    onResetTrackCover: (Long) -> Unit,
    onJumpToQueueIndex: (Int) -> Unit,
    onRemoveQueueItem: (Int) -> Unit,
    onMoveQueueItem: (Int, Int) -> Unit,
    onClearQueue: () -> Unit,
    modifier: Modifier = Modifier,
    onVolumeChange: (Float) -> Unit = {},
    onPlaybackSpeedChange: (Float) -> Unit = {},
    onPreservePitchChange: (Boolean) -> Unit = {},
    isWaveContext: Boolean = false,
    onWaveFeedback: (Track, WaveFeedbackType) -> Unit = { _, _ -> },
    progressFlow: StateFlow<PlaybackProgressState> = remember(playbackState.positionMs, playbackState.durationMs, playbackState.sleepTimerRemainingMs) {
        MutableStateFlow(
            PlaybackProgressState(
                positionMs = playbackState.positionMs,
                durationMs = playbackState.durationMs,
                sleepTimerRemainingMs = playbackState.sleepTimerRemainingMs,
            ),
        )
    },
) {
    BackHandler(onBack = onCollapse)

    val track = playbackState.currentTrack
    val animationsEnabled = LocalAnimationsEnabled.current
    var centerTab by remember { mutableStateOf(NowPlayingCenterTab.COVER) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showLyricsEditor by remember { mutableStateOf(false) }
    var showVolumeControl by remember { mutableStateOf(false) }
    var showSpeedControl by remember { mutableStateOf(false) }

    val durationMs = playbackState.durationMs.coerceAtLeast(1L)

    val artworkScaleState = animateFloatAsState(
        targetValue = if (playbackState.isPlaying || !animationsEnabled) 1f else 0.94f,
        animationSpec = spring(stiffness = 380f),
        label = "artwork_scale",
    )

    val coverPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null && track != null) {
            onChangeTrackCover(track.id, uri)
        }
    }

    if (showLyricsEditor && track != null) {
        val editorProgress by progressFlow.collectAsStateWithLifecycle()
        val livePos = editorProgress.positionMs
        val liveDur = editorProgress.durationMs.coerceAtLeast(durationMs)
        LyricsEditorDialog(
            track = track,
            initialLyrics = activeLyrics,
            positionMs = livePos,
            isPlaying = playbackState.isPlaying,
            onTogglePlayPause = onTogglePlayPause,
            onSeekBy = { deltaMs ->
                onSeekTo((livePos + deltaMs).coerceIn(0L, liveDur))
            },
            onImportFile = { uri, cb -> onImportLyricsFile(track, uri, cb) },
            onSave = { raw, offset, source -> onSaveLyrics(track, raw, offset, source) },
            onDelete = { onDeleteLyrics(track) },
            onDismiss = { showLyricsEditor = false },
        )
    }

    if (showQueueSheet) {
        ModalBottomSheet(
            onDismissRequest = { showQueueSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            QueueBottomSheetContent(
                queue = playbackState.queue,
                currentIndex = playbackState.currentIndex,
                onSelectIndex = { idx -> onJumpToQueueIndex(idx) },
                onMoveUp = { idx -> onMoveQueueItem(idx, idx - 1) },
                onMoveDown = { idx -> onMoveQueueItem(idx, idx + 1) },
                onRemove = onRemoveQueueItem,
                onClear = {
                    onClearQueue()
                    showQueueSheet = false
                },
            )
        }
    }

    val primaryColor = MaterialTheme.colorScheme.primary
    val bgColor = MaterialTheme.colorScheme.background
    val surfaceColor = MaterialTheme.colorScheme.surface
    val bgGradient = remember(primaryColor, bgColor, surfaceColor) {
        Brush.verticalGradient(
            colors = listOf(
                primaryColor.copy(alpha = 0.16f),
                bgColor,
                surfaceColor,
            ),
        )
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = bgColor,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(bgGradient)
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 560.dp)
                    .align(Alignment.Center)
                    .padding(horizontal = 22.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Top Bar: Back, Context Title + Format, Overflow Menu
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    IconButton(
                        onClick = onCollapse,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("full_player_collapse"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "Свернуть плеер",
                            modifier = Modifier.size(30.dp),
                        )
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = playbackState.contextTitle.ifBlank { track?.album ?: "СЕЙЧАС ИГРАЕТ" },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (track != null) {
                            Spacer(modifier = Modifier.height(2.dp))
                            FormatPill(
                                text = when {
                                    track.isLive -> "В ЭФИРЕ • ${track.format.ifBlank { "AAC" }}"
                                    track.isOnline -> track.format.ifBlank { "MP3" }
                                    else -> track.format
                                },
                            )
                        }
                    }

                    Box {
                        IconButton(
                            onClick = { showOverflowMenu = true },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("full_player_more_menu"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = "Дополнительные действия",
                            )
                        }
                        if (showOverflowMenu) {
                            DropdownMenu(
                                expanded = true,
                                onDismissRequest = { showOverflowMenu = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Скорость (${formatSpeedLabel(playbackState.playbackSpeed)})") },
                                    leadingIcon = { Icon(Icons.Rounded.Speed, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        showSpeedControl = true
                                        showVolumeControl = false
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("Таймер сна") },
                                    leadingIcon = { Icon(Icons.Rounded.Timer, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        onOpenSleepTimer()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("Эквалайзер") },
                                    leadingIcon = { Icon(Icons.Rounded.Equalizer, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        onOpenEqualizer()
                                    },
                                )
                                if (track != null) {
                                    if (track.isDownloadable) {
                                        DropdownMenuItem(
                                            text = { Text("Скачать трек") },
                                            leadingIcon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                                            onClick = {
                                                showOverflowMenu = false
                                                onDownloadTrack(track)
                                            },
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text("Редактировать текст песни") },
                                        leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                                        onClick = {
                                            showOverflowMenu = false
                                            showLyricsEditor = true
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Добавить в плейлист") },
                                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null) },
                                        onClick = {
                                            showOverflowMenu = false
                                            onAddToPlaylist(track)
                                        },
                                    )
                                    if (!track.isOnline) {
                                        DropdownMenuItem(
                                            text = { Text("Сменить обложку трека") },
                                            leadingIcon = { Icon(Icons.Rounded.Image, contentDescription = null) },
                                            onClick = {
                                                showOverflowMenu = false
                                                coverPicker.launch(
                                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                                )
                                            },
                                        )
                                        if (!track.customArtPath.isNullOrBlank()) {
                                            DropdownMenuItem(
                                                text = { Text("Сбросить свою обложку") },
                                                leadingIcon = { Icon(Icons.Rounded.Restore, contentDescription = null) },
                                                onClick = {
                                                    showOverflowMenu = false
                                                    onResetTrackCover(track.id)
                                                },
                                            )
                                        }
                                        DropdownMenuItem(
                                            text = { Text("Открыть альбом") },
                                            leadingIcon = { Icon(Icons.Rounded.Album, contentDescription = null) },
                                            onClick = {
                                                showOverflowMenu = false
                                                onOpenAlbum(track.albumId)
                                            },
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text("О файле") },
                                        leadingIcon = { Icon(Icons.Rounded.Info, contentDescription = null) },
                                        onClick = {
                                            showOverflowMenu = false
                                            onShowTrackDetails(track)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                // Mode Switcher: Обложка | Текст песни (playback never stops!)
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        NowPlayingCenterTab.entries.forEach { tab ->
                            val selected = centerTab == tab
                            Surface(
                                onClick = { centerTab = tab },
                                shape = RoundedCornerShape(18.dp),
                                color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("player_mode_${tab.name.lowercase()}"),
                            ) {
                                Text(
                                    text = tab.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Center Area: Artwork OR Lyrics View
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    AnimatedContent(
                        targetState = centerTab,
                        transitionSpec = {
                            if (animationsEnabled) {
                                fadeIn() togetherWith fadeOut()
                            } else {
                                androidx.compose.animation.EnterTransition.None togetherWith
                                    androidx.compose.animation.ExitTransition.None
                            }
                        },
                        label = "player_center_mode",
                    ) { mode ->
                        when (mode) {
                            NowPlayingCenterTab.COVER -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .widthIn(max = 340.dp)
                                        .aspectRatio(1f)
                                        .graphicsLayer {
                                            val s = artworkScaleState.value
                                            scaleX = s
                                            scaleY = s
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    AnimatedContent(
                                        targetState = track,
                                        transitionSpec = {
                                            if (animationsEnabled) {
                                                fadeIn() togetherWith fadeOut()
                                            } else {
                                                androidx.compose.animation.EnterTransition.None togetherWith
                                                    androidx.compose.animation.ExitTransition.None
                                            }
                                        },
                                        label = "full_artwork_crossfade",
                                    ) { current ->
                                        TrackArtwork(
                                            trackUri = current?.contentUri,
                                            albumArtUri = current?.albumArtUri,
                                            trackId = current?.id ?: -1L,
                                            customArtPath = current?.customArtPath,
                                            filePath = current?.filePath,
                                            onlineArtUrl = current?.onlineArtUrl,
                                            title = current?.title.orEmpty(),
                                            artist = current?.artist.orEmpty(),
                                            contentDescription = current?.title ?: "Обложка",
                                            modifier = Modifier.fillMaxSize(),
                                            cornerRadius = 18.dp,
                                            targetSizePx = 512,
                                        )
                                    }
                                }
                            }

                            NowPlayingCenterTab.LYRICS -> {
                                val lyricsProgress by progressFlow.collectAsStateWithLifecycle()
                                PlayerLyricsPanel(
                                    track = track,
                                    lyrics = activeLyrics,
                                    positionMs = lyricsProgress.positionMs,
                                    onSeekTo = onSeekTo,
                                    onAdjustOffset = { newOffset ->
                                        if (track != null && activeLyrics != null) {
                                            onUpdateLyricsOffset(track, activeLyrics, newOffset)
                                        }
                                    },
                                    onOpenEditor = { showLyricsEditor = true },
                                    onImportFile = { uri ->
                                        if (track != null) {
                                            onImportLyricsFile(track, uri) {}
                                        }
                                    },
                                    isSearchingOnline = isLyricsSearching,
                                    onSearchOnlineLyrics = if (track != null) {
                                        { onSearchOnlineLyrics(track) }
                                    } else {
                                        null
                                    },
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Title, Artist (clickable for both local & online), Favorite
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track?.title ?: "Трек не выбран",
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = track?.artist ?: "Выберите композицию из библиотеки",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (track != null) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = if (track != null) {
                                Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { onOpenArtist(track.artist) }
                            } else {
                                Modifier
                            },
                        )
                    }
                    if (track != null) {
                        IconButton(
                            onClick = { onToggleFavorite(track.id) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("full_player_favorite"),
                        ) {
                            Icon(
                                imageVector = if (track.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                contentDescription = "Избранное",
                                tint = if (track.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                if (isWaveContext && track != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        item {
                            FilterChip(
                                selected = false,
                                onClick = { onWaveFeedback(track, WaveFeedbackType.MORE_LIKE_THIS) },
                                leadingIcon = { Icon(Icons.Rounded.ThumbUp, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                label = { Text("Больше такого") },
                                modifier = Modifier.testTag("player_wave_more"),
                            )
                        }
                        item {
                            FilterChip(
                                selected = false,
                                onClick = { onWaveFeedback(track, WaveFeedbackType.LESS_LIKE_THIS) },
                                leadingIcon = { Icon(Icons.Rounded.ThumbDown, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                label = { Text("Меньше такого") },
                                modifier = Modifier.testTag("player_wave_less"),
                            )
                        }
                        item {
                            FilterChip(
                                selected = false,
                                onClick = { onWaveFeedback(track, WaveFeedbackType.BLOCKED_ARTIST) },
                                leadingIcon = { Icon(Icons.Rounded.VisibilityOff, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                label = { Text("Скрыть артиста") },
                                modifier = Modifier.testTag("player_wave_block_artist"),
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Seekbar + Timestamps (or Live Radio badge when streaming radio)
                if (track?.isLive == true) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary),
                                )
                                Text(
                                    text = if (playbackState.isPlaying) "ПРЯМОЙ ЭФИР" else "ЭФИР НА ПАУЗЕ",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                if (!track.licenseInfo.isNullOrBlank()) {
                                    Text(
                                        text = "• ${track.licenseInfo}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                } else {
                    FullPlayerSeekSection(
                        progressFlow = progressFlow,
                        fallbackDurationMs = durationMs,
                        onSeekTo = onSeekTo,
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Main Transport Controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onToggleShuffle,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("full_player_shuffle"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shuffle,
                            contentDescription = "Перемешивание",
                            tint = if (playbackState.shuffleEnabled) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }

                    IconButton(
                        onClick = onSkipPrevious,
                        modifier = Modifier
                            .size(52.dp)
                            .testTag("full_player_prev"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipPrevious,
                            contentDescription = "Предыдущая песня",
                            modifier = Modifier.size(34.dp),
                        )
                    }

                    Surface(
                        onClick = onTogglePlayPause,
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier
                            .size(68.dp)
                            .testTag("full_player_play_pause"),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (playbackState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (playbackState.isPlaying) "Пауза" else "Воспроизвести",
                                modifier = Modifier.size(34.dp),
                            )
                        }
                    }

                    IconButton(
                        onClick = onSkipNext,
                        modifier = Modifier
                            .size(52.dp)
                            .testTag("full_player_next"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = "Следующая песня",
                            modifier = Modifier.size(34.dp),
                        )
                    }

                    IconButton(
                        onClick = onCycleRepeat,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("full_player_repeat"),
                    ) {
                        Icon(
                            imageVector = if (playbackState.repeatMode == RepeatModeOption.ONE) {
                                Icons.Rounded.RepeatOne
                            } else {
                                Icons.Rounded.Repeat
                            },
                            contentDescription = "Повтор",
                            tint = if (playbackState.repeatMode != RepeatModeOption.OFF) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }

                if (showSpeedControl) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        tonalElevation = 2.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Rounded.Speed,
                                        contentDescription = "Скорость",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Скорость ${formatSpeedLabel(playbackState.playbackSpeed)}",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    FilterChip(
                                        selected = playbackState.preservePitch,
                                        onClick = { onPreservePitchChange(!playbackState.preservePitch) },
                                        label = { Text("Ровный тон", maxLines = 1) },
                                        modifier = Modifier.testTag("full_player_pitch_chip"),
                                    )
                                    if (abs(playbackState.playbackSpeed - 1.0f) > 0.01f) {
                                        TextButton(
                                            onClick = { onPlaybackSpeedChange(1.0f) },
                                            contentPadding = PaddingValues(horizontal = 8.dp),
                                            modifier = Modifier.testTag("full_player_speed_reset"),
                                        ) {
                                            Text("1.0x")
                                        }
                                    }
                                }
                            }
                            Slider(
                                value = playbackState.playbackSpeed.coerceIn(0.5f, 2.0f),
                                onValueChange = { raw ->
                                    val snapped = (raw * 20f).roundToInt() / 20f
                                    onPlaybackSpeedChange(snapped)
                                },
                                valueRange = 0.5f..2.0f,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("full_player_speed_slider"),
                            )
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                items(PLAYBACK_SPEED_PRESETS) { preset ->
                                    val selected = abs(playbackState.playbackSpeed - preset) < 0.02f
                                    FilterChip(
                                        selected = selected,
                                        onClick = { onPlaybackSpeedChange(preset) },
                                        label = {
                                            Text(
                                                text = formatSpeedLabel(preset),
                                                style = VybeMonoBody,
                                            )
                                        },
                                        modifier = Modifier.testTag("speed_chip_${formatSpeedLabel(preset)}"),
                                    )
                                }
                            }
                        }
                    }
                } else if (showVolumeControl) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = if (playbackState.volume <= 0.01f) {
                                Icons.Rounded.VolumeOff
                            } else {
                                Icons.AutoMirrored.Rounded.VolumeUp
                            },
                            contentDescription = "Громкость",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Slider(
                            value = playbackState.volume.coerceIn(0f, 1f),
                            onValueChange = onVolumeChange,
                            valueRange = 0f..1f,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("full_player_volume_slider"),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Bottom Utility Row: Текст, Очередь, Speed, Volume, EQ
                val isCustomSpeed = abs(playbackState.playbackSpeed - 1.0f) > 0.01f
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = {
                            centerTab = if (centerTab == NowPlayingCenterTab.LYRICS) {
                                NowPlayingCenterTab.COVER
                            } else {
                                NowPlayingCenterTab.LYRICS
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier.testTag("full_player_lyrics_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lyrics,
                            contentDescription = null,
                            tint = if (centerTab == NowPlayingCenterTab.LYRICS) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(19.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Текст",
                            maxLines = 1,
                            color = if (centerTab == NowPlayingCenterTab.LYRICS) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }

                    TextButton(
                        onClick = { showQueueSheet = true },
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier.testTag("full_player_queue_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                            contentDescription = null,
                            modifier = Modifier.size(19.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Очередь (${playbackState.queue.size})",
                            maxLines = 1,
                        )
                    }

                    Surface(
                        onClick = {
                            showSpeedControl = !showSpeedControl
                            if (showSpeedControl) showVolumeControl = false
                        },
                        shape = RoundedCornerShape(10.dp),
                        color = if (showSpeedControl || isCustomSpeed) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        },
                        contentColor = if (showSpeedControl || isCustomSpeed) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("full_player_speed_button"),
                    ) {
                        Text(
                            text = formatSpeedLabel(playbackState.playbackSpeed),
                            style = VybeMonoBody,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }

                    IconButton(
                        onClick = {
                            showVolumeControl = !showVolumeControl
                            if (showVolumeControl) showSpeedControl = false
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("full_player_volume_button"),
                    ) {
                        Icon(
                            imageVector = if (playbackState.volume <= 0.01f) {
                                Icons.Rounded.VolumeOff
                            } else {
                                Icons.AutoMirrored.Rounded.VolumeUp
                            },
                            contentDescription = "Громкость",
                            tint = if (showVolumeControl) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }

                    IconButton(
                        onClick = onOpenEqualizer,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("full_player_eq_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Equalizer,
                            contentDescription = "Эквалайзер",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FullPlayerSeekSection(
    progressFlow: StateFlow<PlaybackProgressState>,
    fallbackDurationMs: Long,
    onSeekTo: (Long) -> Unit,
) {
    val progressState by progressFlow.collectAsStateWithLifecycle()
    var isSeeking by remember { mutableStateOf(false) }
    var dragPositionMs by remember { mutableFloatStateOf(0f) }

    val durationMs = (progressState.durationMs.takeIf { it > 0L } ?: fallbackDurationMs).coerceAtLeast(1L)
    val displayPositionMs = if (isSeeking) dragPositionMs.toLong() else progressState.positionMs

    Slider(
        value = displayPositionMs.toFloat().coerceIn(0f, durationMs.toFloat()),
        onValueChange = {
            isSeeking = true
            dragPositionMs = it
        },
        onValueChangeFinished = {
            onSeekTo(dragPositionMs.toLong())
            isSeeking = false
        },
        valueRange = 0f..durationMs.toFloat(),
        colors = SliderDefaults.colors(
            thumbColor = MaterialTheme.colorScheme.primary,
            activeTrackColor = MaterialTheme.colorScheme.primary,
            inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("full_player_seekbar"),
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = Formatters.formatDuration(displayPositionMs),
            style = VybeMonoBody,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        progressState.sleepTimerRemainingMs?.let { sleepRemaining ->
            Text(
                text = "Сон: ${Formatters.formatDuration(sleepRemaining)}",
                style = VybeMonoBody,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Text(
            text = Formatters.formatDuration(durationMs),
            style = VybeMonoBody,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun QueueBottomSheetContent(
    queue: List<Track>,
    currentIndex: Int,
    onSelectIndex: (Int) -> Unit,
    onMoveUp: (Int) -> Unit,
    onMoveDown: (Int) -> Unit,
    onRemove: (Int) -> Unit,
    onClear: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text(
                    text = "Очередь воспроизведения",
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    text = Formatters.trackCountLabel(queue.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (queue.isNotEmpty()) {
                TextButton(onClick = onClear) {
                    Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Очистить")
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .height(420.dp),
        ) {
            itemsIndexed(
                items = queue,
                key = { idx, t -> "q_${idx}_${t.id}" },
                contentType = { _, _ -> "queue_item" },
            ) { index, item ->
                val isActive = index == currentIndex
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectIndex(index) }
                        .background(
                            if (isActive) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)
                            } else {
                                Color.Transparent
                            },
                        )
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TrackArtwork(
                        trackUri = item.contentUri,
                        albumArtUri = item.albumArtUri,
                        trackId = item.id,
                        customArtPath = item.customArtPath,
                        filePath = item.filePath,
                        onlineArtUrl = item.onlineArtUrl,
                        title = item.title,
                        artist = item.artist,
                        contentDescription = item.title,
                        modifier = Modifier.size(42.dp),
                        cornerRadius = 6.dp,
                        targetSizePx = 144,
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                            color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${item.artist} • ${Formatters.formatDuration(item.durationMs)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (index > 0) {
                        IconButton(
                            onClick = { onMoveUp(index) },
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ArrowUpward,
                                contentDescription = "Вверх",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    if (index < queue.lastIndex) {
                        IconButton(
                            onClick = { onMoveDown(index) },
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ArrowDownward,
                                contentDescription = "Вниз",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    IconButton(
                        onClick = { onRemove(index) },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Убрать из очереди",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}
