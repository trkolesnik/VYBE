package com.example.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import com.example.domain.model.Track
import com.example.ui.theme.LocalAnimationsEnabled
import com.example.util.TrackArtworkRequest

private val Shape8Dp = RoundedCornerShape(8.dp)
private val Shape10Dp = RoundedCornerShape(10.dp)
private val Shape12Dp = RoundedCornerShape(12.dp)
private val Shape16Dp = RoundedCornerShape(16.dp)
private val Shape18Dp = RoundedCornerShape(18.dp)
private val Shape20Dp = RoundedCornerShape(20.dp)

@Composable
private fun rememberCornerShape(cornerRadius: Dp): Shape = when (cornerRadius) {
    0.dp -> RectangleShape
    8.dp -> Shape8Dp
    10.dp -> Shape10Dp
    12.dp -> Shape12Dp
    16.dp -> Shape16Dp
    18.dp -> Shape18Dp
    20.dp -> Shape20Dp
    else -> remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
}

@Immutable
private class VybeArtworkPlaceholderPainter(
    private val surfaceColor: Color,
    private val elevatedColor: Color,
    private val subtleRing: Color,
    private val ringAccent: Color,
    private val waveAccent: Color,
) : Painter() {
    override val intrinsicSize: Size = Size.Unspecified

    override fun DrawScope.onDraw() {
        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(elevatedColor, surfaceColor),
                start = Offset.Zero,
                end = Offset(size.width, size.height),
            ),
        )
        val minDim = size.minDimension
        if (minDim <= 0f) return
        val center = Offset(size.width / 2f, size.height / 2f)
        val w = minDim * 0.26f
        val h = minDim * 0.18f
        val path = Path().apply {
            moveTo(center.x - w * 0.72f, center.y - h * 0.35f)
            lineTo(center.x - w * 0.22f, center.y + h * 0.55f)
            lineTo(center.x + w * 0.06f, center.y - h * 0.52f)
            lineTo(center.x + w * 0.34f, center.y + h * 0.38f)
            lineTo(center.x + w * 0.72f, center.y - h * 0.35f)
        }
        drawCircle(
            color = subtleRing,
            radius = minDim * 0.34f,
            center = center,
            style = Stroke(width = (minDim * 0.02f).coerceAtLeast(1f)),
        )
        drawCircle(
            color = ringAccent,
            radius = minDim * 0.22f,
            center = center,
            style = Stroke(width = (minDim * 0.018f).coerceAtLeast(1f)),
        )
        drawPath(
            path = path,
            color = waveAccent,
            style = Stroke(
                width = (minDim * 0.045f).coerceIn(1.5f, 5f),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
    }
}

@Composable
private fun rememberVybePlaceholderPainter(): Painter {
    val surfaceColor = MaterialTheme.colorScheme.surfaceContainer
    val elevatedColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val accent = MaterialTheme.colorScheme.primary
    val subtleRing = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.14f)
    return remember(surfaceColor, elevatedColor, accent, subtleRing) {
        VybeArtworkPlaceholderPainter(
            surfaceColor = surfaceColor,
            elevatedColor = elevatedColor,
            subtleRing = subtleRing,
            ringAccent = accent.copy(alpha = 0.22f),
            waveAccent = accent.copy(alpha = 0.85f),
        )
    }
}

