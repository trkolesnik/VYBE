package com.example.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.AccentPreset
import com.example.domain.model.EndOfQueueAction
import com.example.domain.model.EqualizerPreset
import com.example.domain.model.RepeatModeOption
import com.example.domain.model.SortOption
import com.example.domain.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.vybeDataStore: DataStore<Preferences> by preferencesDataStore(name = "vybe_settings")

data class UserSettings(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val accentPreset: AccentPreset = AccentPreset.ELECTRIC_BLUE,
    val animationsEnabled: Boolean = true,
    val endOfQueueAction: EndOfQueueAction = EndOfQueueAction.REPEAT_ALL,
    val autoPlayNext: Boolean = true,
    val autoSearchLyrics: Boolean = true,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatModeOption = RepeatModeOption.OFF,
    val hideShortTracks: Boolean = true,
    val minDurationSec: Int = 15,
    val excludedFolders: Set<String> = emptySet(),
    val safFolderUris: Set<String> = emptySet(),
    val sortOption: SortOption = SortOption.TITLE,
    val sortAscending: Boolean = true,
    val eqEnabled: Boolean = false,
    val eqPreset: EqualizerPreset = EqualizerPreset.NORMAL,
    val eqBandLevelsMb: List<Int> = listOf(0, 0, 0, 0, 0),
    val bassBoostStrength: Int = 0,
    val virtualizerStrength: Int = 0,
    val lastQueueTrackIds: List<Long> = emptyList(),
    val lastTrackId: Long = -1L,
    val lastPositionMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val preservePitch: Boolean = true,
)

