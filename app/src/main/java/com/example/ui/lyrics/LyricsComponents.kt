package com.example.ui.lyrics

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Forward5
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay5
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.domain.model.LyricLine
import com.example.domain.model.LyricsSource
import com.example.domain.model.Track
import com.example.domain.model.TrackLyrics
import com.example.ui.theme.VybeMonoBody
import com.example.util.LrcParser

@Composable
fun PlayerLyricsPanel(
    track: Track?,
    lyrics: TrackLyrics?,
    positionMs: Long,
    onSeekTo: (Long) -> Unit,
    onAdjustOffset: (Long) -> Unit,
    onOpenEditor: () -> Unit,
    onImportFile: (Uri) -> Unit,
    modifier: Modifier = Modifier,
    isSearchingOnline: Boolean = false,
    onSearchOnlineLyrics: (() -> Unit)? = null,
) {
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) onImportFile(uri)
    }

    Surface(
        modifier = modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(18.dp)),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.72f),
    ) {
        if (track == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Трек не выбран", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@Surface
        }

        if (lyrics == null || lyrics.lines.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.size(60.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (isSearchingOnline) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(26.dp),
                                strokeWidth = 2.5.dp,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Lyrics,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = if (isSearchingOnline) "Поиск текста песни..." else "Текст песни не найден",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Нажмите поиск в сети (Smart Lyrics), добавьте текст вручную или импортируйте файл .lrc / .txt.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(16.dp))
                if (onSearchOnlineLyrics != null) {
                    Button(
                        onClick = onSearchOnlineLyrics,
                        enabled = !isSearchingOnline,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("lyrics_smart_search_button"),
                    ) {
                        Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (isSearchingOnline) "Поиск в LRCLIB..." else "Найти текст (Smart Lyrics)")
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }
                OutlinedButton(
                    onClick = onOpenEditor,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("lyrics_add_button"),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Добавить вручную")
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { importLauncher.launch(arrayOf("text/*", "application/octet-stream")) },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("lyrics_import_button"),
                ) {
                    Icon(Icons.Rounded.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Импорт .lrc / .txt")
                }
            }
            return@Surface
        }

        val listState = rememberLazyListState()
        val activeRange = remember(lyrics, positionMs) {
            if (lyrics.isSynced) {
                LrcParser.findActiveIndices(lyrics.lines, positionMs, lyrics.offsetMs)
            } else {
                IntRange.EMPTY
            }
        }

        LaunchedEffect(activeRange.first, track.id) {
            if (lyrics.isSynced && activeRange.first >= 0 && activeRange.first < lyrics.lines.size) {
                val targetIdx = (activeRange.first - 1).coerceAtLeast(0)
                runCatching { listState.animateScrollToItem(targetIdx) }
            }
        }

        Column(modifier = Modifier.fillMaxSize()) {
            // Compact metadata & offset bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Text(
                        text = if (lyrics.isSynced) "LRC • ${lyrics.source.label}" else lyrics.source.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (lyrics.isSynced) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            ) {
                                Text(
                                    text = "-0.25с",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable { onAdjustOffset(lyrics.offsetMs - 250L) }
                                        .padding(horizontal = 6.dp, vertical = 4.dp),
                                )
                                Text(
                                    text = if (lyrics.offsetMs == 0L) "0с" else String.format("%+.2fс", lyrics.offsetMs / 1000f),
                                    style = VybeMonoBody,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 4.dp),
                                )
                                Text(
                                    text = "+0.25с",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable { onAdjustOffset(lyrics.offsetMs + 250L) }
                                        .padding(horizontal = 6.dp, vertical = 4.dp),
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                    }

                    IconButton(
                        onClick = onOpenEditor,
                        modifier = Modifier
                            .size(36.dp)
                            .testTag("lyrics_edit_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = "Редактировать текст",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .weight(1f),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                itemsIndexed(lyrics.lines, key = { idx, _ -> "lyr_${track.id}_$idx" }) { index, line ->
                    if (lyrics.isSynced) {
                        val isActive = index in activeRange
                        val isPast = !activeRange.isEmpty() && index < activeRange.first
                        val textColor by animateColorAsState(
                            targetValue = when {
                                isActive -> MaterialTheme.colorScheme.primary
                                isPast -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.50f)
                                else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.80f)
                            },
                            label = "lyric_line_color",
                        )

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (isActive) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                                    } else {
                                        Color.Transparent
                                    },
                                )
                                .clickable(enabled = line.timestampMs >= 0L) {
                                    val seekPos = (line.timestampMs - lyrics.offsetMs).coerceAtLeast(0L)
                                    onSeekTo(seekPos)
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Text(
                                text = line.text.ifBlank { "♪ • ♪" },
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontSize = if (isActive) 21.sp else 17.sp,
                                    lineHeight = if (isActive) 28.sp else 24.sp,
                                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                ),
                                color = textColor,
                            )
                        }
                    } else {
                        Text(
                            text = line.text,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontSize = 17.sp,
                                lineHeight = 26.sp,
                            ),
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.90f),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun LyricsEditorDialog(
    track: Track,
    initialLyrics: TrackLyrics?,
    positionMs: Long,
    isPlaying: Boolean,
    onTogglePlayPause: () -> Unit,
    onSeekBy: (Long) -> Unit,
    onImportFile: (Uri, (Result<TrackLyrics>) -> Unit) -> Unit,
    onSave: (rawContent: String, offsetMs: Long, source: LyricsSource) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Text/Import, 1 = Live Sync
    var rawText by remember(initialLyrics) {
        mutableStateOf(initialLyrics?.rawContent.orEmpty())
    }
    var offsetMs by remember(initialLyrics) {
        mutableLongStateOf(initialLyrics?.offsetMs ?: 0L)
    }

    val syncLines = remember { mutableStateListOf<LyricLine>() }
    var focusedSyncIndex by remember { mutableIntStateOf(0) }

    fun rebuildSyncLinesFromRaw() {
        syncLines.clear()
        val parsed = LrcParser.parse(rawText)
        if (parsed.isSynced) {
            syncLines.addAll(parsed.lines)
        } else {
            val plain = rawText.replace("\r\n", "\n").split('\n')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            plain.forEach { text ->
                syncLines.add(LyricLine(timestampMs = -1L, text = text))
            }
        }
        focusedSyncIndex = 0
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            onImportFile(uri) { result ->
                result.onSuccess { imported ->
                    rawText = imported.rawContent
                    offsetMs = imported.offsetMs
                    if (selectedTab == 1) rebuildSyncLinesFromRaw()
                }
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Редактор текста",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            text = "${track.title} — ${track.artist}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (initialLyrics != null) {
                        IconButton(
                            onClick = {
                                onDelete()
                                onDismiss()
                            },
                            modifier = Modifier.minimumInteractiveComponentSize(),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Удалить текст",
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                TabRow(selectedTabIndex = selectedTab) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = {
                            if (selectedTab == 1 && syncLines.isNotEmpty()) {
                                rawText = LrcParser.formatLrc(syncLines, offsetMs)
                            }
                            selectedTab = 0
                        },
                        text = { Text("Текст и импорт") },
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = {
                            rebuildSyncLinesFromRaw()
                            selectedTab = 1
                        },
                        text = { Text("Таймкоды (Live)") },
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                if (selectedTab == 0) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(
                            onClick = { importLauncher.launch(arrayOf("text/*", "application/octet-stream")) },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Открыть .lrc / .txt")
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                            ) {
                                Text("Сдвиг:", style = MaterialTheme.typography.labelSmall)
                                TextButton(
                                    onClick = { offsetMs = (offsetMs - 250L).coerceAtLeast(-15_000L) },
                                    contentPadding = PaddingValues(horizontal = 6.dp),
                                ) { Text("-0.25") }
                                Text(
                                    text = "${offsetMs}ms",
                                    style = VybeMonoBody,
                                )
                                TextButton(
                                    onClick = { offsetMs = (offsetMs + 250L).coerceAtMost(15_000L) },
                                    contentPadding = PaddingValues(horizontal = 6.dp),
                                ) { Text("+0.25") }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedTextField(
                        value = rawText,
                        onValueChange = { rawText = it },
                        label = { Text("Текст песни или формат LRC ([00:12.50] Строка)") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .testTag("lyrics_editor_textfield"),
                    )
                } else {
                    // Live timestamp tagging bar
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "Позиция: ${LrcParser.formatTimestamp(positionMs)}",
                                    style = VybeMonoBody,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(onClick = { onSeekBy(-5000L) }) {
                                        Icon(Icons.Rounded.Replay5, contentDescription = "-5 сек")
                                    }
                                    IconButton(onClick = onTogglePlayPause) {
                                        Icon(
                                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                            contentDescription = if (isPlaying) "Пауза" else "Играть",
                                        )
                                    }
                                    IconButton(onClick = { onSeekBy(5000L) }) {
                                        Icon(Icons.Rounded.Forward5, contentDescription = "+5 сек")
                                    }
                                }
                            }

                            Button(
                                onClick = {
                                    if (focusedSyncIndex in syncLines.indices) {
                                        val current = syncLines[focusedSyncIndex]
                                        syncLines[focusedSyncIndex] = current.copy(timestampMs = positionMs)
                                        if (focusedSyncIndex < syncLines.lastIndex) {
                                            focusedSyncIndex++
                                        }
                                    }
                                },
                                enabled = syncLines.isNotEmpty() && focusedSyncIndex in syncLines.indices,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(46.dp)
                                    .testTag("lyrics_stamp_button"),
                            ) {
                                Icon(Icons.Rounded.Schedule, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Поставить таймкод текущей строке")
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    if (syncLines.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "Сначала добавьте строки на вкладке «Текст и импорт».",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            itemsIndexed(syncLines) { idx, item ->
                                val isFocused = idx == focusedSyncIndex
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            if (isFocused) {
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                            } else {
                                                MaterialTheme.colorScheme.surfaceContainer
                                            },
                                        )
                                        .clickable { focusedSyncIndex = idx }
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = if (item.timestampMs >= 0L) LrcParser.formatTimestamp(item.timestampMs) else "[--:--.--]",
                                        style = VybeMonoBody,
                                        color = if (item.timestampMs >= 0L) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = item.text,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (item.timestampMs >= 0L) {
                                        TextButton(
                                            onClick = {
                                                syncLines[idx] = item.copy(
                                                    timestampMs = (item.timestampMs - 200L).coerceAtLeast(0L),
                                                )
                                            },
                                            contentPadding = PaddingValues(horizontal = 6.dp),
                                        ) { Text("-0.2") }
                                        TextButton(
                                            onClick = {
                                                syncLines[idx] = item.copy(timestampMs = item.timestampMs + 200L)
                                            },
                                            contentPadding = PaddingValues(horizontal = 6.dp),
                                        ) { Text("+0.2") }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onDismiss) { Text("Отмена") }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            val finalRaw = if (selectedTab == 1 && syncLines.isNotEmpty()) {
                                LrcParser.formatLrc(syncLines, offsetMs)
                            } else {
                                rawText
                            }
                            onSave(finalRaw, offsetMs, LyricsSource.MANUAL)
                            onDismiss()
                        },
                        modifier = Modifier.testTag("lyrics_save_button"),
                    ) {
                        Text("Сохранить")
                    }
                }
            }
        }
    }
}