@Composable
fun TrackArtwork(
    trackUri: String?,
    albumArtUri: String?,
    trackId: Long,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 10.dp,
    showBorder: Boolean = true,
    customArtPath: String? = null,
    filePath: String? = null,
    onlineArtUrl: String? = null,
    title: String = "",
    artist: String = "",
    targetSizePx: Int = 256,
) {
    val context = LocalContext.current
    val animationsEnabled = LocalAnimationsEnabled.current
    val shape = rememberCornerShape(cornerRadius)
    val outlineColor = MaterialTheme.colorScheme.outlineVariant

    val containerModifier = modifier
        .clip(shape)
        .then(
            if (showBorder) {
                Modifier.border(
                    width = 0.75.dp,
                    color = outlineColor,
                    shape = shape,
                )
            } else {
                Modifier
            },
        )

    val placeholderPainter = rememberVybePlaceholderPainter()

    if (trackUri.isNullOrBlank() && customArtPath.isNullOrBlank() && onlineArtUrl.isNullOrBlank()) {
        Image(
            painter = placeholderPainter,
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = containerModifier,
        )
        return
    }

    val safeTargetPx = targetSizePx.coerceIn(96, 768)
    val crossfadeDuration = if (animationsEnabled && safeTargetPx > 256) 180 else 0
    val request = remember(
        trackUri,
        albumArtUri,
        trackId,
        customArtPath,
        filePath,
        onlineArtUrl,
        title,
        artist,
        crossfadeDuration,
        safeTargetPx,
    ) {
        ImageRequest.Builder(context)
            .data(
                TrackArtworkRequest(
                    trackUri = trackUri.orEmpty(),
                    albumArtUri = albumArtUri,
                    trackId = trackId,
                    customArtPath = customArtPath,
                    filePath = filePath,
                    onlineArtUrl = onlineArtUrl,
                    title = title,
                    artist = artist,
                ),
            )
            .size(safeTargetPx, safeTargetPx)
            .precision(Precision.INEXACT)
            .crossfade(crossfadeDuration)
            .build()
    }

    AsyncImage(
        model = request,
        placeholder = placeholderPainter,
        error = placeholderPainter,
        fallback = placeholderPainter,
        contentDescription = contentDescription,
        contentScale = ContentScale.Crop,
        modifier = containerModifier,
    )
}

@Composable
fun VybeArtworkPlaceholder(
    modifier: Modifier = Modifier,
    isFavoritesStyle: Boolean = false,
) {
    val surfaceColor = MaterialTheme.colorScheme.surfaceContainer
    val elevatedColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val accent = MaterialTheme.colorScheme.primary
    val subtleRing = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.14f)

    Box(
        modifier = modifier.background(
            brush = remember(surfaceColor, elevatedColor, accent, isFavoritesStyle) {
                Brush.linearGradient(
                    colors = if (isFavoritesStyle) {
                        listOf(
                            accent.copy(alpha = 0.24f),
                            elevatedColor,
                            surfaceColor,
                        )
                    } else {
                        listOf(elevatedColor, surfaceColor)
                    },
                )
            },
        ),
        contentAlignment = Alignment.Center,
    ) {
        if (isFavoritesStyle) {
            Icon(
                imageVector = Icons.Rounded.Favorite,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.fillMaxSize(0.42f),
            )
        } else {
            Spacer(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val minDim = size.minDimension
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val w = minDim * 0.26f
                        val h = minDim * 0.18f
                        val path = Path().apply {
                            moveTo(center.x - w * 0.72f, center.y - h * 0.35f)
                            lineTo(center.x - w * 0.22f, center.y + h * 0.55f)
                            lineTo(center.x + w * 0.06f, center.y - h * 0.52f)
                            lineTo(center.x + w * 0.34f, center.y + h * 0.38f)
                            lineTo(center.x + w * 0.72f, center.y - h * 0.35f)
                        }
                        val outerStroke = Stroke(width = (minDim * 0.02f).coerceAtLeast(1f))
                        val innerStroke = Stroke(width = (minDim * 0.018f).coerceAtLeast(1f))
                        val waveStroke = Stroke(
                            width = (minDim * 0.045f).coerceIn(1.5f, 5f),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        )
                        val ringAccent = accent.copy(alpha = 0.22f)
                        val waveAccent = accent.copy(alpha = 0.85f)

                        onDrawBehind {
                            drawCircle(
                                color = subtleRing,
                                radius = minDim * 0.34f,
                                center = center,
                                style = outerStroke,
                            )
                            drawCircle(
                                color = ringAccent,
                                radius = minDim * 0.22f,
                                center = center,
                                style = innerStroke,
                            )
                            drawPath(
                                path = path,
                                color = waveAccent,
                                style = waveStroke,
                            )
                        }
                    },
            )
        }
    }
}

