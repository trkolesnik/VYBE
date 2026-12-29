package com.example.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.data.prefs.UserSettings
import com.example.domain.model.AccentPreset
import com.example.domain.model.EndOfQueueAction
import com.example.domain.model.FolderGroup
import com.example.domain.model.PlaybackProgressState
import com.example.domain.model.RepeatModeOption
import com.example.domain.model.ThemeMode
import com.example.ui.account.AccountSettingsCardContent
import com.example.ui.account.AccountUiState
import com.example.ui.theme.VybeMonoBody
import com.example.util.Formatters
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private fun formatSettingsSpeed(speed: Float): String {
    val rounded = (speed * 100f).roundToInt() / 100f
    return if (abs(rounded * 10f - (rounded * 10f).roundToInt()) < 0.01f) {
        String.format(Locale.US, "%.1fx", rounded)
    } else {
        String.format(Locale.US, "%.2fx", rounded)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: UserSettings,
    folders: List<FolderGroup>,
    sleepTimerRemainingMs: Long?,
    artworkCacheSizeBytes: Long,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetAccentPreset: (AccentPreset) -> Unit,
    onSetAnimationsEnabled: (Boolean) -> Unit,
    onSetEndOfQueueAction: (EndOfQueueAction) -> Unit,
    onSetShuffleDefault: (Boolean) -> Unit,
    onSetRepeatMode: (RepeatModeOption) -> Unit,
    onSetAutoPlayNext: (Boolean) -> Unit,
    onSetAutoSearchLyrics: (Boolean) -> Unit,
    onOpenEqualizer: () -> Unit,
    onSetHideShortTracks: (Boolean) -> Unit,
    onSetMinDurationSec: (Int) -> Unit,
    onExcludeFolder: (String) -> Unit,
    onRemoveExcludedFolder: (String) -> Unit,
    onAddSafFolder: (Uri) -> Unit,
    onRemoveSafFolder: (String) -> Unit,
    onRescanLibrary: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onClearArtworkCache: () -> Unit,
    onClearPlaybackHistory: () -> Unit,
    diagnosticEntryCount: Int = 0,
    onOpenDiagnostics: () -> Unit = {},
    onSetPlaybackSpeed: (Float) -> Unit = {},
    onSetPreservePitch: (Boolean) -> Unit = {},
    accountState: AccountUiState = AccountUiState(),
    onAccountSignInClick: () -> Unit = {},
    onAccountSyncClick: () -> Unit = {},
    onAccountSignOutClick: () -> Unit = {},
    progressFlow: StateFlow<PlaybackProgressState> = remember(sleepTimerRemainingMs) {
        MutableStateFlow(PlaybackProgressState(sleepTimerRemainingMs = sleepTimerRemainingMs))
    },
    modifier: Modifier = Modifier,
) {
    var showExcludedFoldersDialog by remember { mutableStateOf(false) }
    var showMinDurationDialog by remember { mutableStateOf(false) }
    var showEndOfQueueDialog by remember { mutableStateOf(false) }
    var showSpeedDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }

    val safLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            onAddSafFolder(uri)
        }
    }

    if (showExcludedFoldersDialog) {
        val knownFolderPaths = remember(folders, settings.excludedFolders) {
            (folders.map { it.path } + settings.excludedFolders).distinct().sorted()
        }
        AlertDialog(
            onDismissRequest = { showExcludedFoldersDialog = false },
            title = { Text("Исключённые папки") },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (knownFolderPaths.isEmpty()) {
                        Text(
                            text = "Папки появятся после сканирования медиатеки.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        LazyColumn(modifier = Modifier.heightIn(max = 300.dp)) {
                            items(knownFolderPaths) { path ->
                                val isExcluded = path in settings.excludedFolders
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            if (isExcluded) onRemoveExcludedFolder(path) else onExcludeFolder(path)
                                        }
                                        .padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(
                                        checked = isExcluded,
                                        onCheckedChange = { checked ->
                                            if (checked) onExcludeFolder(path) else onRemoveExcludedFolder(path)
                                        },
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = path,
                                        style = VybeMonoBody,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showExcludedFoldersDialog = false }) { Text("Готово") }
            },
        )
    }

    if (showMinDurationDialog) {
        val options = listOf(0, 10, 15, 30, 60)
        AlertDialog(
            onDismissRequest = { showMinDurationDialog = false },
            title = { Text("Минимальная продолжительность") },
            text = {
                Column {
                    options.forEach { sec ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSetMinDurationSec(sec)
                                    showMinDurationDialog = false
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = settings.minDurationSec == sec,
                                onClick = {
                                    onSetMinDurationSec(sec)
                                    showMinDurationDialog = false
                                },
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(if (sec == 0) "Без ограничения" else "От $sec сек")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showMinDurationDialog = false }) { Text("Закрыть") }
            },
        )
    }

    if (showEndOfQueueDialog) {
        AlertDialog(
            onDismissRequest = { showEndOfQueueDialog = false },
            title = { Text("После завершения очереди") },
            text = {
                Column {
                    EndOfQueueAction.entries.forEach { action ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSetEndOfQueueAction(action)
                                    showEndOfQueueDialog = false
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = settings.endOfQueueAction == action,
                                onClick = {
                                    onSetEndOfQueueAction(action)
                                    showEndOfQueueDialog = false
                                },
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(action.label)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showEndOfQueueDialog = false }) { Text("Закрыть") }
            },
        )
    }

    if (showSpeedDialog) {
        val presets = listOf(0.5f, 0.75f, 0.85f, 1.0f, 1.15f, 1.25f, 1.5f, 2.0f)
        AlertDialog(
            onDismissRequest = { showSpeedDialog = false },
            title = { Text("Скорость воспроизведения") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Текущая скорость: ${formatSettingsSpeed(settings.playbackSpeed)}",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Slider(
                        value = settings.playbackSpeed.coerceIn(0.5f, 2.0f),
                        onValueChange = { raw ->
                            val snapped = (raw * 20f).roundToInt() / 20f
                            onSetPlaybackSpeed(snapped)
                        },
                        valueRange = 0.5f..2.0f,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        presets.take(4).forEach { p ->
                            FilterChip(
                                selected = abs(settings.playbackSpeed - p) < 0.02f,
                                onClick = { onSetPlaybackSpeed(p) },
                                label = { Text(formatSettingsSpeed(p)) },
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        presets.drop(4).forEach { p ->
                            FilterChip(
                                selected = abs(settings.playbackSpeed - p) < 0.02f,
                                onClick = { onSetPlaybackSpeed(p) },
                                label = { Text(formatSettingsSpeed(p)) },
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Сохранять тональность", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = "Отключите для эффекта замедления/ускорения с изменением тона",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = settings.preservePitch,
                            onCheckedChange = onSetPreservePitch,
                        )
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { onSetPlaybackSpeed(1.0f) }) { Text("Сбросить 1.0x") }
            },
            confirmButton = {
                TextButton(onClick = { showSpeedDialog = false }) { Text("Готово") }
            },
        )
    }

    if (showAboutDialog) {
        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            title = { Text("VYBE") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Music, without distractions.", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Музыкальный плеер с локальной библиотекой, онлайн-каталогом, Smart Lyrics и менеджером загрузок на базе Media3, ExoPlayer, Room и Material 3.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("Версия: ${BuildConfig.VERSION_NAME}", style = VybeMonoBody)
                    Text("Пакет: ${BuildConfig.APPLICATION_ID}", style = VybeMonoBody)
                }
            },
            confirmButton = {
                TextButton(onClick = { showAboutDialog = false }) { Text("Ок") }
            },
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 28.dp),
    ) {
        item {
            Text(
                text = "Настройки",
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            )
        }

        // 0. Аккаунт и облачная синхронизация
        item { SettingsSectionTitle("Аккаунт") }
        item {
            SettingsCard {
                AccountSettingsCardContent(
                    state = accountState,
                    onSignInClick = onAccountSignInClick,
                    onSyncNowClick = onAccountSyncClick,
                    onSignOutClick = onAccountSignOutClick,
                )
            }
        }

        // 1. Внешний вид
        item { SettingsSectionTitle("Внешний вид") }
        item {
            SettingsCard {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("Тема оформления", style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.themeMode == mode,
                                onClick = { onSetThemeMode(mode) },
                                label = { Text(mode.label, maxLines = 1) },
                                modifier = Modifier.testTag("settings_theme_${mode.key}"),
                            )
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("Акцентный цвет", style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(10.dp))
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        AccentPreset.entries.forEach { preset ->
                            val selected = settings.accentPreset == preset
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(preset.darkPrimary)
                                    .then(
                                        if (selected) {
                                            Modifier.border(2.5.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .clickable { onSetAccentPreset(preset) }
                                    .testTag("settings_accent_${preset.key}"),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (selected) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = preset.label,
                                        tint = preset.onPrimaryDark,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsSwitchRow(
                    title = "Анимации интерфейса",
                    subtitle = "Плавные переходы обложек и элементов",
                    checked = settings.animationsEnabled,
                    onCheckedChange = onSetAnimationsEnabled,
                )
            }
        }

        // 2. Воспроизведение
        item { SettingsSectionTitle("Воспроизведение") }
        item {
            SettingsCard {
                SettingsClickRow(
                    title = "Эквалайзер и аудиоэффекты",
                    subtitle = "5 полос, Bass Boost, Virtualizer",
                    icon = Icons.Rounded.Equalizer,
                    onClick = onOpenEqualizer,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsClickRow(
                    title = "Скорость воспроизведения",
                    subtitle = "${formatSettingsSpeed(settings.playbackSpeed)} • ${if (settings.preservePitch) "Ровный тон" else "Сдвиг тона"}",
                    icon = Icons.Rounded.Speed,
                    onClick = { showSpeedDialog = true },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsClickRow(
                    title = "Поведение после завершения",
                    subtitle = settings.endOfQueueAction.label,
                    onClick = { showEndOfQueueDialog = true },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsSwitchRow(
                    title = "Перемешивание",
                    subtitle = "Воспроизводить очередь в случайном порядке",
                    checked = settings.shuffleEnabled,
                    onCheckedChange = onSetShuffleDefault,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("Режим повтора", style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RepeatModeOption.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.repeatMode == mode,
                                onClick = { onSetRepeatMode(mode) },
                                label = { Text(mode.label) },
                            )
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsSwitchRow(
                    title = "Автопереход к следующему треку",
                    subtitle = "Непрерывное воспроизведение списка",
                    checked = settings.autoPlayNext,
                    onCheckedChange = onSetAutoPlayNext,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsSwitchRow(
                    title = "Автопоиск текстов песен",
                    subtitle = "VYBE Smart Lyrics (LRCLIB) по названию, артисту и длительности",
                    checked = settings.autoSearchLyrics,
                    onCheckedChange = onSetAutoSearchLyrics,
                )
            }
        }

        // 3. Библиотека
        item { SettingsSectionTitle("Библиотека") }
        item {
            SettingsCard {
                SettingsClickRow(
                    title = "Обновить библиотеку",
                    subtitle = "Повторное сканирование памяти устройства",
                    icon = Icons.Rounded.Refresh,
                    onClick = onRescanLibrary,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsSwitchRow(
                    title = "Скрывать короткие файлы",
                    subtitle = "Отсеивать звуковые уведомления и рингтоны",
                    checked = settings.hideShortTracks,
                    onCheckedChange = onSetHideShortTracks,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsClickRow(
                    title = "Минимальная продолжительность",
                    subtitle = if (settings.minDurationSec == 0) "Без ограничения" else "От ${settings.minDurationSec} сек",
                    onClick = { showMinDurationDialog = true },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsClickRow(
                    title = "Исключённые папки",
                    subtitle = if (settings.excludedFolders.isEmpty()) {
                        "Нет исключённых папок"
                    } else {
                        "Исключено: ${settings.excludedFolders.size}"
                    },
                    icon = Icons.Rounded.FolderOff,
                    onClick = { showExcludedFoldersDialog = true },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsClickRow(
                    title = "Добавить папку (SAF)",
                    subtitle = if (settings.safFolderUris.isEmpty()) {
                        "Подключить дополнительный каталог"
                    } else {
                        "Подключено папок: ${settings.safFolderUris.size}"
                    },
                    icon = Icons.Rounded.CreateNewFolder,
                    onClick = { safLauncher.launch(null) },
                )
                if (settings.safFolderUris.isNotEmpty()) {
                    settings.safFolderUris.forEach { uriStr ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = Uri.parse(uriStr).lastPathSegment ?: uriStr,
                                style = VybeMonoBody,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { onRemoveSafFolder(uriStr) }) {
                                Text("Убрать")
                            }
                        }
                    }
                }
            }
        }

        // 4. Другие
        item { SettingsSectionTitle("Другие") }
        item {
            SettingsCard {
                SleepTimerSettingsRow(
                    progressFlow = progressFlow,
                    onClick = onOpenSleepTimer,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsClickRow(
                    title = "Очистить кэш обложек",
                    subtitle = "Занято: ${Formatters.formatFileSize(artworkCacheSizeBytes)}",
                    icon = Icons.Rounded.DeleteOutline,
                    onClick = onClearArtworkCache,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsClickRow(
                    title = "Очистить историю прослушивания",
                    subtitle = "Сбросить список недавних воспроизведений",
                    onClick = onClearPlaybackHistory,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsClickRow(
                    title = "Диагностика онлайн-модуля",
                    subtitle = "Журнал провайдеров, ошибок и ExoPlayer (записей: $diagnosticEntryCount)",
                    icon = Icons.Rounded.BugReport,
                    onClick = onOpenDiagnostics,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsClickRow(
                    title = "О приложении VYBE",
                    subtitle = "Версия ${BuildConfig.VERSION_NAME}",
                    icon = Icons.Rounded.Info,
                    onClick = { showAboutDialog = true },
                )
            }
        }
    }
}

@Composable
private fun SettingsSectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 18.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
    )
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
    ) {
        Column { content() }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SettingsClickRow(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
            Spacer(modifier = Modifier.width(14.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SleepTimerSettingsRow(
    progressFlow: StateFlow<PlaybackProgressState>,
    onClick: () -> Unit,
) {
    val progress by progressFlow.collectAsStateWithLifecycle()
    val remaining = progress.sleepTimerRemainingMs
    SettingsClickRow(
        title = "Таймер сна",
        subtitle = if (remaining != null) {
            "Активен: ${Formatters.formatDuration(remaining)}"
        } else {
            "Выключен"
        },
        icon = Icons.Rounded.Timer,
        onClick = onClick,
    )
}
