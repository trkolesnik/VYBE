package com.example.ui.tv

import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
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
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.FormatPill
import com.example.ui.components.TrackArtwork
import com.example.ui.lyrics.LyricsEditorDialog
import com.example.ui.lyrics.PlayerLyricsPanel
import com.example.ui.theme.LocalAnimationsEnabled
import com.example.ui.theme.VybeMonoBody
import com.example.util.Formatters
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class TvPlayerRightTab(val label: String) {
    LYRICS("Текст песни"),
    QUEUE("Очередь"),
}

private val TV_SPEED_STEPS = listOf(0.75f, 1.0f, 1.25f, 1.5f)

private fun formatTvSpeed(speed: Float): String {
    val rounded = (speed * 100f).roundToInt() / 100f
    return if (abs(rounded * 10f - (rounded * 10f).roundToInt()) < 0.01f) {
        String.format(Locale.US, "%.1fx", rounded)
    } else {
        String.format(Locale.US, "%.2fx", rounded)
    }
}

@Composable
fun TvPlayerScreen(
    playbackState: PlaybackUiState,
    progressFlow: StateFlow<PlaybackProgressState>,
    activeLyrics: TrackLyrics?,
    isLyricsSearching: Boolean,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleFavorite: (Long) -> Unit,
    onOpenArtist: (Track) -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onPlaybackSpeedChange: (Float) -> Unit,
    onSearchOnlineLyrics: (Track) -> Unit,
    onSaveLyrics: (Track, String, Long, LyricsSource) -> Unit,
    onUpdateLyricsOffset: (Track, TrackLyrics, Long) -> Unit,
    onImportLyricsFile: (Track, Uri, (Result<TrackLyrics>) -> Unit) -> Unit,
    onDeleteLyrics: (Track) -> Unit,
    onJumpToQueueIndex: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val track = playbackState.currentTrack
    if (track == null) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(32.dp),
            contentAlignment = Alignment.Center,
        ) {
            EmptyStatePanel(
                title = "Очередь пуста",
                subtitle = "Выберите любой трек или запустите «Моя волна» на главном экране.",
            )
        }
        return
    }

    val animationsEnabled = LocalAnimationsEnabled.current
    val primary = MaterialTheme.colorScheme.primary
    val bgColor = MaterialTheme.colorScheme.background
    val bgBrush = remember(primary, bgColor) {
        Brush.horizontalGradient(
            colors = listOf(
                primary.copy(alpha = 0.14f),
                bgColor,
            ),
        )
    }
    var rightTab by remember { mutableStateOf(TvPlayerRightTab.LYRICS) }
    var showLyricsEditor by remember { mutableStateOf(false) }

    val artworkScaleState = animateFloatAsState(
        targetValue = if (playbackState.isPlaying || !animationsEnabled) 1f else 0.94f,
        animationSpec = spring(stiffness = 380f),
        label = "tv_art_scale",
    )

    if (showLyricsEditor) {
        val editorProgress by progressFlow.collectAsStateWithLifecycle()
        val livePos = editorProgress.positionMs
        val liveDur = editorProgress.durationMs.coerceAtLeast(playbackState.durationMs.coerceAtLeast(1L))
        LyricsEditorDialog(
            track = track,
            initialLyrics = activeLyrics,
            positionMs = livePos,
            isPlaying = playbackState.isPlaying,
            onTogglePlayPause = onTogglePlayPause,
            onSeekBy = { delta -> onSeekTo((livePos + delta).coerceIn(0L, liveDur)) },
            onImportFile = { uri, cb -> onImportLyricsFile(track, uri, cb) },
            onSave = { raw, offset, source -> onSaveLyrics(track, raw, offset, source) },
            onDelete = { onDeleteLyrics(track) },
            onDismiss = { showLyricsEditor = false },
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bgBrush)
            .padding(24.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(28.dp),
        ) {
            // Left Pane: Cover Art + Info + Seek + Transport
            Column(
                modifier = Modifier
                    .weight(0.45f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val isLive = playbackState.isLive || track.isLive
                    FormatPill(
                        text = if (isLive) "В ЭФИРЕ • ${track.format}" else track.format.ifBlank { "MP3" },
                    )
                    Text(
                        text = playbackState.contextTitle.ifBlank { track.album },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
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
                        label = "tv_cover_crossfade",
                    ) { current ->
                        TrackArtwork(
                            trackUri = current.contentUri,
                            albumArtUri = current.albumArtUri,
                            trackId = current.id,
                            customArtPath = current.customArtPath,
                            filePath = current.filePath,
                            onlineArtUrl = current.onlineArtUrl,
                            title = current.title,
                            artist = current.artist,
                            contentDescription = current.title,
                            modifier = Modifier
                                .fillMaxHeight()
                                .aspectRatio(1f)
                                .graphicsLayer {
                                    val s = artworkScaleState.value
                                    scaleX = s
                                    scaleY = s
                                },
                            cornerRadius = 18.dp,
                            targetSizePx = 384,
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            var artistFocused by remember { mutableStateOf(false) }
                            Text(
                                text = track.artist,
                                style = MaterialTheme.typography.titleSmall,
                                color = if (artistFocused) MaterialTheme.colorScheme.onPrimary else primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (artistFocused) primary else Color.Transparent)
                                    .onFocusChanged { artistFocused = it.isFocused }
                                    .focusable()
                                    .clickable { onOpenArtist(track) }
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                            )
                        }
                        TvCircleActionButton(
                            icon = if (track.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = "Избранное",
                            tint = if (track.isFavorite) primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            onClick = { onToggleFavorite(track.id) },
                        )
                    }

                    if (playbackState.isLive || track.isLive) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = primary.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, primary.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Radio,
                                    contentDescription = null,
                                    tint = primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = if (playbackState.isPlaying) "ПРЯМОЙ ЭФИР" else "ЭФИР НА ПАУЗЕ",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = primary,
                                )
                                Spacer(modifier = Modifier.weight(1f))
                                Text(
                                    text = track.licenseInfo.orEmpty(),
                                    style = VybeMonoBody,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else {
                        TvProgressBarWithSeekKeys(
                            progressFlow = progressFlow,
                            fallbackDurationMs = track.durationMs,
                            onSeekTo = onSeekTo,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TvCircleActionButton(
                            icon = Icons.Rounded.Shuffle,
                            contentDescription = "Перемешать",
                            tint = if (playbackState.shuffleEnabled) primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            onClick = onToggleShuffle,
                        )
                        TvCircleActionButton(
                            icon = Icons.Rounded.SkipPrevious,
                            contentDescription = "Предыдущий трек",
                            onClick = onSkipPrevious,
                        )
                        TvPrimaryPlayButton(
                            isPlaying = playbackState.isPlaying,
                            onClick = onTogglePlayPause,
                        )
                        TvCircleActionButton(
                            icon = Icons.Rounded.SkipNext,
                            contentDescription = "Следующий трек",
                            onClick = onSkipNext,
                        )
                        TvCircleActionButton(
                            icon = if (playbackState.repeatMode == RepeatModeOption.ONE) {
                                Icons.Rounded.RepeatOne
                            } else {
                                Icons.Rounded.Repeat
                            },
                            contentDescription = "Повтор",
                            tint = if (playbackState.repeatMode != RepeatModeOption.OFF) primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            onClick = onCycleRepeat,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val nextSpeed = remember(playbackState.playbackSpeed) {
                            val idx = TV_SPEED_STEPS.indexOfFirst { abs(it - playbackState.playbackSpeed) < 0.05f }
                            if (idx == -1) 1.0f else TV_SPEED_STEPS[(idx + 1) % TV_SPEED_STEPS.size]
                        }
                        TvFocusablePill(
                            label = formatTvSpeed(playbackState.playbackSpeed),
                            selected = abs(playbackState.playbackSpeed - 1.0f) > 0.02f,
                            icon = Icons.Rounded.Speed,
                            onClick = { onPlaybackSpeedChange(nextSpeed) },
                        )
                        TvFocusablePill(
                            label = "Эквалайзер",
                            selected = false,
                            icon = Icons.Rounded.Equalizer,
                            onClick = onOpenEqualizer,
                        )
                        TvFocusablePill(
                            label = "Таймер",
                            selected = false,
                            icon = Icons.Rounded.Timer,
                            onClick = onOpenSleepTimer,
                        )
                    }
                }
            }

            // Right Pane: Switchable Lyrics / Queue
            Column(
                modifier = Modifier
                    .weight(0.55f)
                    .fillMaxHeight(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    TvFocusablePill(
                        label = TvPlayerRightTab.LYRICS.label,
                        selected = rightTab == TvPlayerRightTab.LYRICS,
                        icon = Icons.Rounded.Lyrics,
                        onClick = { rightTab = TvPlayerRightTab.LYRICS },
                    )
                    TvFocusablePill(
                        label = "${TvPlayerRightTab.QUEUE.label} (${playbackState.queue.size})",
                        selected = rightTab == TvPlayerRightTab.QUEUE,
                        icon = Icons.AutoMirrored.Rounded.QueueMusic,
                        onClick = { rightTab = TvPlayerRightTab.QUEUE },
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))

                when (rightTab) {
                    TvPlayerRightTab.LYRICS -> {
                        TvLyricsContainer(
                            track = track,
                            activeLyrics = activeLyrics,
                            progressFlow = progressFlow,
                            isLyricsSearching = isLyricsSearching,
                            onSeekTo = onSeekTo,
                            onUpdateLyricsOffset = onUpdateLyricsOffset,
                            onOpenEditor = { showLyricsEditor = true },
                            onImportLyricsFile = onImportLyricsFile,
                            onSearchOnlineLyrics = onSearchOnlineLyrics,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    TvPlayerRightTab.QUEUE -> {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 16.dp),
                        ) {
                            itemsIndexed(
                                items = playbackState.queue,
                                key = { idx, item -> "tv_q_${idx}_${item.id}" },
                                contentType = { _, _ -> "tv_queue_track" },
                            ) { index, item ->
                                TvFocusableTrackRow(
                                    track = item,
                                    isCurrentTrack = index == playbackState.currentIndex,
                                    isPlaying = playbackState.isPlaying,
                                    onClick = { onJumpToQueueIndex(index) },
                                    onToggleFavorite = { onToggleFavorite(item.id) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvLyricsContainer(
    track: Track,
    activeLyrics: TrackLyrics?,
    progressFlow: StateFlow<PlaybackProgressState>,
    isLyricsSearching: Boolean,
    onSeekTo: (Long) -> Unit,
    onUpdateLyricsOffset: (Track, TrackLyrics, Long) -> Unit,
    onOpenEditor: () -> Unit,
    onImportLyricsFile: (Track, Uri, (Result<TrackLyrics>) -> Unit) -> Unit,
    onSearchOnlineLyrics: (Track) -> Unit,
    modifier: Modifier = Modifier,
) {
    val progress by progressFlow.collectAsStateWithLifecycle()
    PlayerLyricsPanel(
        track = track,
        lyrics = activeLyrics,
        positionMs = progress.positionMs,
        onSeekTo = onSeekTo,
        onAdjustOffset = { newOffset ->
            if (activeLyrics != null) {
                onUpdateLyricsOffset(track, activeLyrics, newOffset)
            }
        },
        onOpenEditor = onOpenEditor,
        onImportFile = { uri -> onImportLyricsFile(track, uri) {} },
        isSearchingOnline = isLyricsSearching,
        onSearchOnlineLyrics = { onSearchOnlineLyrics(track) },
        modifier = modifier.fillMaxSize(),
    )
}

@Composable
private fun TvProgressBarWithSeekKeys(
    progressFlow: StateFlow<PlaybackProgressState>,
    fallbackDurationMs: Long,
    onSeekTo: (Long) -> Unit,
) {
    val progressState by progressFlow.collectAsStateWithLifecycle()
    val durationMs = (progressState.durationMs.takeIf { it > 0L } ?: fallbackDurationMs).coerceAtLeast(1L)
    val posMs = progressState.positionMs.coerceIn(0L, durationMs)
    val fraction = (posMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    var isFocused by remember { mutableStateOf(false) }
    val primary = MaterialTheme.colorScheme.primary

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (isFocused) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent)
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) {
                    when (event.key) {
                        Key.DirectionLeft -> {
                            onSeekTo((posMs - 10_000L).coerceAtLeast(0L))
                            true
                        }
                        Key.DirectionRight -> {
                            onSeekTo((posMs + 10_000L).coerceAtMost(durationMs))
                            true
                        }
                        else -> false
                    }
                } else {
                    false
                }
            }
            .padding(horizontal = 6.dp, vertical = 4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Replay10,
                contentDescription = "-10с",
                tint = if (isFocused) primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .size(18.dp)
                    .clickable { onSeekTo((posMs - 10_000L).coerceAtLeast(0L)) },
            )
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier
                    .weight(1f)
                    .height(if (isFocused) 7.dp else 5.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            )
            Icon(
                imageVector = Icons.Rounded.Forward10,
                contentDescription = "+10с",
                tint = if (isFocused) primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .size(18.dp)
                    .clickable { onSeekTo((posMs + 10_000L).coerceAtMost(durationMs)) },
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = Formatters.formatDuration(posMs),
                style = VybeMonoBody,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            progressState.sleepTimerRemainingMs?.let { sleep ->
                Text(
                    text = "Сон: ${Formatters.formatDuration(sleep)}",
                    style = VybeMonoBody,
                    color = primary,
                )
            }
            Text(
                text = Formatters.formatDuration(durationMs),
                style = VybeMonoBody,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TvCircleActionButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    tint: Color = MaterialTheme.colorScheme.onSurface,
) {
    val animationsEnabled = LocalAnimationsEnabled.current
    var isFocused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (isFocused && animationsEnabled) 1.12f else 1f,
        animationSpec = spring(stiffness = 480f),
        label = "tv_btn_scale",
    )
    val primary = MaterialTheme.colorScheme.primary
    Surface(
        modifier = Modifier
            .size(48.dp)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .onFocusChanged { isFocused = it.isFocused }
            .clip(CircleShape)
            .focusable()
            .clickable(onClick = onClick),
        shape = CircleShape,
        color = if (isFocused) primary.copy(alpha = 0.2f) else Color.Transparent,
        border = if (isFocused) BorderStroke(2.dp, primary) else null,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(26.dp),
            )
        }
    }
}

@Composable
private fun TvPrimaryPlayButton(
    isPlaying: Boolean,
    onClick: () -> Unit,
) {
    val animationsEnabled = LocalAnimationsEnabled.current
    var isFocused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (isFocused && animationsEnabled) 1.1f else 1f,
        animationSpec = spring(stiffness = 460f),
        label = "tv_play_scale",
    )
    Surface(
        modifier = Modifier
            .size(62.dp)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .onFocusChanged { isFocused = it.isFocused }
            .clip(CircleShape)
            .focusable()
            .clickable(onClick = onClick),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        border = if (isFocused) BorderStroke(3.dp, MaterialTheme.colorScheme.onPrimary) else null,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (isPlaying) "Пауза" else "Воспроизвести",
                modifier = Modifier.size(34.dp),
            )
        }
    }
}