@Composable
fun PlaylistCoverArtwork(
    tracks: List<Track>,
    isSystemFavorites: Boolean,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 12.dp,
    customArtPath: String? = null,
) {
    val shape = rememberCornerShape(cornerRadius)
    val distinctTracks = remember(tracks) {
        tracks.distinctBy { "${it.albumId}_${it.contentUri}" }.take(4)
    }

    Box(
        modifier = modifier
            .clip(shape)
            .border(0.75.dp, MaterialTheme.colorScheme.outlineVariant, shape),
    ) {
        when {
            !customArtPath.isNullOrBlank() -> {
                TrackArtwork(
                    trackUri = null,
                    albumArtUri = null,
                    trackId = -customArtPath.hashCode().toLong(),
                    customArtPath = customArtPath,
                    contentDescription = contentDescription,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 0.dp,
                    showBorder = false,
                    targetSizePx = 192,
                )
            }

            distinctTracks.isEmpty() -> {
                VybeArtworkPlaceholder(
                    modifier = Modifier.fillMaxSize(),
                    isFavoritesStyle = isSystemFavorites,
                )
            }

            distinctTracks.size < 4 -> {
                val first = distinctTracks.first()
                TrackArtwork(
                    trackUri = first.contentUri,
                    albumArtUri = first.albumArtUri,
                    trackId = first.id,
                    customArtPath = first.customArtPath,
                    filePath = first.filePath,
                    onlineArtUrl = first.onlineArtUrl,
                    title = first.title,
                    artist = first.artist,
                    contentDescription = contentDescription,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 0.dp,
                    showBorder = false,
                    targetSizePx = 192,
                )
            }

            else -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    ) {
                        TrackArtwork(
                            trackUri = distinctTracks[0].contentUri,
                            albumArtUri = distinctTracks[0].albumArtUri,
                            trackId = distinctTracks[0].id,
                            customArtPath = distinctTracks[0].customArtPath,
                            filePath = distinctTracks[0].filePath,
                            onlineArtUrl = distinctTracks[0].onlineArtUrl,
                            title = distinctTracks[0].title,
                            artist = distinctTracks[0].artist,
                            contentDescription = null,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            cornerRadius = 0.dp,
                            showBorder = false,
                            targetSizePx = 96,
                        )
                        TrackArtwork(
                            trackUri = distinctTracks[1].contentUri,
                            albumArtUri = distinctTracks[1].albumArtUri,
                            trackId = distinctTracks[1].id,
                            customArtPath = distinctTracks[1].customArtPath,
                            filePath = distinctTracks[1].filePath,
                            onlineArtUrl = distinctTracks[1].onlineArtUrl,
                            title = distinctTracks[1].title,
                            artist = distinctTracks[1].artist,
                            contentDescription = null,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            cornerRadius = 0.dp,
                            showBorder = false,
                            targetSizePx = 96,
                        )
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    ) {
                        TrackArtwork(
                            trackUri = distinctTracks[2].contentUri,
                            albumArtUri = distinctTracks[2].albumArtUri,
                            trackId = distinctTracks[2].id,
                            customArtPath = distinctTracks[2].customArtPath,
                            filePath = distinctTracks[2].filePath,
                            onlineArtUrl = distinctTracks[2].onlineArtUrl,
                            title = distinctTracks[2].title,
                            artist = distinctTracks[2].artist,
                            contentDescription = null,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            cornerRadius = 0.dp,
                            showBorder = false,
                            targetSizePx = 96,
                        )
                        TrackArtwork(
                            trackUri = distinctTracks[3].contentUri,
                            albumArtUri = distinctTracks[3].albumArtUri,
                            trackId = distinctTracks[3].id,
                            customArtPath = distinctTracks[3].customArtPath,
                            filePath = distinctTracks[3].filePath,
                            onlineArtUrl = distinctTracks[3].onlineArtUrl,
                            title = distinctTracks[3].title,
                            artist = distinctTracks[3].artist,
                            contentDescription = null,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            cornerRadius = 0.dp,
                            showBorder = false,
                            targetSizePx = 96,
                        )
                    }
                }
            }
        }
    }
}
