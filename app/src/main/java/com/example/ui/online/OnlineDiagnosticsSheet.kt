package com.example.ui.online

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.online.DiagnosticLogEntry
import com.example.ui.components.FormatPill
import com.example.ui.theme.VybeMonoBody
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnlineDiagnosticsSheet(
    entries: List<DiagnosticLogEntry>,
    reportText: String,
    onCopyReport: () -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val clipboard = LocalClipboardManager.current
    val reversedEntries = remember(entries) { entries.asReversed() }
    val timeFormatter = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Rounded.BugReport,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Диагностика онлайн-модуля",
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        text = "Записей: ${entries.size} • HTTP, сущности, превью, ExoPlayer",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = {
                        clipboard.setText(AnnotatedString(reportText))
                        onCopyReport()
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("diagnostics_copy_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Копировать отчёт")
                }
                OutlinedButton(
                    onClick = onClear,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag("diagnostics_clear_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteSweep,
                        contentDescription = "Очистить лог",
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Очистить")
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            if (reversedEntries.isEmpty()) {
                Text(
                    text = "Пока нет записей. Выполните поиск в онлайн-каталоге или запустите трек.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 180.dp, max = 420.dp),
                    contentPadding = PaddingValues(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(reversedEntries) { item ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    FormatPill(text = item.providerName)
                                    if (item.httpStatus != null) {
                                        FormatPill(text = "HTTP ${item.httpStatus}")
                                    }
                                    if (item.durationMs != null && item.durationMs > 0L) {
                                        FormatPill(text = "${item.durationMs}ms")
                                    }
                                    if (item.errorType != null) {
                                        FormatPill(text = item.errorType.name)
                                    }
                                    Spacer(modifier = Modifier.weight(1f))
                                    Text(
                                        text = timeFormatter.format(Date(item.timestampMs)),
                                        style = VybeMonoBody,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = item.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                if (!item.requestUrl.isNullOrBlank()) {
                                    Text(
                                        text = "URL: ${item.requestUrl}",
                                        style = VybeMonoBody,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (!item.query.isNullOrBlank()) {
                                    Text(
                                        text = "Запрос: ${item.query}",
                                        style = VybeMonoBody,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                val countsLine = listOfNotNull(
                                    item.foundTracksCount?.let { "треки:$it" },
                                    item.foundArtistsCount?.let { "артисты:$it" },
                                    item.foundAlbumsCount?.let { "альбомы:$it" },
                                    item.availableFullStreamsCount?.let { "потоки:$it" },
                                ).joinToString(" • ")
                                if (countsLine.isNotEmpty()) {
                                    Text(
                                        text = countsLine,
                                        style = VybeMonoBody,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                } else if (!item.entityTypesSummary.isNullOrBlank()) {
                                    Text(
                                        text = "Сущности: ${item.entityTypesSummary}",
                                        style = VybeMonoBody,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                if (!item.excludedPreviewReason.isNullOrBlank()) {
                                    Text(
                                        text = "Preview исключено: ${item.excludedPreviewReason}",
                                        style = VybeMonoBody,
                                        color = MaterialTheme.colorScheme.tertiary,
                                    )
                                }
                                if (!item.fullUnavailableReason.isNullOrBlank()) {
                                    Text(
                                        text = "Полная недоступна: ${item.fullUnavailableReason}",
                                        style = VybeMonoBody,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                } else if (!item.errorReason.isNullOrBlank() && item.playbackError == null) {
                                    Text(
                                        text = "Причина: ${item.errorReason}",
                                        style = VybeMonoBody,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                                if (!item.playbackError.isNullOrBlank()) {
                                    Text(
                                        text = "ExoPlayer: ${item.playbackError}",
                                        style = VybeMonoBody,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
