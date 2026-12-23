package com.example.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.DownloadRecord
import com.example.domain.model.DownloadStatus
import com.example.domain.model.Track
import com.example.ui.theme.LocalAnimationsEnabled
import com.example.ui.theme.VybeMonoBody
import com.example.util.Formatters

private val TrackThumbShape = RoundedCornerShape(8.dp)
private val FormatPillShape = RoundedCornerShape(4.dp)
private val BarShape = RoundedCornerShape(1.5.dp)
private val BottomOrigin = TransformOrigin(0.5f, 1f)

@Composable
fun TrackListItem(
    track: Track,
    isCurrentTrack: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onShowDetails: () -> Unit,
    modifier: Modifier = Modifier,
    downloadRecord: DownloadRecord? = null,
    onDownloadClick: (() -> Unit)? = null,
    extraMenuActions: (@Composable (dismiss: () -> Unit) -> Unit)? = null,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val primaryColor = MaterialTheme.colorScheme.primary

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .background(
                    if (isCurrentTrack) {
                        primaryColor.copy(alpha = 0.08f)
                    } else {
                        Color.Transparent
                    },
                )
                .padding(horizontal = 16.dp, vertical = 10.dp),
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
                    modifier = Modifier.size(48.dp),
                    cornerRadius = 8.dp,
                    targetSizePx = 144,
                )
                if (isCurrentTrack) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(TrackThumbShape)
                            .background(Color.Black.copy(alpha = 0.52f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isPlaying) {
                            MiniPlayingBars(color = primaryColor)
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = primaryColor,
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
                    color = if (isCurrentTrack) primaryColor else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val formatText = remember(track.isOnline, track.sourceName, track.format, track.isDownloadable) {
                        when {
                            track.isOnline && track.sourceName.contains("Hitmos", ignoreCase = true) ->
                                track.format.ifBlank { "MP3" }
                            track.isOnline && track.isDownloadable -> "CC • ${track.format}"
                            else -> track.format
                        }
                    }
                    FormatPill(text = formatText)
                    val subtitle = remember(track.artist, track.durationMs, track.isOnline, track.sourceName) {
                        buildString {
                            append(track.artist)
                            if (track.durationMs > 0L) {
                                append(" • ")
                                append(Formatters.formatDuration(track.durationMs))
                            }
                            if (track.isOnline) {
                                append(" • ")
                                append(track.sourceName)
                            }
                        }
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            if (track.isDownloadable && onDownloadClick != null) {
                val dlStatus = downloadRecord?.status
                IconButton(
                    onClick = onDownloadClick,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("track_download_${track.id}"),
                ) {
                    when (dlStatus) {
                        DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING -> {
                            CircularProgressIndicator(
                                progress = {
                                    (downloadRecord.progressPercent.coerceIn(5, 100)) / 100f
                                },
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = primaryColor,
                            )
                        }
                        DownloadStatus.COMPLETED -> {
                            Icon(
                                imageVector = Icons.Rounded.DownloadDone,
                                contentDescription = "Скачано",
                                tint = primaryColor,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        else -> {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = "Скачать трек",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }

            IconButton(
                onClick = onToggleFavorite,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("track_favorite_${track.id}"),
            ) {
                Icon(
                    imageVector = if (track.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = if (track.isFavorite) "Убрать из избранного" else "Добавить в избранное",
                    tint = if (track.isFavorite) primaryColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }

            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("track_more_${track.id}"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "Действия с треком",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
                if (menuExpanded) {
                    DropdownMenu(
                        expanded = true,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("Играть следующим") },
                            onClick = {
                                menuExpanded = false
                                onPlayNext()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Добавить в очередь") },
                            onClick = {
                                menuExpanded = false
                                onAddToQueue()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Добавить в плейлист") },
                            onClick = {
                                menuExpanded = false
                                onAddToPlaylist()
                            },
                        )
                        if (track.isDownloadable && onDownloadClick != null) {
                            DropdownMenuItem(
                                text = { Text("Скачать трек") },
                                onClick = {
                                    menuExpanded = false
                                    onDownloadClick()
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("О файле") },
                            onClick = {
                                menuExpanded = false
                                onShowDetails()
                            },
                        )
                        extraMenuActions?.invoke { menuExpanded = false }
                    }
                }
            }
        }
        HorizontalDivider(
            modifier = Modifier.padding(start = 78.dp, end = 16.dp),
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
        )
    }
}

@Composable
fun FormatPill(
    text: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = FormatPillShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
        )
    }
}

@Composable
fun MiniPlayingBars(
    color: Color,
    modifier: Modifier = Modifier,
) {
    val animationsEnabled = LocalAnimationsEnabled.current
    if (!animationsEnabled) {
        Row(
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Box(Modifier.width(3.dp).height(10.dp).background(color, RoundedCornerShape(1.5.dp)))
            Box(Modifier.width(3.dp).height(16.dp).background(color, RoundedCornerShape(1.5.dp)))
            Box(Modifier.width(3.dp).height(12.dp).background(color, RoundedCornerShape(1.5.dp)))
        }
        return
    }

    val transition = rememberInfiniteTransition(label = "eq_bars")
    val bar1State = transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(420), RepeatMode.Reverse),
        label = "bar1",
    )
    val bar2State = transition.animateFloat(
        initialValue = 0.9f,
        targetValue = 0.3f,
        animationSpec = infiniteRepeatable(tween(360), RepeatMode.Reverse),
        label = "bar2",
    )
    val bar3State = transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(tween(500), RepeatMode.Reverse),
        label = "bar3",
    )

    Row(
        modifier = modifier.height(16.dp),
        horizontalArrangement = Arrangement.spacedBy(2.5.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .fillMaxHeight()
                .graphicsLayer {
                    scaleY = bar1State.value
                    transformOrigin = BottomOrigin
                }
                .background(color, BarShape),
        )
        Box(
            modifier = Modifier
                .width(3.dp)
                .fillMaxHeight()
                .graphicsLayer {
                    scaleY = bar2State.value
                    transformOrigin = BottomOrigin
                }
                .background(color, BarShape),
        )
        Box(
            modifier = Modifier
                .width(3.dp)
                .fillMaxHeight()
                .graphicsLayer {
                    scaleY = bar3State.value
                    transformOrigin = BottomOrigin
                }
                .background(color, BarShape),
        )
    }
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    actionText: String? = null,
    onActionClick: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = VybeMonoBody,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (actionText != null && onActionClick != null) {
            Text(
                text = actionText,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onActionClick)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
fun EmptyStatePanel(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Rounded.MusicNote,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.size(64.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(30.dp),
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (actionLabel != null && onAction != null) {
            Spacer(modifier = Modifier.height(18.dp))
            Button(
                onClick = onAction,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) {
                Text(
                    text = actionLabel,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}
