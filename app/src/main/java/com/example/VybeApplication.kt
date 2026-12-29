package com.example

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.example.data.cloud.VybeCloudRepository
import com.example.data.db.VybeDatabase
import com.example.data.local.MediaStoreScanner
import com.example.data.online.OnlineMusicRepository
import com.example.data.online.VybeDownloadManager
import com.example.data.prefs.VybePreferences
import com.example.data.recommendation.MyWaveEngine
import com.example.data.repository.CustomArtworkManager
import com.example.data.repository.LyricsRepository
import com.example.data.repository.MusicRepository
import com.example.player.AudioEffectManager
import com.example.player.PlaybackController
import com.example.util.VybeImageLoaderFactory

class VybeApplication : Application(), ImageLoaderFactory {

    lateinit var database: VybeDatabase
        private set

    lateinit var preferences: VybePreferences
        private set

    lateinit var scanner: MediaStoreScanner
        private set

    lateinit var customArtworkManager: CustomArtworkManager
        private set

    lateinit var lyricsRepository: LyricsRepository
        private set

    lateinit var musicRepository: MusicRepository
        private set

    lateinit var onlineMusicRepository: OnlineMusicRepository
        private set

    lateinit var myWaveEngine: MyWaveEngine
        private set

    lateinit var downloadManager: VybeDownloadManager
        private set

    lateinit var audioEffectManager: AudioEffectManager
        private set

    lateinit var playbackController: PlaybackController
        private set

    lateinit var cloudRepository: VybeCloudRepository
        private set

    override fun onCreate() {
        super.onCreate()
        database = VybeDatabase.getInstance(this)
        preferences = VybePreferences(this)
        scanner = MediaStoreScanner(this)
        customArtworkManager = CustomArtworkManager(
            context = this,
            customArtworkDao = database.customArtworkDao(),
        )
        lyricsRepository = LyricsRepository(
            context = this,
            lyricsDao = database.trackLyricsDao(),
        )
        musicRepository = MusicRepository(
            scanner = scanner,
            trackStatDao = database.trackStatDao(),
            playlistDao = database.playlistDao(),
            searchHistoryDao = database.searchHistoryDao(),
            preferences = preferences,
            customArtworkManager = customArtworkManager,
            savedTrackDao = database.savedTrackDao(),
            favoriteArtistDao = database.favoriteArtistDao(),
            downloadDao = database.downloadDao(),
        )
        onlineMusicRepository = OnlineMusicRepository(
            context = this,
            trackStatDao = database.trackStatDao(),
            downloadDao = database.downloadDao(),
            favoriteArtistDao = database.favoriteArtistDao(),
            savedTrackDao = database.savedTrackDao(),
            waveDao = database.waveDao(),
        )
        myWaveEngine = MyWaveEngine(
            context = this,
            musicRepository = musicRepository,
            onlineRepository = onlineMusicRepository,
            trackStatDao = database.trackStatDao(),
            favoriteArtistDao = database.favoriteArtistDao(),
            waveDao = database.waveDao(),
        )
        downloadManager = VybeDownloadManager(
            context = this,
            downloadDao = database.downloadDao(),
            customArtworkManager = customArtworkManager,
            savedTrackDao = database.savedTrackDao(),
            findScannedTrackId = { contentUri, filePath ->
                musicRepository.findTrackIdByContentOrPath(contentUri, filePath)
            },
            onTrackDownloaded = { musicRepository.scanLibrary() },
        )
        audioEffectManager = AudioEffectManager(preferences)
        playbackController = PlaybackController(
            context = this,
            repository = musicRepository,
            preferences = preferences,
            onlineRepository = onlineMusicRepository,
        )
        cloudRepository = VybeCloudRepository(this)
    }

    override fun newImageLoader(): ImageLoader {
        return VybeImageLoaderFactory.create(this) { title, artist ->
            onlineMusicRepository.lookupOnlineArtworkFallback(title, artist)
        }
    }
}
