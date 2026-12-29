package com.example.player

import android.content.ComponentName
import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.data.db.TrackStatEntity
import com.example.data.online.OnlineDiagnosticsLogger
import com.example.data.online.OnlineMusicRepository
import com.example.data.online.StrictFullTrackFilter
import com.example.data.online.VybeNetworkClient
import com.example.data.prefs.VybePreferences
import com.example.data.repository.MusicRepository
import com.example.data.repository.TrackPersistenceMapper
import com.example.domain.model.OnlineErrorType
import com.example.domain.model.PlaybackAvailability
import com.example.domain.model.PlaybackProgressState
import com.example.domain.model.PlaybackUiState
import com.example.domain.model.RepeatModeOption
import com.example.domain.model.Track
import com.example.util.DeviceProfile
import com.example.service.EXTRA_IS_ONLINE
import com.example.service.EXTRA_SOURCE_ID
import com.example.service.EXTRA_SOURCE_TRACK_ID
import com.example.service.VybePlaybackService
import com.example.service.toMediaItem
import com.example.service.toVybeTrackOrNull
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

class PlaybackController(
    private val context: Context,
    private val repository: MusicRepository,
    private val preferences: VybePreferences,
    private val onlineRepository: OnlineMusicRepository? = null,
    private val networkChecker: () -> Boolean = { VybeNetworkClient.isNetworkAvailable(context) },
) {
    private data class PendingQueueRequest(
        val tracks: List<Track>,
        val startIndex: Int,
        val shuffle: Boolean,
        val contextTitle: String,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null

    private var positionPollJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var hasAttemptedRestore = false
    private var pendingQueueRequest: PendingQueueRequest? = null
    private var expectedActiveTrackKey: String? = null

    private val _uiState = MutableStateFlow(PlaybackUiState())
    val uiState: StateFlow<PlaybackUiState> = _uiState.asStateFlow()

    private val _progressState = MutableStateFlow(PlaybackProgressState())
    val progressState: StateFlow<PlaybackProgressState> = _progressState.asStateFlow()

    private val pollIntervalMs: Long = if (DeviceProfile.isLowRam(context)) 650L else 400L

    private val trackLookup = ConcurrentHashMap<Long, Track>()
    private val onlineTrackLookup = ConcurrentHashMap<String, Track>()
    @Volatile
    private var latestStatsMap: Map<Long, TrackStatEntity> = emptyMap()
    private var currentContextTitle: String = ""

    init {
        scope.launch {
            combine(
                repository.unifiedTrackMapFlow,
                repository.trackStatsMapFlow,
            ) { unifiedMap, statMap ->
                unifiedMap to statMap
            }.collect { (unifiedMap, statMap) ->
                latestStatsMap = statMap
                trackLookup.clear()
                trackLookup.putAll(unifiedMap)
                for ((key, existing) in onlineTrackLookup) {
                    val refreshed = unifiedMap[existing.id] ?: applyStatAndOffline(existing, statMap, unifiedMap)
                    onlineTrackLookup[key] = refreshed
                }
                refreshActiveMediaMetadataIfNeeded()
                _uiState.update { state ->
                    state.copy(
                        currentTrack = state.currentTrack?.let { applyStatAndOffline(it, statMap, unifiedMap) },
                        queue = state.queue.map { applyStatAndOffline(it, statMap, unifiedMap) },
                    )
                }
                syncFromPlayer()
                if (!hasAttemptedRestore && unifiedMap.isNotEmpty()) {
                    restoreLastSessionIfIdle()
                }
            }
        }
    }

    private fun applyStatAndOffline(
        track: Track,
        statMap: Map<Long, TrackStatEntity> = latestStatsMap,
        unifiedMap: Map<Long, Track> = trackLookup,
    ): Track {
        val unified = unifiedMap[track.id]
        val stat = statMap[track.id]
        val offlineUri = track.localOfflineUri ?: unified?.localOfflineUri
        return track.copy(
            isFavorite = stat?.isFavorite ?: unified?.isFavorite ?: track.isFavorite,
            playCount = stat?.playCount ?: unified?.playCount ?: track.playCount,
            lastPlayedAt = stat?.lastPlayedAt ?: unified?.lastPlayedAt ?: track.lastPlayedAt,
            customArtPath = track.customArtPath ?: unified?.customArtPath,
            localOfflineUri = offlineUri,
        )
    }

    fun connect() {
        if (controllerFuture != null) return
        val sessionToken = SessionToken(context, ComponentName(context, VybePlaybackService::class.java))
        val future = MediaController.Builder(context, sessionToken).buildAsync()
        controllerFuture = future
        future.addListener(
            {
                runCatching {
                    val mc = future.get()
                    controller = mc
                    attachPlayerListener(mc)
                    applySavedPlaybackModes(mc)
                    val pending = pendingQueueRequest
                    if (pending != null) {
                        pendingQueueRequest = null
                        dispatchQueueToController(mc, pending)
                    } else {
                        syncFromPlayer()
                        restoreLastSessionIfIdle()
                    }
                }
            },
            MoreExecutors.directExecutor(),
        )
    }

    fun disconnect() {
        positionPollJob?.cancel()
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        controller = null
    }

    private fun attachPlayerListener(mc: MediaController) {
        mc.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                if (events.containsAny(
                        Player.EVENT_TIMELINE_CHANGED,
                        Player.EVENT_MEDIA_ITEM_TRANSITION,
                        Player.EVENT_IS_PLAYING_CHANGED,
                        Player.EVENT_PLAYBACK_STATE_CHANGED,
                        Player.EVENT_REPEAT_MODE_CHANGED,
                        Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                        Player.EVENT_VOLUME_CHANGED,
                        Player.EVENT_PLAYBACK_PARAMETERS_CHANGED,
                        Player.EVENT_PLAYER_ERROR,
                        Player.EVENT_MEDIA_METADATA_CHANGED,
                    )
                ) {
                    syncFromPlayer()
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) startPositionPolling() else positionPollJob?.cancel()
                syncFromPlayer()
            }

            override fun onPlayerError(error: PlaybackException) {
                val cur = _uiState.value.currentTrack
                val detail = error.cause?.localizedMessage ?: error.message ?: error.errorCodeName
                val msg = if (cur?.isLive == true) {
                    "Радиостанция «${cur.title}» временно недоступна"
                } else if (cur?.isOnline == true) {
                    "Не удалось воспроизвести трек «${cur.title}»: $detail"
                } else {
                    "Не удалось воспроизвести файл: возможно, он перемещён или удалён"
                }
                if (cur?.isOnline == true) {
                    OnlineDiagnosticsLogger.log(
                        providerName = cur.sourceName,
                        query = "${cur.artist} — ${cur.title}",
                        errorType = OnlineErrorType.PLAYBACK_ERROR,
                        playbackError = "[${error.errorCodeName}] $detail (sourceId=${cur.sourceId}, trackId=${cur.sourceTrackId})",
                        message = "Сбой ExoPlayer при воспроизведении трека «${cur.title}»",
                    )
                }
                _uiState.update {
                    it.copy(
                        isPlaying = false,
                        errorMessage = msg,
                    )
                }
            }
        })
        if (mc.isPlaying) {
            startPositionPolling()
        }
    }

    private fun applySavedPlaybackModes(mc: MediaController) {
        scope.launch {
            val settings = preferences.settingsFlow.first()
            mc.shuffleModeEnabled = settings.shuffleEnabled
            mc.repeatMode = when (settings.repeatMode) {
                RepeatModeOption.OFF -> Player.REPEAT_MODE_OFF
                RepeatModeOption.ALL -> Player.REPEAT_MODE_ALL
                RepeatModeOption.ONE -> Player.REPEAT_MODE_ONE
            }
            val savedSpeed = settings.playbackSpeed.coerceIn(0.5f, 2.0f)
            val savedPitch = if (settings.preservePitch) 1.0f else savedSpeed
            mc.playbackParameters = PlaybackParameters(savedSpeed, savedPitch)
            _uiState.update {
                it.copy(
                    playbackSpeed = savedSpeed,
                    preservePitch = settings.preservePitch,
                )
            }
            syncFromPlayer()
        }
    }

    private fun restoreLastSessionIfIdle() {
        val mc = controller ?: return
        if (hasAttemptedRestore || pendingQueueRequest != null) return
        if (mc.mediaItemCount > 0 || trackLookup.isEmpty()) {
            hasAttemptedRestore = mc.mediaItemCount > 0
            return
        }
        hasAttemptedRestore = true
        scope.launch {
            val settings = preferences.settingsFlow.first()
            if (settings.lastQueueTrackIds.isEmpty()) return@launch
            val missingNegativeIds = settings.lastQueueTrackIds.filter { it < 0L && !trackLookup.containsKey(it) }
            val extraSnapshots = if (missingNegativeIds.isNotEmpty()) {
                repository.resolveSnapshotByIds(missingNegativeIds)
            } else {
                emptyMap()
            }
            val onlineAvailable = networkChecker()
            val queueTracks = settings.lastQueueTrackIds.mapNotNull { id ->
                val found = trackLookup[id] ?: extraSnapshots[id]
                if (found != null && found.isOnline && !onlineAvailable &&
                    !TrackPersistenceMapper.isTrackPlayableOffline(context, found)
                ) {
                    null
                } else {
                    found
                }
            }
            if (queueTracks.isEmpty()) return@launch
            val startIdx = queueTracks.indexOfFirst { it.id == settings.lastTrackId }.coerceAtLeast(0)
            val startPos = settings.lastPositionMs.coerceAtLeast(0L)
            mc.setMediaItems(queueTracks.map { it.toMediaItem() }, startIdx, startPos)
            mc.prepare()
            mc.pause()
            syncFromPlayer()
        }
    }

    fun playQueue(
        tracks: List<Track>,
        startIndex: Int = 0,
        shuffle: Boolean = false,
        contextTitle: String = "",
    ) {
        if (tracks.isEmpty()) return
        val hasNetwork = networkChecker()
        var blockedOfflineCount = 0
        val playableTracks = tracks.mapNotNull { rawTrack ->
            val track = applyStatAndOffline(rawTrack)
            if (!track.isOnline) {
                track
            } else {
                val rejection = StrictFullTrackFilter.rejectionReason(track)
                if (rejection != null) {
                    OnlineDiagnosticsLogger.log(
                        providerName = track.sourceName.ifBlank { track.sourceId },
                        query = "${track.artist} — ${track.title}",
                        excludedPreviewReason = rejection,
                        errorType = if (track.isPreview || track.playbackAvailability == PlaybackAvailability.PREVIEW_ONLY) {
                            OnlineErrorType.PREVIEW_ONLY_SOURCE
                        } else {
                            OnlineErrorType.FULL_VERSION_UNAVAILABLE
                        },
                        message = "Отклонён запуск неполного трека «${track.title}»",
                    )
                    null
                } else if (!hasNetwork && !TrackPersistenceMapper.isTrackPlayableOffline(context, track)) {
                    blockedOfflineCount++
                    null
                } else {
                    track
                }
            }
        }
        if (playableTracks.isEmpty()) {
            val sample = tracks.firstOrNull()
            val errorMsg = if (blockedOfflineCount > 0) {
                "Нет подключения к интернету. Чтобы слушать «${sample?.title ?: "трек"}» офлайн, скачайте его заранее."
            } else {
                val errType = if (sample?.isPreview == true || sample?.playbackAvailability == PlaybackAvailability.PREVIEW_ONLY) {
                    OnlineErrorType.PREVIEW_ONLY_SOURCE
                } else {
                    OnlineErrorType.FULL_VERSION_UNAVAILABLE
                }
                "${errType.title}: ${errType.defaultMessage}"
            }
            _uiState.update { it.copy(errorMessage = errorMsg) }
            return
        }

        val mappedStart = tracks.getOrNull(startIndex)?.let { chosen ->
            playableTracks.indexOfFirst { it.id == chosen.id && it.sourceId == chosen.sourceId }
                .takeIf { it >= 0 }
        } ?: startIndex.coerceIn(0, playableTracks.lastIndex)

        playableTracks.filter { it.isOnline && !it.isLive }.forEach { registerOnlineTrack(it) }
        onlineRepository?.registerTracks(playableTracks.filter { !it.isLive })
        scope.launch {
            repository.saveTrackSnapshots(playableTracks.filter { !it.isLive })
        }

        val request = PendingQueueRequest(
            tracks = playableTracks,
            startIndex = mappedStart,
            shuffle = shuffle,
            contextTitle = contextTitle,
        )

        val targetTrack = playableTracks[mappedStart]
        currentContextTitle = contextTitle
        expectedActiveTrackKey = compositeKey(targetTrack)
        _progressState.update {
            it.copy(
                positionMs = 0L,
                durationMs = targetTrack.durationMs,
            )
        }
        _uiState.update { state ->
            state.copy(
                currentTrack = targetTrack,
                queue = playableTracks,
                currentIndex = mappedStart,
                contextTitle = contextTitle.ifBlank { targetTrack.album },
                isPlaying = true,
                positionMs = 0L,
                durationMs = targetTrack.durationMs,
                shuffleEnabled = shuffle,
                isLive = targetTrack.isLive,
                errorMessage = if (blockedOfflineCount > 0) {
                    "Офлайн-режим: пропущено нескачанных онлайн-треков ($blockedOfflineCount)"
                } else {
                    null
                },
            )
        }

        val mc = controller
        if (mc == null) {
            pendingQueueRequest = request
            connect()
            return
        }
        pendingQueueRequest = null
        dispatchQueueToController(mc, request)
    }

    private fun dispatchQueueToController(mc: MediaController, request: PendingQueueRequest) {
        val targetTrack = request.tracks[request.startIndex]
        if (targetTrack.isOnline) {
            OnlineDiagnosticsLogger.log(
                providerName = targetTrack.sourceName,
                query = "${targetTrack.artist} — ${targetTrack.title}",
                entityTypesSummary = "TRACK(sourceId=${targetTrack.sourceId}, trackId=${targetTrack.sourceTrackId})",
                message = "Запуск полного потока в ExoPlayer",
            )
        }
        currentContextTitle = request.contextTitle
        expectedActiveTrackKey = compositeKey(targetTrack)
        mc.shuffleModeEnabled = request.shuffle
        scope.launch { preferences.setShuffleEnabled(request.shuffle) }
        mc.setMediaItems(request.tracks.map { it.toMediaItem() }, request.startIndex, 0L)
        mc.prepare()
        mc.play()
        syncFromPlayer()
    }

    fun playSingle(track: Track, contextTitle: String = "") {
        playQueue(listOf(track), 0, contextTitle = contextTitle)
    }

    private fun registerOnlineTrack(track: Track) {
        onlineTrackLookup[compositeKey(track)] = track
    }

    private fun compositeKey(track: Track): String = "${track.sourceId}:${track.id}"

    private fun refreshActiveMediaMetadataIfNeeded() {
        val mc = controller ?: return
        val count = mc.mediaItemCount
        if (count == 0) return
        for (i in 0 until count) {
            val item = mc.getMediaItemAt(i)
            val isOnline = item.mediaMetadata.extras?.getBoolean(EXTRA_IS_ONLINE, false) == true
            if (isOnline) continue
            val id = item.mediaId.toLongOrNull() ?: continue
            val updated = trackLookup[id] ?: continue
            val newItem = updated.toMediaItem()
            if (item.mediaMetadata.artworkUri != newItem.mediaMetadata.artworkUri) {
                mc.replaceMediaItem(i, newItem)
            }
        }
    }

    fun playNextInQueue(track: Track) {
        if (track.isOnline) {
            registerOnlineTrack(track)
            onlineRepository?.registerTracks(listOf(track))
        }
        val mc = controller ?: return
        if (mc.mediaItemCount == 0) {
            playSingle(track)
            return
        }
        val insertIdx = (mc.currentMediaItemIndex + 1).coerceIn(0, mc.mediaItemCount)
        mc.addMediaItem(insertIdx, track.toMediaItem())
        syncFromPlayer()
    }

    fun addToQueue(track: Track) {
        if (track.isOnline) {
            registerOnlineTrack(track)
            onlineRepository?.registerTracks(listOf(track))
        }
        val mc = controller ?: return
        if (mc.mediaItemCount == 0) {
            playSingle(track)
            return
        }
        mc.addMediaItem(track.toMediaItem())
        syncFromPlayer()
    }

    fun removeFromQueue(index: Int) {
        val mc = controller ?: return
        if (index in 0 until mc.mediaItemCount) {
            mc.removeMediaItem(index)
            syncFromPlayer()
        }
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        val mc = controller ?: return
        if (fromIndex in 0 until mc.mediaItemCount && toIndex in 0 until mc.mediaItemCount && fromIndex != toIndex) {
            mc.moveMediaItem(fromIndex, toIndex)
            syncFromPlayer()
        }
    }

    fun jumpToQueueIndex(index: Int) {
        val mc = controller ?: return
        if (index in 0 until mc.mediaItemCount) {
            expectedActiveTrackKey = null
            mc.seekTo(index, 0L)
            mc.play()
            syncFromPlayer()
        }
    }

    fun clearQueue() {
        expectedActiveTrackKey = null
        pendingQueueRequest = null
        val mc = controller ?: return
        mc.clearMediaItems()
        syncFromPlayer()
    }

    fun togglePlayPause() {
        val mc = controller ?: return
        if (mc.mediaItemCount == 0) return
        if (mc.playbackState == Player.STATE_IDLE) {
            mc.prepare()
        }
        if (mc.isPlaying) {
            mc.pause()
        } else {
            mc.play()
        }
    }

    fun skipToNext() {
        expectedActiveTrackKey = null
        val mc = controller ?: return
        if (mc.hasNextMediaItem()) {
            mc.seekToNextMediaItem()
            mc.play()
        }
    }

    fun skipToPrevious() {
        expectedActiveTrackKey = null
        val mc = controller ?: return
        if (mc.currentPosition > 3000L || !mc.hasPreviousMediaItem()) {
            mc.seekTo(0L)
        } else {
            mc.seekToPreviousMediaItem()
        }
    }

    fun seekTo(positionMs: Long) {
        if (_uiState.value.isLive) return
        val mc = controller ?: return
        val clamped = positionMs.coerceIn(0L, mc.duration.coerceAtLeast(0L))
        mc.seekTo(clamped)
        _progressState.update { it.copy(positionMs = clamped) }
    }

    fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        controller?.volume = clamped
        _uiState.update { it.copy(volume = clamped) }
    }

    fun setPlaybackSpeed(speed: Float) {
        val rounded = ((speed.coerceIn(0.5f, 2.0f)) * 100f).roundToInt() / 100f
        val preservePitch = _uiState.value.preservePitch
        val targetPitch = if (preservePitch) 1.0f else rounded
        controller?.playbackParameters = PlaybackParameters(rounded, targetPitch)
        _uiState.update { it.copy(playbackSpeed = rounded) }
        scope.launch { preferences.setPlaybackSpeed(rounded) }
    }

    fun setPreservePitch(preserve: Boolean) {
        val currentSpeed = _uiState.value.playbackSpeed.coerceIn(0.5f, 2.0f)
        val targetPitch = if (preserve) 1.0f else currentSpeed
        controller?.playbackParameters = PlaybackParameters(currentSpeed, targetPitch)
        _uiState.update { it.copy(preservePitch = preserve) }
        scope.launch { preferences.setPreservePitch(preserve) }
    }

    fun toggleShuffle() {
        val mc = controller ?: return
        val next = !mc.shuffleModeEnabled
        mc.shuffleModeEnabled = next
        scope.launch { preferences.setShuffleEnabled(next) }
        syncFromPlayer()
    }

    fun setShuffleEnabled(enabled: Boolean) {
        val mc = controller ?: return
        mc.shuffleModeEnabled = enabled
        scope.launch { preferences.setShuffleEnabled(enabled) }
        syncFromPlayer()
    }

    fun cycleRepeatMode() {
        val next = when (_uiState.value.repeatMode) {
            RepeatModeOption.OFF -> RepeatModeOption.ALL
            RepeatModeOption.ALL -> RepeatModeOption.ONE
            RepeatModeOption.ONE -> RepeatModeOption.OFF
        }
        setRepeatMode(next)
    }

    fun setRepeatMode(mode: RepeatModeOption) {
        val mc = controller ?: return
        mc.repeatMode = when (mode) {
            RepeatModeOption.OFF -> Player.REPEAT_MODE_OFF
            RepeatModeOption.ALL -> Player.REPEAT_MODE_ALL
            RepeatModeOption.ONE -> Player.REPEAT_MODE_ONE
        }
        scope.launch { preferences.setRepeatMode(mode) }
        syncFromPlayer()
    }

    fun startSleepTimer(minutes: Int) {
        sleepTimerJob?.cancel()
        if (minutes <= 0) {
            _progressState.update { it.copy(sleepTimerRemainingMs = null) }
            _uiState.update { it.copy(sleepTimerRemainingMs = null) }
            return
        }
        var remaining = minutes * 60_000L
        _progressState.update { it.copy(sleepTimerRemainingMs = remaining) }
        _uiState.update { it.copy(sleepTimerRemainingMs = remaining) }
        sleepTimerJob = scope.launch {
            while (remaining > 0L && isActive) {
                delay(1000L)
                remaining -= 1000L
                _progressState.update { it.copy(sleepTimerRemainingMs = remaining.coerceAtLeast(0L)) }
            }
            if (isActive) {
                controller?.pause()
                _progressState.update { it.copy(sleepTimerRemainingMs = null) }
                _uiState.update { it.copy(sleepTimerRemainingMs = null) }
            }
        }
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        _progressState.update { it.copy(sleepTimerRemainingMs = null) }
        _uiState.update { it.copy(sleepTimerRemainingMs = null) }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    private fun startPositionPolling() {
        positionPollJob?.cancel()
        positionPollJob = scope.launch {
            while (isActive) {
                val mc = controller ?: break
                if (_uiState.value.isLive) {
                    delay(1200L)
                    continue
                }
                val pos = mc.currentPosition.coerceAtLeast(0L)
                val dur = mc.duration.coerceAtLeast(_uiState.value.currentTrack?.durationMs ?: 0L)
                val prev = _progressState.value
                if (prev.positionMs != pos || prev.durationMs != dur) {
                    _progressState.value = prev.copy(positionMs = pos, durationMs = dur)
                }
                delay(pollIntervalMs)
            }
        }
    }

    private fun syncFromPlayer() {
        val mc = controller
        if (mc == null) {
            _uiState.update { it.copy(isConnected = false) }
            return
        }
        if (pendingQueueRequest != null) return

        val queue = (0 until mc.mediaItemCount).mapNotNull { idx ->
            resolveTrackFromMediaItem(mc.getMediaItemAt(idx))
        }
        val currentIdx = mc.currentMediaItemIndex.takeIf { it in queue.indices } ?: -1
        val currentTrack = queue.getOrNull(currentIdx)

        // Prevent transient binder lag after setMediaItems() from flashing the previous track/source
        val expectedKey = expectedActiveTrackKey
        if (expectedKey != null && currentTrack != null) {
            if (compositeKey(currentTrack) == expectedKey) {
                expectedActiveTrackKey = null
            } else if (queue.any { compositeKey(it) == expectedKey }) {
                return
            } else {
                // Playlist/queue replaced with an external/new track; clear expectation if stale
                expectedActiveTrackKey = null
            }
        }

        val repeatOption = when (mc.repeatMode) {
            Player.REPEAT_MODE_ALL -> RepeatModeOption.ALL
            Player.REPEAT_MODE_ONE -> RepeatModeOption.ONE
            else -> RepeatModeOption.OFF
        }
        val isLiveNow = currentTrack?.isLive == true
        val duration = if (isLiveNow) 0L else (mc.duration.takeIf { it > 0L } ?: (currentTrack?.durationMs ?: 0L))

        val resolvedContext = currentContextTitle.ifBlank {
            if (isLiveNow) "Радио" else (currentTrack?.album ?: "Очередь воспроизведения")
        }

        val pos = if (isLiveNow) 0L else mc.currentPosition.coerceAtLeast(0L)
        _progressState.update { prev ->
            if (prev.positionMs == pos && prev.durationMs == duration) prev
            else prev.copy(positionMs = pos, durationMs = duration)
        }

        val playingNow = mc.isPlaying
        val shuffleNow = mc.shuffleModeEnabled
        val volNow = mc.volume.coerceIn(0f, 1f)
        val speedNow = mc.playbackParameters.speed.coerceIn(0.5f, 2.0f)

        _uiState.update { state ->
            if (state.isConnected &&
                state.currentIndex == currentIdx &&
                state.currentTrack == currentTrack &&
                state.contextTitle == resolvedContext &&
                state.isPlaying == playingNow &&
                state.durationMs == duration &&
                state.shuffleEnabled == shuffleNow &&
                state.repeatMode == repeatOption &&
                state.volume == volNow &&
                state.playbackSpeed == speedNow &&
                state.isLive == isLiveNow &&
                state.queue == queue
            ) {
                state
            } else {
                state.copy(
                    currentTrack = currentTrack,
                    queue = queue,
                    currentIndex = currentIdx,
                    contextTitle = resolvedContext,
                    isPlaying = playingNow,
                    durationMs = duration,
                    shuffleEnabled = shuffleNow,
                    repeatMode = repeatOption,
                    isConnected = true,
                    volume = volNow,
                    playbackSpeed = speedNow,
                    isLive = isLiveNow,
                )
            }
        }
    }

    internal fun resolveTrackFromMediaItem(item: MediaItem): Track? {
        val id = item.mediaId.toLongOrNull()
        val extras = item.mediaMetadata.extras
        val isOnline = extras?.getBoolean(EXTRA_IS_ONLINE, false) == true ||
            item.localConfiguration?.uri?.scheme?.startsWith("http") == true
        val sourceId = extras?.getString(EXTRA_SOURCE_ID).orEmpty()
        val sourceTrackId = extras?.getString(EXTRA_SOURCE_TRACK_ID).orEmpty()

        if (!isOnline && id != null && id > 0L) {
            trackLookup[id]?.let { return applyStatAndOffline(it) }
        }
        if (isOnline && id != null) {
            val scopedKey = "$sourceId:$id"
            val matchedLocal = onlineTrackLookup[scopedKey]
                ?: trackLookup[id]
                ?: onlineRepository?.getKnownOnlineTrack(id, sourceId.ifBlank { null })
            if (matchedLocal != null &&
                (sourceTrackId.isBlank() || matchedLocal.sourceTrackId == sourceTrackId || matchedLocal.sourceTrackId.isBlank())
            ) {
                return applyStatAndOffline(matchedLocal)
            }
        }
        return item.toVybeTrackOrNull()?.let { applyStatAndOffline(it) }
    }
}
