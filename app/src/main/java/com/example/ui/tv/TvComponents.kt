package com.example.ui.tv

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.model.PlaybackProgressState
import com.example.domain.model.Track
import com.example.ui.components.FormatPill
import com.example.ui.components.MiniPlayingBars
import com.example.ui.components.TrackArtwork
import com.example.ui.theme.LocalAnimationsEnabled
import com.example.util.Formatters
import kotlinx.coroutines.flow.StateFlow

enum class TvDestination(val label: String) {
    HOME("Главная"),
    LIBRARY("Библиотека"),
    ONLINE("Онлайн"),
    SEARCH("Поиск"),
    PLAYER("Плеер"),
    SETTINGS("Настройки"),
}

data class TvNavItem(
    val destination: TvDestination,
    val label: String,
    val icon: ImageVector,
)

private val TvCardDefaultShape = RoundedCornerShape(14.dp)
private val TvPillShape = RoundedCornerShape(22.dp)
private val TvTrackRowShape = RoundedCornerShape(12.dp)
private val TvTrackThumbShape = RoundedCornerShape(8.dp)
private val TvProgressShape = RoundedCornerShape(2.dp)

@Composable
fun TvFocusableCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = TvCardDefaultShape,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainer,
    focusedContainerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    focusedScale: Float = 1.035f,
    content: @Composable ColumnScope.(isFocused: Boolean) -> Unit,
) {
    val animationsEnabled = LocalAnimationsEnabled.current
    var isFocused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (isFocused && animationsEnabled) focusedScale else 1f,
        animationSpec = spring(stiffness = 460f, dampingRatio = 0.8f),
        label = "tv_card_scale",
    )
    val primary = MaterialTheme.colorScheme.primary

    Surface(
        modifier = modifier
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .onFocusChanged { isFocused = it.isFocused || it.hasFocus }
            .clip(shape)
            .focusable()
            .clickable(onClick = onClick),
        shape = shape,
        color = if (isFocused) focusedContainerColor else containerColor,
        border = if (isFocused) {
            BorderStroke(2.5.dp, primary)
        } else {
            BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant)
        },
        tonalElevation = if (isFocused) 4.dp else 1.dp,
    ) {
        Column {
            content(isFocused)
        }
    }
}

