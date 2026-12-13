package com.example.ui.equalizer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.domain.model.AudioEffectsState
import com.example.domain.model.EqualizerPreset
import com.example.ui.theme.VybeMonoBody
import com.example.util.Formatters
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun EqualizerScreen(
    state: AudioEffectsState,
    hasActiveTrack: Boolean,
    onBack: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectPreset: (EqualizerPreset) -> Unit,
    onBandLevelChange: (Int, Int) -> Unit,
    onBassBoostChange: (Int) -> Unit,
    onVirtualizerChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.minimumInteractiveComponentSize(),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Назад")
                    }
                    Text(
                        text = "Эквалайзер",
                        style = MaterialTheme.typography.headlineSmall,
                    )
                }
                Switch(
                    checked = state.enabled,
                    onCheckedChange = onToggleEnabled,
                    modifier = Modifier
                        .padding(end = 12.dp)
                        .testTag("equalizer_master_switch"),
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                if (!hasActiveTrack && !state.equalizerSupported) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = "Запустите любой трек, чтобы подключить аппаратный аудиотракт устройства и проверить доступные эффекты.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                // Presets
                Column {
                    Text(
                        text = "Предустановки",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(EqualizerPreset.entries) { preset ->
                            FilterChip(
                                selected = state.preset == preset,
                                onClick = { onSelectPreset(preset) },
                                enabled = preset != EqualizerPreset.CUSTOM,
                                label = { Text(preset.title) },
                                modifier = Modifier.testTag("eq_preset_${preset.title.lowercase()}"),
                            )
                        }
                    }
                }

                // 5-band vertical faders
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Полосы частот",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = if (state.equalizerSupported) "Активно" else "Ожидание аудиосессии",
                                style = VybeMonoBody,
                                color = if (state.equalizerSupported && state.enabled) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                        ) {
                            state.bandLevelsMb.forEachIndexed { idx, levelMb ->
                                val freqHz = state.centerFreqsHz.getOrElse(idx) { 1000 }
                                VerticalEqFader(
                                    freqLabel = Formatters.formatFrequency(freqHz),
                                    levelMb = levelMb,
                                    minMb = state.minBandLevelMb,
                                    maxMb = state.maxBandLevelMb,
                                    enabled = state.enabled && state.equalizerSupported,
                                    onLevelChange = { next -> onBandLevelChange(idx, next) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }

                // Bass Boost & Virtualizer
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("Bass Boost", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = if (state.bassBoostSupported) {
                                        "${(state.bassBoostStrength / 10)}%"
                                    } else {
                                        "Не поддерживается"
                                    },
                                    style = VybeMonoBody,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Slider(
                                value = state.bassBoostStrength.toFloat(),
                                onValueChange = { onBassBoostChange(it.roundToInt()) },
                                valueRange = 0f..1000f,
                                enabled = state.enabled && state.bassBoostSupported,
                                modifier = Modifier.testTag("eq_bass_boost_slider"),
                            )
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("Virtualizer", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = if (state.virtualizerSupported) {
                                        "${(state.virtualizerStrength / 10)}%"
                                    } else {
                                        "Не поддерживается"
                                    },
                                    style = VybeMonoBody,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Slider(
                                value = state.virtualizerStrength.toFloat(),
                                onValueChange = { onVirtualizerChange(it.roundToInt()) },
                                valueRange = 0f..1000f,
                                enabled = state.enabled && state.virtualizerSupported,
                                modifier = Modifier.testTag("eq_virtualizer_slider"),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VerticalEqFader(
    freqLabel: String,
    levelMb: Int,
    minMb: Int,
    maxMb: Int,
    enabled: Boolean,
    onLevelChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val span = (maxMb - minMb).coerceAtLeast(1)
    val fraction = ((levelMb - minMb).toFloat() / span.toFloat()).coerceIn(0f, 1f)
    val dbValue = levelMb / 100f
    val dbText = String.format(Locale.US, "%+.0f", dbValue)

    var trackHeightPx by remember { mutableFloatStateOf(1f) }

    Column(
        modifier = modifier.fillMaxHeight(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "${dbText}dB",
            style = MaterialTheme.typography.labelSmall,
            color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(6.dp))

        Box(
            modifier = Modifier
                .weight(1f)
                .width(48.dp)
                .onSizeChanged { trackHeightPx = it.height.toFloat().coerceAtLeast(1f) }
                .pointerInput(enabled, minMb, maxMb) {
                    if (!enabled) return@pointerInput
                    detectTapGestures { offset ->
                        val nextFrac = 1f - (offset.y / trackHeightPx).coerceIn(0f, 1f)
                        val nextLevel = (minMb + nextFrac * span).roundToInt()
                        onLevelChange(nextLevel)
                    }
                }
                .pointerInput(enabled, minMb, maxMb) {
                    if (!enabled) return@pointerInput
                    detectVerticalDragGestures { change, _ ->
                        change.consume()
                        val nextFrac = 1f - (change.position.y / trackHeightPx).coerceIn(0f, 1f)
                        val nextLevel = (minMb + nextFrac * span).roundToInt()
                        onLevelChange(nextLevel)
                    }
                },
            contentAlignment = Alignment.BottomCenter,
        ) {
            // Track background
            Box(
                modifier = Modifier
                    .width(6.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(3.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            )
            // Filled track
            Box(
                modifier = Modifier
                    .width(6.dp)
                    .fillMaxHeight(fraction.coerceAtLeast(0.02f))
                    .clip(RoundedCornerShape(3.dp))
                    .background(
                        if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    ),
            )
            // Thumb
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = ((trackHeightPx / LocalDensityValue()) * fraction - 10f).coerceAtLeast(0f).dp)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(
                        if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape),
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = freqLabel,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun LocalDensityValue(): Float = androidx.compose.ui.platform.LocalDensity.current.density
