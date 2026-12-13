package com.example.ui.details

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.net.Uri
import com.example.domain.model.AlbumGroup
import com.example.domain.model.ArtistGroup
import com.example.domain.model.Track
import com.example.ui.components.SectionHeader
import com.example.ui.components.TrackArtwork
import com.example.ui.components.TrackListItem
import com.example.util.Formatters

@Composable
fun AlbumDetailScreen(
    album: AlbumGroup,
    currentTrackId: Long?,
    isPlaying: Boolean,
    onBack: () -> Unit,
    onOpenArtist: (String) -> Unit,
    onPlayTracks: (List<Track>, Int, Boolean, String) -> Unit,
    onChangeAlbumCover: (Long, Uri) -> Unit,
    onResetAlbumCover: (Long) -> Unit,
    onToggleFavorite: (Long) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onShowDetails: (Track) -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)

    var menuOpen by remember { mutableStateOf(false) }

    val coverPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            onChangeAlbumCover(album.id, uri)
        }
    }

    val totalDurationMs = remember(album.tracks) { album.tracks.sumOf { it.durationMs } }
    val effectiveCustomCover = album.customArtPath ?: album.sampleTrack.customArtPath

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("album_detail_back"),
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Назад")
            }

            Box {
                IconButton(
                    onClick = { menuOpen = true },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("album_detail_menu"),
                ) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "Действия с альбомом")
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("Сменить обложку альбома") },
                        leadingIcon = { Icon(Icons.Rounded.Image, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            coverPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                    )
                    if (!album.customArtPath.isNullOrBlank()) {
                        DropdownMenuItem(
                            text = { Text("Сбросить обложку") },
                            leadingIcon = { Icon(Icons.Rounded.Restore, contentDescription = null) },
                            onClick = {
                                menuOpen = false
                                onResetAlbumCover(album.id)
                            },
                        )
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 28.dp),
        ) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .size(196.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .clickable {
                                coverPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                )
                            },
                    ) {
                        TrackArtwork(
                            trackUri = album.sampleTrack.contentUri,
                            albumArtUri = album.sampleTrack.albumArtUri,
                            trackId = album.sampleTrack.id,
                            customArtPath = effectiveCustomCover,
                            filePath = album.sampleTrack.filePath,
                            onlineArtUrl = album.sampleTrack.onlineArtUrl,
                            title = album.sampleTrack.title,
                            artist = album.sampleTrack.artist,
                            contentDescription = album.title,
                            modifier = Modifier.fillMaxSize(),
                            cornerRadius = 18.dp,
                        )
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.86f),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(10.dp)
                                .size(34.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = "Изменить обложку",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = album.title,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onOpenArtist(album.artist) }
                            .testTag("album_artist_link"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Person,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = album.artist,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    val metaParts = buildList {
                        if (album.year != null) add(album.year.toString())
                        add(Formatters.trackCountLabel(album.tracks.size))
                        add(Formatters.formatDuration(totalDurationMs))
                    }
                    Text(
                        text = metaParts.joinToString(" • "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = {
                                onPlayTracks(album.tracks, 0, false, "Альбом • ${album.title}")
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("album_play_button"),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Слушать")
                        }
                        OutlinedButton(
                            onClick = {
                                if (album.tracks.isNotEmpty()) {
                                    onPlayTracks(
                                        album.tracks,
                                        album.tracks.indices.random(),
                                        true,
                                        "Альбом • ${album.title}",
                                    )
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("album_shuffle_button"),
                        ) {
                            Icon(Icons.Rounded.Shuffle, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Перемешать")
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }

            itemsIndexed(album.tracks, key = { _, t -> "alb_${album.id}_trk_${t.id}" }) { index, track ->
                TrackListItem(
                    track = track,
                    isCurrentTrack = track.id == currentTrackId,
                    isPlaying = isPlaying,
                    onClick = {
                        onPlayTracks(album.tracks, index, false, "Альбом • ${album.title}")
                    },
                    onToggleFavorite = { onToggleFavorite(track.id) },
                    onPlayNext = { onPlayNext(track) },
                    onAddToQueue = { onAddToQueue(track) },
                    onAddToPlaylist = { onAddToPlaylist(track) },
                    onShowDetails = { onShowDetails(track) },
                )
            }
        }
    }
}

@Composable
fun ArtistDetailScreen(
    artist: ArtistGroup,
    artistAlbums: List<AlbumGroup>,
    currentTrackId: Long?,
    isPlaying: Boolean,
    onBack: () -> Unit,
    onOpenAlbum: (AlbumGroup) -> Unit,
    onPlayTracks: (List<Track>, Int, Boolean, String) -> Unit,
    onToggleFavorite: (Long) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onShowDetails: (Track) -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)

    val totalDurationMs = remember(artist.tracks) { artist.tracks.sumOf { it.durationMs } }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("artist_detail_back"),
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Назад")
            }
            Text(
                text = "Исполнитель",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 28.dp),
        ) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    TrackArtwork(
                        trackUri = artist.sampleTrack.contentUri,
                        albumArtUri = artist.sampleTrack.albumArtUri,
                        trackId = artist.sampleTrack.id,
                        customArtPath = artist.sampleTrack.customArtPath,
                        filePath = artist.sampleTrack.filePath,
                        onlineArtUrl = artist.sampleTrack.onlineArtUrl,
                        title = artist.sampleTrack.title,
                        artist = artist.sampleTrack.artist,
                        contentDescription = artist.name,
                        modifier = Modifier.size(152.dp),
                        cornerRadius = 76.dp,
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = artist.name,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "${artistAlbums.size} альб. • ${Formatters.trackCountLabel(artist.tracks.size)} • ${Formatters.formatDuration(totalDurationMs)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = {
                                onPlayTracks(artist.tracks, 0, false, artist.name)
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("artist_play_button"),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Слушать")
                        }
                        OutlinedButton(
                            onClick = {
                                if (artist.tracks.isNotEmpty()) {
                                    onPlayTracks(
                                        artist.tracks,
                                        artist.tracks.indices.random(),
                                        true,
                                        artist.name,
                                    )
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("artist_shuffle_button"),
                        ) {
                            Icon(Icons.Rounded.Shuffle, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Перемешать")
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }

            if (artistAlbums.isNotEmpty()) {
                item {
                    SectionHeader(
                        title = "Альбомы",
                        subtitle = "${artistAlbums.size} в библиотеке",
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(artistAlbums, key = { "art_alb_${it.id}_${it.title}" }) { album ->
                            Column(
                                modifier = Modifier
                                    .width(138.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onOpenAlbum(album) }
                                    .padding(2.dp),
                            ) {
                                TrackArtwork(
                                    trackUri = album.sampleTrack.contentUri,
                                    albumArtUri = album.sampleTrack.albumArtUri,
                                    trackId = album.sampleTrack.id,
                                    customArtPath = album.customArtPath ?: album.sampleTrack.customArtPath,
                                    filePath = album.sampleTrack.filePath,
                                    onlineArtUrl = album.sampleTrack.onlineArtUrl,
                                    title = album.sampleTrack.title,
                                    artist = album.sampleTrack.artist,
                                    contentDescription = album.title,
                                    modifier = Modifier.size(134.dp),
                                    cornerRadius = 12.dp,
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = album.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val sub = buildList {
                                    if (album.year != null) add(album.year.toString())
                                    add(Formatters.trackCountLabel(album.tracks.size))
                                }.joinToString(" • ")
                                Text(
                                    text = sub,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                }
            }

            item {
                SectionHeader(
                    title = "Все песни",
                    subtitle = Formatters.trackCountLabel(artist.tracks.size),
                )
            }

            itemsIndexed(artist.tracks, key = { _, t -> "art_trk_${t.id}" }) { index, track ->
                TrackListItem(
                    track = track,
                    isCurrentTrack = track.id == currentTrackId,
                    isPlaying = isPlaying,
                    onClick = {
                        onPlayTracks(artist.tracks, index, false, artist.name)
                    },
                    onToggleFavorite = { onToggleFavorite(track.id) },
                    onPlayNext = { onPlayNext(track) },
                    onAddToQueue = { onAddToQueue(track) },
                    onAddToPlaylist = { onAddToPlaylist(track) },
                    onShowDetails = { onShowDetails(track) },
                )
            }
        }
    }
}