class VybePreferences(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val ACCENT_PRESET = stringPreferencesKey("accent_preset")
        val ANIMATIONS_ENABLED = booleanPreferencesKey("animations_enabled")
        val END_OF_QUEUE = stringPreferencesKey("end_of_queue")
        val AUTO_PLAY_NEXT = booleanPreferencesKey("auto_play_next")
        val AUTO_SEARCH_LYRICS = booleanPreferencesKey("auto_search_lyrics")
        val SHUFFLE_ENABLED = booleanPreferencesKey("shuffle_enabled")
        val REPEAT_MODE = stringPreferencesKey("repeat_mode")
        val HIDE_SHORT_TRACKS = booleanPreferencesKey("hide_short_tracks")
        val MIN_DURATION_SEC = intPreferencesKey("min_duration_sec")
        val EXCLUDED_FOLDERS = stringSetPreferencesKey("excluded_folders")
        val SAF_FOLDER_URIS = stringSetPreferencesKey("saf_folder_uris")
        val SORT_OPTION = stringPreferencesKey("sort_option")
        val SORT_ASCENDING = booleanPreferencesKey("sort_ascending")
        val EQ_ENABLED = booleanPreferencesKey("eq_enabled")
        val EQ_PRESET = intPreferencesKey("eq_preset")
        val EQ_BAND_LEVELS = stringPreferencesKey("eq_band_levels")
        val BASS_BOOST = intPreferencesKey("bass_boost")
        val VIRTUALIZER = intPreferencesKey("virtualizer")
        val LAST_QUEUE_IDS = stringPreferencesKey("last_queue_ids")
        val LAST_TRACK_ID = longPreferencesKey("last_track_id")
        val LAST_POSITION_MS = longPreferencesKey("last_position_ms")
        val PLAYBACK_SPEED = floatPreferencesKey("playback_speed")
        val PRESERVE_PITCH = booleanPreferencesKey("preserve_pitch")
    }

    val settingsFlow: Flow<UserSettings> = context.vybeDataStore.data.map { prefs ->
        val bandLevels = prefs[Keys.EQ_BAND_LEVELS]
            ?.split(",")
            ?.mapNotNull { it.trim().toIntOrNull() }
            ?.takeIf { it.isNotEmpty() }
            ?: listOf(0, 0, 0, 0, 0)

        val queueIds = prefs[Keys.LAST_QUEUE_IDS]
            ?.split(",")
            ?.mapNotNull { it.trim().toLongOrNull() }
            ?: emptyList()

        UserSettings(
            themeMode = ThemeMode.fromKey(prefs[Keys.THEME_MODE]),
            accentPreset = AccentPreset.fromKey(prefs[Keys.ACCENT_PRESET]),
            animationsEnabled = prefs[Keys.ANIMATIONS_ENABLED] ?: true,
            endOfQueueAction = EndOfQueueAction.fromKey(prefs[Keys.END_OF_QUEUE]),
            autoPlayNext = prefs[Keys.AUTO_PLAY_NEXT] ?: true,
            autoSearchLyrics = prefs[Keys.AUTO_SEARCH_LYRICS] ?: true,
            shuffleEnabled = prefs[Keys.SHUFFLE_ENABLED] ?: false,
            repeatMode = RepeatModeOption.fromKey(prefs[Keys.REPEAT_MODE]),
            hideShortTracks = prefs[Keys.HIDE_SHORT_TRACKS] ?: true,
            minDurationSec = prefs[Keys.MIN_DURATION_SEC] ?: 15,
            excludedFolders = prefs[Keys.EXCLUDED_FOLDERS] ?: emptySet(),
            safFolderUris = prefs[Keys.SAF_FOLDER_URIS] ?: emptySet(),
            sortOption = SortOption.fromKey(prefs[Keys.SORT_OPTION]),
            sortAscending = prefs[Keys.SORT_ASCENDING] ?: true,
            eqEnabled = prefs[Keys.EQ_ENABLED] ?: false,
            eqPreset = EqualizerPreset.fromIndex(prefs[Keys.EQ_PRESET] ?: 0),
            eqBandLevelsMb = bandLevels,
            bassBoostStrength = prefs[Keys.BASS_BOOST] ?: 0,
            virtualizerStrength = prefs[Keys.VIRTUALIZER] ?: 0,
            lastQueueTrackIds = queueIds,
            lastTrackId = prefs[Keys.LAST_TRACK_ID] ?: -1L,
            lastPositionMs = prefs[Keys.LAST_POSITION_MS] ?: 0L,
            playbackSpeed = (prefs[Keys.PLAYBACK_SPEED] ?: 1.0f).coerceIn(0.5f, 2.0f),
            preservePitch = prefs[Keys.PRESERVE_PITCH] ?: true,
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.vybeDataStore.edit { it[Keys.THEME_MODE] = mode.key }
    }

    suspend fun setAccentPreset(preset: AccentPreset) {
        context.vybeDataStore.edit { it[Keys.ACCENT_PRESET] = preset.key }
    }

    suspend fun setAnimationsEnabled(enabled: Boolean) {
        context.vybeDataStore.edit { it[Keys.ANIMATIONS_ENABLED] = enabled }
    }

    suspend fun setEndOfQueueAction(action: EndOfQueueAction) {
        context.vybeDataStore.edit { it[Keys.END_OF_QUEUE] = action.key }
    }

    suspend fun setAutoPlayNext(enabled: Boolean) {
        context.vybeDataStore.edit { it[Keys.AUTO_PLAY_NEXT] = enabled }
    }

    suspend fun setAutoSearchLyrics(enabled: Boolean) {
        context.vybeDataStore.edit { it[Keys.AUTO_SEARCH_LYRICS] = enabled }
    }

    suspend fun setShuffleEnabled(enabled: Boolean) {
        context.vybeDataStore.edit { it[Keys.SHUFFLE_ENABLED] = enabled }
    }

    suspend fun setRepeatMode(mode: RepeatModeOption) {
        context.vybeDataStore.edit { it[Keys.REPEAT_MODE] = mode.key }
    }

    suspend fun setHideShortTracks(hide: Boolean) {
        context.vybeDataStore.edit { it[Keys.HIDE_SHORT_TRACKS] = hide }
    }

    suspend fun setMinDurationSec(seconds: Int) {
        context.vybeDataStore.edit { it[Keys.MIN_DURATION_SEC] = seconds.coerceIn(0, 120) }
    }

    suspend fun addExcludedFolder(folderPath: String) {
        context.vybeDataStore.edit { prefs ->
            val current = prefs[Keys.EXCLUDED_FOLDERS] ?: emptySet()
            prefs[Keys.EXCLUDED_FOLDERS] = current + folderPath
        }
    }

    suspend fun removeExcludedFolder(folderPath: String) {
        context.vybeDataStore.edit { prefs ->
            val current = prefs[Keys.EXCLUDED_FOLDERS] ?: emptySet()
            prefs[Keys.EXCLUDED_FOLDERS] = current - folderPath
        }
    }

    suspend fun addSafFolderUri(uri: String) {
        context.vybeDataStore.edit { prefs ->
            val current = prefs[Keys.SAF_FOLDER_URIS] ?: emptySet()
            prefs[Keys.SAF_FOLDER_URIS] = current + uri
        }
    }

    suspend fun removeSafFolderUri(uri: String) {
        context.vybeDataStore.edit { prefs ->
            val current = prefs[Keys.SAF_FOLDER_URIS] ?: emptySet()
            prefs[Keys.SAF_FOLDER_URIS] = current - uri
        }
    }

    suspend fun setSort(option: SortOption, ascending: Boolean) {
        context.vybeDataStore.edit { prefs ->
            prefs[Keys.SORT_OPTION] = option.key
            prefs[Keys.SORT_ASCENDING] = ascending
        }
    }

    suspend fun setEqEnabled(enabled: Boolean) {
        context.vybeDataStore.edit { it[Keys.EQ_ENABLED] = enabled }
    }

    suspend fun setEqProfile(
        preset: EqualizerPreset,
        bandLevelsMb: List<Int>,
        bassBoost: Int,
        virtualizer: Int,
    ) {
        context.vybeDataStore.edit { prefs ->
            prefs[Keys.EQ_PRESET] = preset.index
            prefs[Keys.EQ_BAND_LEVELS] = bandLevelsMb.joinToString(",")
            prefs[Keys.BASS_BOOST] = bassBoost.coerceIn(0, 1000)
            prefs[Keys.VIRTUALIZER] = virtualizer.coerceIn(0, 1000)
        }
    }

    suspend fun savePlaybackSnapshot(
        queueTrackIds: List<Long>,
        currentTrackId: Long,
        positionMs: Long,
    ) {
        context.vybeDataStore.edit { prefs ->
            prefs[Keys.LAST_QUEUE_IDS] = queueTrackIds.take(500).joinToString(",")
            prefs[Keys.LAST_TRACK_ID] = currentTrackId
            prefs[Keys.LAST_POSITION_MS] = positionMs.coerceAtLeast(0L)
        }
    }

    suspend fun setPlaybackSpeed(speed: Float) {
        context.vybeDataStore.edit {
            it[Keys.PLAYBACK_SPEED] = speed.coerceIn(0.5f, 2.0f)
        }
    }

    suspend fun setPreservePitch(preserve: Boolean) {
        context.vybeDataStore.edit {
            it[Keys.PRESERVE_PITCH] = preserve
        }
    }
}
