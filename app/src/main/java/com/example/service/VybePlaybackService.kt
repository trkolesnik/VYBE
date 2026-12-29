package com.example.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.example.MainActivity
import com.example.util.DeviceProfile
import com.example.R
import com.example.VybeApplication
import com.example.data.online.VybeNetworkClient
import com.example.domain.model.EndOfQueueAction
import com.example.domain.model.PlaybackAvailability
import com.example.domain.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class VybePlaybackService : MediaSessionService() {

    companion object {
        const val EXTRA_OPEN_PLAYER = "vybe_open_player"
        private const val NOTIFICATION_CHANNEL_ID = "vybe_playback_channel"
        private const val NOTIFICATION_ID = 4107
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var mediaSession: MediaSession? = null
    private var snapshotJob: Job? = null

    private val app: VybeApplication
        get() = application as VybeApplication

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(VybeNetworkClient.BROWSER_USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(10_000)
            .setReadTimeoutMs(15_000)
        val baseDataSourceFactory = DefaultDataSource.Factory(this, httpFactory)
        val dataSourceFactory = ResolvingDataSource.Factory(baseDataSourceFactory) { dataSpec ->
            val host = dataSpec.uri.host?.lowercase().orEmpty()
            when {
                host.contains("lmusic.kz") || host.contains("rs-cont.ru") -> {
                    dataSpec.withAdditionalHeaders(
                        mapOf(
                            "Referer" to "https://lmusic.kz/",
                            "Origin" to "https://lmusic.kz",
                        ),
                    )
                }
                host.contains("hitmos.fm") -> {
                    dataSpec.withAdditionalHeaders(
                        mapOf(
                            "Referer" to "https://hitmos.fm/",
                            "Origin" to "https://hitmos.fm",
                        ),
                    )
                }
                else -> dataSpec
            }
        }

        val isLowRam = DeviceProfile.isLowRam(this)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                if (isLowRam) 8_000 else 15_000,
                if (isLowRam) 20_000 else 45_000,
                1_500,
                3_000,
            )
            .setTargetBufferBytes(if (isLowRam) 6 * 1024 * 1024 else 16 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val player = ExoPlayer.Builder(this)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()

        app.audioEffectManager.attachToAudioSession(player.audioSessionId)
        serviceScope.launch {
            val saved = app.preferences.settingsFlow.first()
            val speed = saved.playbackSpeed.coerceIn(0.5f, 2.0f)
            val pitch = if (saved.preservePitch) 1.0f else speed
            player.playbackParameters = PlaybackParameters(speed, pitch)
        }

        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                app.audioEffectManager.attachToAudioSession(audioSessionId)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val trackId = mediaItem?.mediaId?.toLongOrNull()
                val extras = mediaItem?.mediaMetadata?.extras
                val isLive = extras?.getBoolean(EXTRA_IS_LIVE, false) == true
                if (trackId != null && !isLive) {
                    val isOnline = extras?.getBoolean(EXTRA_IS_ONLINE, false) == true
                    val sourceId = extras?.getString(EXTRA_SOURCE_ID)
                    serviceScope.launch {
                        val fallbackTrack = if (isOnline) {
                            app.onlineMusicRepository.getKnownOnlineTrack(trackId, sourceId)
                                ?: mediaItem.toVybeTrackOrNull()
                        } else {
                            null
                        }
                        app.musicRepository.recordTrackPlayed(trackId, fallbackTrack = fallbackTrack)
                    }
                }
                if (!isLive) {
                    persistCurrentSnapshot(player)
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    startPeriodicSnapshot(player)
                } else {
                    snapshotJob?.cancel()
                    persistCurrentSnapshot(player)
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    handleQueueEnded(player)
                }
            }
        })

        val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .setChannelId(NOTIFICATION_CHANNEL_ID)
            .setChannelName(R.string.notification_channel_name)
            .setNotificationId(NOTIFICATION_ID)
            .build()
        notificationProvider.setSmallIcon(R.drawable.ic_vybe_notification)
        setMediaNotificationProvider(notificationProvider)

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_PLAYER, true)
        }
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(sessionActivity)
            .setBitmapLoader(VybeBitmapLoader(this))
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        } else {
            persistCurrentSnapshot(player)
        }
    }

    override fun onDestroy() {
        snapshotJob?.cancel()
        mediaSession?.run {
            persistCurrentSnapshot(player)
            player.release()
            release()
            mediaSession = null
        }
        app.audioEffectManager.releaseEffects()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startPeriodicSnapshot(player: Player) {
        snapshotJob?.cancel()
        snapshotJob = serviceScope.launch {
            while (isActive) {
                delay(5000L)
                persistCurrentSnapshot(player)
            }
        }
    }

    private fun persistCurrentSnapshot(player: Player) {
        val count = player.mediaItemCount
        if (count == 0) return
        val ids = (0 until count).mapNotNull { index ->
            player.getMediaItemAt(index).mediaId.toLongOrNull()
        }
        if (ids.isEmpty()) return
        val currentId = player.currentMediaItem?.mediaId?.toLongOrNull() ?: ids.first()
        val pos = player.currentPosition.coerceAtLeast(0L)
        serviceScope.launch {
            app.preferences.savePlaybackSnapshot(
                queueTrackIds = ids,
                currentTrackId = currentId,
                positionMs = pos,
            )
        }
    }

    private fun handleQueueEnded(player: Player) {
        serviceScope.launch {
            val settings = app.preferences.settingsFlow.first()
            val lastItem = player.currentMediaItem
            val isLiveEnded = lastItem?.mediaMetadata?.extras?.getBoolean(EXTRA_IS_LIVE, false) == true
            if (isLiveEnded) return@launch
            val isOnlineEnded = lastItem?.mediaMetadata?.extras?.getBoolean(EXTRA_IS_ONLINE, false) == true ||
                lastItem?.localConfiguration?.uri?.scheme?.startsWith("http") == true
            val currentId = lastItem?.mediaId?.toLongOrNull()
            val endedSourceId = lastItem?.mediaMetadata?.extras?.getString(EXTRA_SOURCE_ID).orEmpty()

            when (QueueEndPolicy.decide(isOnlineTrackEnded = isOnlineEnded, userPreference = settings.endOfQueueAction)) {
                QueueEndDecision.STOP -> Unit
                QueueEndDecision.REPEAT_QUEUE_LOOP -> {
                    if (player.mediaItemCount > 0) {
                        player.seekTo(0, 0L)
                        player.playWhenReady = true
                        player.prepare()
                    }
                }
                QueueEndDecision.PLAY_RANDOM_TRACK -> {
                    val localPool = app.musicRepository.allTracksFlow.first()
                    val onlinePool = app.onlineMusicRepository.allKnownOnlineTracks()
                    val sameSourceOnlinePool = if (endedSourceId.isNotBlank()) {
                        onlinePool.filter { it.sourceId == endedSourceId && it.id != currentId }
                    } else {
                        emptyList()
                    }
                    val combined = if (isOnlineEnded) {
                        when {
                            sameSourceOnlinePool.isNotEmpty() -> sameSourceOnlinePool
                            onlinePool.any { it.id != currentId } -> onlinePool.filter { it.id != currentId }
                            else -> localPool
                        }
                    } else {
                        localPool
                    }
                    val candidates = combined.filter { it.id != currentId }.ifEmpty { combined }
                    if (candidates.isNotEmpty()) {
                        val randomTrack = candidates.random()
                        player.setMediaItem(randomTrack.toMediaItem())
                        player.prepare()
                        player.play()
                    }
                }
            }
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java) ?: return
            if (manager.getNotificationChannel(NOTIFICATION_CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    NOTIFICATION_CHANNEL_ID,
                    getString(R.string.notification_channel_name),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = getString(R.string.notification_channel_description)
                    setShowBadge(false)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }
}

enum class QueueEndDecision {
    STOP,
    REPEAT_QUEUE_LOOP,
    PLAY_RANDOM_TRACK,
}

object QueueEndPolicy {
    fun decide(
        isOnlineTrackEnded: Boolean,
        userPreference: EndOfQueueAction,
    ): QueueEndDecision {
        // VYBE 2.1+ rule:
        // - Online track ended -> automatically play random tracks next
        // - Local phone music ended -> loop in a circle (unless user explicitly changed setting)
        if (isOnlineTrackEnded) {
            return QueueEndDecision.PLAY_RANDOM_TRACK
        }
        return when (userPreference) {
            EndOfQueueAction.STOP -> QueueEndDecision.STOP
            EndOfQueueAction.REPEAT_ALL -> QueueEndDecision.REPEAT_QUEUE_LOOP
            EndOfQueueAction.PLAY_RANDOM -> QueueEndDecision.PLAY_RANDOM_TRACK
        }
    }
}

const val EXTRA_IS_ONLINE = "vybe_is_online"
const val EXTRA_SOURCE_ID = "vybe_source_id"
const val EXTRA_SOURCE_TRACK_ID = "vybe_source_track_id"
const val EXTRA_SOURCE_NAME = "vybe_source_name"
const val EXTRA_IS_PREVIEW = "vybe_is_preview"
const val EXTRA_IS_DOWNLOADABLE = "vybe_is_downloadable"
const val EXTRA_PLAYBACK_AVAILABILITY = "vybe_playback_availability"
const val EXTRA_ONLINE_ART_URL = "vybe_online_art_url"
const val EXTRA_DOWNLOAD_URL = "vybe_download_url"
const val EXTRA_FORMAT = "vybe_format"
const val EXTRA_DURATION_MS = "vybe_duration_ms"
const val EXTRA_LOCAL_OFFLINE_URI = "vybe_local_offline_uri"
const val EXTRA_IS_LIVE = "vybe_is_live"

fun Track.toMediaItem(): MediaItem {
    val resolvedArtworkUri = customArtPath
        ?.takeIf { it.isNotBlank() && java.io.File(it).exists() }
        ?.let { android.net.Uri.fromFile(java.io.File(it)) }
        ?: if (isOnline && !onlineArtUrl.isNullOrBlank()) {
            android.net.Uri.parse(onlineArtUrl)
        } else {
            android.net.Uri.parse(contentUri)
        }

    val extras = android.os.Bundle().apply {
        putBoolean(EXTRA_IS_ONLINE, isOnline)
        putString(EXTRA_SOURCE_ID, sourceId)
        putString(EXTRA_SOURCE_TRACK_ID, sourceTrackId)
        putString(EXTRA_SOURCE_NAME, sourceName)
        putBoolean(EXTRA_IS_PREVIEW, isPreview)
        putBoolean(EXTRA_IS_DOWNLOADABLE, isDownloadable)
        putString(EXTRA_PLAYBACK_AVAILABILITY, playbackAvailability.name)
        putString(EXTRA_ONLINE_ART_URL, onlineArtUrl)
        putString(EXTRA_DOWNLOAD_URL, downloadUrl)
        putString(EXTRA_FORMAT, format)
        putLong(EXTRA_DURATION_MS, durationMs)
        putString(EXTRA_LOCAL_OFFLINE_URI, localOfflineUri)
        putBoolean(EXTRA_IS_LIVE, isLive)
    }

    val metadata = MediaMetadata.Builder()
        .setTitle(title)
        .setDisplayTitle(title)
        .setArtist(artist)
        .setSubtitle(artist)
        .setAlbumTitle(album)
        .setAlbumArtist(artist)
        .setDurationMs(durationMs.takeIf { it > 0L })
        .setIsBrowsable(false)
        .setIsPlayable(true)
        .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
        .setArtworkUri(resolvedArtworkUri)
        .setExtras(extras)
        .build()

    val playbackUri = localOfflineUri?.takeIf { it.isNotBlank() }
        ?: streamUrl?.takeIf { it.isNotBlank() }
        ?: contentUri

    return MediaItem.Builder()
        .setMediaId(id.toString())
        .setUri(playbackUri)
        .setMediaMetadata(metadata)
        .build()
}

fun MediaItem.toVybeTrackOrNull(): Track? {
    val id = mediaId.toLongOrNull() ?: return null
    val uri = localConfiguration?.uri?.toString() ?: return null
    val extras = mediaMetadata.extras
    val isOnline = extras?.getBoolean(EXTRA_IS_ONLINE, false) == true || uri.startsWith("http")
    val onlineArt = extras?.getString(EXTRA_ONLINE_ART_URL)
        ?: mediaMetadata.artworkUri?.toString()?.takeIf { it.startsWith("http") }
    val localOfflineUri = extras?.getString(EXTRA_LOCAL_OFFLINE_URI)
    val availabilityName = extras?.getString(EXTRA_PLAYBACK_AVAILABILITY)
    val availability = PlaybackAvailability.entries.firstOrNull { it.name == availabilityName }
        ?: if (extras?.getBoolean(EXTRA_IS_PREVIEW, false) == true) {
            PlaybackAvailability.PREVIEW_ONLY
        } else {
            PlaybackAvailability.FULL_STREAM_AND_DOWNLOAD
        }
    return Track(
        id = id,
        title = mediaMetadata.title?.toString() ?: "Без названия",
        artist = mediaMetadata.artist?.toString() ?: "Неизвестный исполнитель",
        album = mediaMetadata.albumTitle?.toString() ?: "Сингл",
        albumId = 0L,
        durationMs = extras?.getLong(EXTRA_DURATION_MS, 0L) ?: 0L,
        contentUri = uri,
        albumArtUri = onlineArt,
        filePath = if (isOnline) "" else uri,
        folderName = if (isOnline) "Онлайн" else "Музыка",
        folderPath = "",
        genre = null,
        sizeBytes = 0L,
        format = extras?.getString(EXTRA_FORMAT) ?: if (isOnline) "ONLINE" else "AUDIO",
        dateAddedSec = 0L,
        isOnline = isOnline,
        sourceId = extras?.getString(EXTRA_SOURCE_ID) ?: if (isOnline) "online" else "local",
        sourceTrackId = extras?.getString(EXTRA_SOURCE_TRACK_ID).orEmpty(),
        sourceName = extras?.getString(EXTRA_SOURCE_NAME) ?: if (isOnline) "Онлайн" else "Локальный файл",
        streamUrl = if (isOnline) (uri.takeIf { it.startsWith("http") }) else null,
        downloadUrl = extras?.getString(EXTRA_DOWNLOAD_URL),
        isDownloadable = extras?.getBoolean(EXTRA_IS_DOWNLOADABLE, false) == true,
        isPreview = extras?.getBoolean(EXTRA_IS_PREVIEW, false) == true,
        playbackAvailability = availability,
        onlineArtUrl = onlineArt,
        localOfflineUri = localOfflineUri,
        isLive = extras?.getBoolean(EXTRA_IS_LIVE, false) == true,
    )
}