@Composable
fun TvFocusablePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
) {
    val animationsEnabled = LocalAnimationsEnabled.current
    var isFocused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (isFocused && animationsEnabled) 1.05f else 1f,
        animationSpec = spring(stiffness = 480f, dampingRatio = 0.8f),
        label = "tv_pill_scale",
    )
    val primary = MaterialTheme.colorScheme.primary
    val bg = when {
        selected -> primary
        isFocused -> MaterialTheme.colorScheme.surfaceContainerHigh
        else -> MaterialTheme.colorScheme.surfaceContainer
    }
    val fg = when {
        selected -> MaterialTheme.colorScheme.onPrimary
        else -> MaterialTheme.colorScheme.onSurface
    }

    Surface(
        modifier = modifier
            .height(44.dp)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .onFocusChanged { isFocused = it.isFocused }
            .clip(TvPillShape)
            .focusable()
            .clickable(onClick = onClick),
        shape = TvPillShape,
        color = bg,
        contentColor = fg,
        border = if (isFocused) {
            BorderStroke(2.5.dp, if (selected) MaterialTheme.colorScheme.onPrimary else primary)
        } else {
            BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant)
        },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (icon != null) {
                Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(18.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected || isFocused) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun TvFocusableTrackRow(
    track: Track,
    isCurrentTrack: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val animationsEnabled = LocalAnimationsEnabled.current
    var isFocused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (isFocused && animationsEnabled) 1.018f else 1f,
        animationSpec = spring(stiffness = 480f, dampingRatio = 0.85f),
        label = "tv_track_row_scale",
    )
    val primary = MaterialTheme.colorScheme.primary

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .onFocusChanged { isFocused = it.isFocused || it.hasFocus }
            .clip(TvTrackRowShape)
            .focusable()
            .clickable(onClick = onClick),
        shape = TvTrackRowShape,
        color = when {
            isFocused -> MaterialTheme.colorScheme.surfaceContainerHigh
            isCurrentTrack -> primary.copy(alpha = 0.12f)
            else -> MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.72f)
        },
        border = if (isFocused) {
            BorderStroke(2.dp, primary)
        } else {
            BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(contentAlignment = Alignment.Center) {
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
                    modifier = Modifier.size(50.dp),
                    cornerRadius = 8.dp,
                    targetSizePx = 144,
                )
                if (isCurrentTrack) {
                    Box(
                        modifier = Modifier
                            .size(50.dp)
                            .clip(TvTrackThumbShape)
                            .background(Color.Black.copy(alpha = 0.52f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isPlaying) {
                            MiniPlayingBars(color = primary)
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = primary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (isCurrentTrack) primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FormatPill(text = if (track.isLive) "ЭФИР" else track.format.ifBlank { "MP3" })
                    val subtitleText = remember(track.artist, track.durationMs, track.isLive) {
                        buildString {
                            append(track.artist)
                            if (!track.isLive && track.durationMs > 0L) {
                                append(" • ")
                                append(Formatters.formatDuration(track.durationMs))
                            }
                        }
                    }
                    Text(
                        text = subtitleText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))
            var favFocused by remember { mutableStateOf(false) }
            Surface(
                modifier = Modifier
                    .size(44.dp)
                    .onFocusChanged { favFocused = it.isFocused }
                    .clip(CircleShape)
                    .focusable()
                    .clickable(onClick = onToggleFavorite),
                shape = CircleShape,
                color = if (favFocused) primary.copy(alpha = 0.2f) else Color.Transparent,
                border = if (favFocused) BorderStroke(2.dp, primary) else null,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (track.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = "Избранное",
                        tint = if (track.isFavorite) primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun TvNavigationSidebar(
    items: List<TvNavItem>,
    selectedDestination: TvDestination,
    currentTrack: Track?,
    isPlaying: Boolean,
    progressFlow: StateFlow<PlaybackProgressState>,
    onSelectDestination: (TvDestination) -> Unit,
    onTogglePlayPause: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 228.dp,
) {
    val primary = MaterialTheme.colorScheme.primary
    Surface(
        modifier = modifier
            .width(width)
            .fillMaxHeight(),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .padding(horizontal = 14.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = primary,
                        modifier = Modifier.size(24.dp),
                    )
                    Column {
                        Text(
                            text = "VYBE TV",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Music Edition",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                items.forEach { item ->
                    val selected = selectedDestination == item.destination
                    var focused by remember { mutableStateOf(false) }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .onFocusChanged { focused = it.isFocused }
                            .clip(TvTrackRowShape)
                            .focusable()
                            .clickable { onSelectDestination(item.destination) },
                        shape = TvTrackRowShape,
                        color = when {
                            selected -> primary.copy(alpha = 0.18f)
                            focused -> MaterialTheme.colorScheme.surfaceContainerHigh
                            else -> Color.Transparent
                        },
                        border = if (focused) BorderStroke(2.dp, primary) else null,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = item.icon,
                                contentDescription = item.label,
                                tint = if (selected || focused) primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(21.dp),
                            )
                            Text(
                                text = item.label,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) primary else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            if (currentTrack != null) {
                TvFocusableCard(
                    onClick = { onSelectDestination(TvDestination.PLAYER) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            TrackArtwork(
                                trackUri = currentTrack.contentUri,
                                albumArtUri = currentTrack.albumArtUri,
                                trackId = currentTrack.id,
                                customArtPath = currentTrack.customArtPath,
                                filePath = currentTrack.filePath,
                                onlineArtUrl = currentTrack.onlineArtUrl,
                                title = currentTrack.title,
                                artist = currentTrack.artist,
                                contentDescription = currentTrack.title,
                                modifier = Modifier.size(40.dp),
                                cornerRadius = 8.dp,
                                targetSizePx = 128,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = currentTrack.title,
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = currentTrack.artist,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Icon(
                                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = primary,
                                modifier = Modifier
                                    .size(20.dp)
                                    .clickable(onClick = onTogglePlayPause),
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        TvSidebarMiniProgress(
                            progressFlow = progressFlow,
                            fallbackDurationMs = currentTrack.durationMs,
                            isLive = currentTrack.isLive,
                            isPlaying = isPlaying,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TvSidebarMiniProgress(
    progressFlow: StateFlow<PlaybackProgressState>,
    fallbackDurationMs: Long,
    isLive: Boolean = false,
    isPlaying: Boolean = false,
) {
    if (isLive) {
        LinearProgressIndicator(
            progress = { if (isPlaying) 1f else 0.35f },
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(TvProgressShape),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.outlineVariant,
        )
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
            .height(3.dp)
            .clip(TvProgressShape),
        color = MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.outlineVariant,
    )
}
