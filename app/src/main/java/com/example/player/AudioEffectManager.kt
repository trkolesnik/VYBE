package com.example.player

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer
import com.example.data.prefs.VybePreferences
import com.example.domain.model.AudioEffectsState
import com.example.domain.model.EqualizerPreset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class AudioEffectManager(
    private val preferences: VybePreferences,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var currentSessionId: Int = 0

    private val _state = MutableStateFlow(AudioEffectsState())
    val state: StateFlow<AudioEffectsState> = _state.asStateFlow()

    fun attachToAudioSession(audioSessionId: Int) {
        if (audioSessionId <= 0 || audioSessionId == currentSessionId) return
        releaseEffects()
        currentSessionId = audioSessionId

        var eqSupported = false
        var bassSupported = false
        var virtSupported = false

        var bandCount = 5
        var minMb = -1500
        var maxMb = 1500
        var centerFreqs = listOf(60, 230, 910, 3600, 14000)

        try {
            val eq = Equalizer(0, audioSessionId)
            equalizer = eq
            eqSupported = true
            bandCount = eq.numberOfBands.toInt().coerceAtLeast(1)
            val range = eq.bandLevelRange
            if (range != null && range.size == 2) {
                minMb = range[0].toInt()
                maxMb = range[1].toInt()
            }
            centerFreqs = (0 until bandCount).map { band ->
                (eq.getCenterFreq(band.toShort()) / 1000).coerceAtLeast(20)
            }
        } catch (_: Throwable) {
            equalizer = null
        }

        try {
            val bass = BassBoost(0, audioSessionId)
            bassBoost = bass
            bassSupported = bass.strengthSupported
        } catch (_: Throwable) {
            bassBoost = null
        }

        try {
            val virt = Virtualizer(0, audioSessionId)
            virtualizer = virt
            virtSupported = virt.strengthSupported
        } catch (_: Throwable) {
            virtualizer = null
        }

        scope.launch {
            val saved = preferences.settingsFlow.first()
            val normalizedBands = normalizeBands(saved.eqBandLevelsMb, bandCount, minMb, maxMb)
            val nextState = AudioEffectsState(
                enabled = saved.eqEnabled,
                equalizerSupported = eqSupported,
                bassBoostSupported = bassSupported,
                virtualizerSupported = virtSupported,
                bandCount = bandCount,
                minBandLevelMb = minMb,
                maxBandLevelMb = maxMb,
                centerFreqsHz = centerFreqs,
                bandLevelsMb = normalizedBands,
                preset = saved.eqPreset,
                bassBoostStrength = saved.bassBoostStrength.coerceIn(0, 1000),
                virtualizerStrength = saved.virtualizerStrength.coerceIn(0, 1000),
            )
            _state.value = nextState
            applyStateToHardware(nextState)
        }
    }

    fun setEnabled(enabled: Boolean) {
        val updated = _state.value.copy(enabled = enabled)
        _state.value = updated
        applyStateToHardware(updated)
        scope.launch { preferences.setEqEnabled(enabled) }
    }

    fun setBandLevel(bandIndex: Int, levelMb: Int) {
        val current = _state.value
        if (bandIndex !in current.bandLevelsMb.indices) return
        val clamped = levelMb.coerceIn(current.minBandLevelMb, current.maxBandLevelMb)
        val newBands = current.bandLevelsMb.toMutableList().apply {
            this[bandIndex] = clamped
        }
        val updated = current.copy(
            bandLevelsMb = newBands,
            preset = EqualizerPreset.CUSTOM,
        )
        _state.value = updated
        applyStateToHardware(updated)
        persistProfile(updated)
    }

    fun applyPreset(preset: EqualizerPreset) {
        val current = _state.value
        val levels = computePresetBands(
            preset = preset,
            bandCount = current.bandCount,
            minMb = current.minBandLevelMb,
            maxMb = current.maxBandLevelMb,
        )
        val bass = when (preset) {
            EqualizerPreset.BASS -> 650
            EqualizerPreset.ROCK -> 320
            EqualizerPreset.POP -> 200
            EqualizerPreset.NORMAL -> 0
            else -> current.bassBoostStrength
        }
        val updated = current.copy(
            preset = preset,
            bandLevelsMb = levels,
            bassBoostStrength = bass,
        )
        _state.value = updated
        applyStateToHardware(updated)
        persistProfile(updated)
    }

    fun setBassBoost(strength: Int) {
        val clamped = strength.coerceIn(0, 1000)
        val updated = _state.value.copy(bassBoostStrength = clamped)
        _state.value = updated
        applyStateToHardware(updated)
        persistProfile(updated)
    }

    fun setVirtualizer(strength: Int) {
        val clamped = strength.coerceIn(0, 1000)
        val updated = _state.value.copy(virtualizerStrength = clamped)
        _state.value = updated
        applyStateToHardware(updated)
        persistProfile(updated)
    }

    private fun applyStateToHardware(state: AudioEffectsState) {
        runCatching {
            equalizer?.let { eq ->
                eq.enabled = state.enabled
                state.bandLevelsMb.forEachIndexed { index, level ->
                    if (index < eq.numberOfBands) {
                        eq.setBandLevel(
                            index.toShort(),
                            level.coerceIn(state.minBandLevelMb, state.maxBandLevelMb).toShort(),
                        )
                    }
                }
            }
        }
        runCatching {
            bassBoost?.let { bass ->
                bass.enabled = state.enabled && state.bassBoostStrength > 0
                if (bass.strengthSupported) {
                    bass.setStrength(state.bassBoostStrength.toShort())
                }
            }
        }
        runCatching {
            virtualizer?.let { virt ->
                virt.enabled = state.enabled && state.virtualizerStrength > 0
                if (virt.strengthSupported) {
                    virt.setStrength(state.virtualizerStrength.toShort())
                }
            }
        }
    }

    private fun persistProfile(state: AudioEffectsState) {
        scope.launch {
            preferences.setEqProfile(
                preset = state.preset,
                bandLevelsMb = state.bandLevelsMb,
                bassBoost = state.bassBoostStrength,
                virtualizer = state.virtualizerStrength,
            )
        }
    }

    private fun normalizeBands(
        saved: List<Int>,
        bandCount: Int,
        minMb: Int,
        maxMb: Int,
    ): List<Int> {
        return List(bandCount) { idx ->
            saved.getOrElse(idx) { 0 }.coerceIn(minMb, maxMb)
        }
    }

    private fun computePresetBands(
        preset: EqualizerPreset,
        bandCount: Int,
        minMb: Int,
        maxMb: Int,
    ): List<Int> {
        // Normalized gains in -1.0..+1.0 across 5 standard bands, interpolated for any bandCount
        val curve = when (preset) {
            EqualizerPreset.NORMAL -> listOf(0f, 0f, 0f, 0f, 0f)
            EqualizerPreset.BASS -> listOf(0.75f, 0.50f, 0.05f, -0.05f, 0.10f)
            EqualizerPreset.ROCK -> listOf(0.55f, 0.25f, -0.18f, 0.35f, 0.60f)
            EqualizerPreset.POP -> listOf(-0.12f, 0.35f, 0.55f, 0.30f, -0.10f)
            EqualizerPreset.CLASSICAL -> listOf(0.45f, 0.25f, -0.10f, 0.30f, 0.45f)
            EqualizerPreset.JAZZ -> listOf(0.35f, 0.15f, -0.15f, 0.25f, 0.40f)
            EqualizerPreset.VOCAL -> listOf(-0.30f, 0.10f, 0.60f, 0.45f, 0.15f)
            EqualizerPreset.CUSTOM -> return normalizeBands(_state.value.bandLevelsMb, bandCount, minMb, maxMb)
        }
        val posMax = maxMb.coerceAtLeast(0).toFloat()
        val negMin = minMb.coerceAtMost(0).toFloat()
        return List(bandCount) { i ->
            val mappedIdx = if (bandCount <= 1) 0f else (i.toFloat() / (bandCount - 1)) * (curve.size - 1)
            val lo = mappedIdx.toInt().coerceIn(0, curve.lastIndex)
            val hi = (lo + 1).coerceIn(0, curve.lastIndex)
            val frac = mappedIdx - lo
            val factor = curve[lo] + (curve[hi] - curve[lo]) * frac
            val raw = if (factor >= 0f) factor * posMax else -factor * negMin
            raw.roundToInt().coerceIn(minMb, maxMb)
        }
    }

    fun releaseEffects() {
        runCatching { equalizer?.release() }
        runCatching { bassBoost?.release() }
        runCatching { virtualizer?.release() }
        equalizer = null
        bassBoost = null
        virtualizer = null
        currentSessionId = 0
    }
}
