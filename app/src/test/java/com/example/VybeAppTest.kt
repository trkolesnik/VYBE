package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.DownloadEntity
import com.example.data.db.VybeDatabase
import com.example.data.local.MediaStoreScanner
import com.example.data.online.ArchiveSearchDoc
import com.example.data.online.ArtistProfileBundle
import com.example.data.online.AudiusMusicProvider
import com.example.data.online.HitmosMusicProvider
import com.example.data.online.HttpResponsePayload
import com.example.data.online.HttpStatusException
import com.example.data.online.InternetArchiveMusicProvider
import com.example.data.online.JamendoMusicProvider
import com.example.data.online.LrclibClient
import com.example.data.online.LrclibRecordDto
import com.example.data.online.MusicSourceProvider
import com.example.data.online.OkHttpStreamVerifier
import com.example.data.online.OnlineDiagnosticsLogger
import com.example.data.online.OnlineMusicRepository
import com.example.data.online.ProviderSearchBundle
import com.example.data.online.SoundCloudMusicProvider
import com.example.data.online.StreamVerificationResult
import com.example.data.online.StreamVerificationService
import com.example.data.online.StrictFullTrackFilter
import com.example.data.prefs.VybePreferences
import com.example.data.recommendation.MyWaveEngine
import com.example.data.repository.LyricsRepository
import com.example.data.repository.MusicRepository
import com.example.data.repository.TrackPersistenceMapper
import com.example.domain.model.DownloadStatus
import com.example.domain.model.EndOfQueueAction
import com.example.domain.model.LyricsSource
import com.example.domain.model.OnlineAlbumItem
import com.example.domain.model.OnlineArtistItem
import com.example.domain.model.OnlineEntityType
import com.example.domain.model.OnlineErrorType
import com.example.domain.model.OnlinePlaylistItem
import com.example.domain.model.OnlineSourceType
import com.example.domain.model.PlaybackAvailability
import com.example.domain.model.Track
import com.example.domain.model.WaveFeedbackType
import com.example.domain.model.WaveMood
import com.example.player.PlaybackController
import com.example.service.QueueEndDecision
import com.example.service.QueueEndPolicy
import android.content.res.Configuration
import com.example.service.toMediaItem
import com.example.util.DeviceProfile
import com.example.util.EmbeddedLyricsExtractor
import com.example.util.Formatters
import com.example.util.LrcParser
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VybeAppTest {

    private lateinit var context: Context
    private lateinit var database: VybeDatabase
    private lateinit var repository: MusicRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, VybeDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = MusicRepository(
            scanner = MediaStoreScanner(context),
            trackStatDao = database.trackStatDao(),
            playlistDao = database.playlistDao(),
            searchHistoryDao = database.searchHistoryDao(),
            preferences = VybePreferences(context),
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `formatters format duration and audio formats accurately`() {
        assertEquals("0:00", Formatters.formatDuration(0L))
        assertEquals("3:45", Formatters.formatDuration(225_000L))
        assertEquals("1:02:05", Formatters.formatDuration(3_725_000L))
        assertEquals("FLAC", Formatters.resolveAudioFormat("audio/flac", "/music/track.flac"))
        assertEquals("OPUS", Formatters.resolveAudioFormat("audio/opus", "/music/track.opus"))
        assertEquals("1 трек", Formatters.trackCountLabel(1))
        assertEquals("3 трека", Formatters.trackCountLabel(3))
        assertEquals("12 треков", Formatters.trackCountLabel(12))
    }

    @Test
    fun `system favorites playlist and custom playlist CRUD work cleanly`() = runTest {
        val favId = repository.ensureSystemFavoritesPlaylist()
        val customId = repository.createPlaylist("Ночная поездка")

        repository.addTrackToPlaylist(customId, 101L)
        repository.addTrackToPlaylist(customId, 102L)
        repository.moveTrackInPlaylist(customId, 0, 1)

        val reordered = database.playlistDao().getTracksForPlaylist(customId)
        assertEquals(listOf(102L, 101L), reordered.map { it.trackId })

        repository.renamePlaylist(customId, "Шоссе")
        val renamed = database.playlistDao().getPlaylistById(customId)
        assertEquals("Шоссе", renamed?.name)

        // Favorites toggle syncs with system Favorites playlist
        val nowFav = repository.toggleFavorite(555L)
        assertTrue(nowFav)
        val favRefs = database.playlistDao().getTracksForPlaylist(favId)
        assertTrue(favRefs.any { it.trackId == 555L })

        val afterToggleOff = repository.toggleFavorite(555L)
        assertFalse(afterToggleOff)
        val favRefsAfter = database.playlistDao().getTracksForPlaylist(favId)
        assertFalse(favRefsAfter.any { it.trackId == 555L })

        // Deleting system favorites should be ignored; deleting custom should succeed
        repository.deletePlaylist(favId)
        assertTrue(database.playlistDao().getPlaylistById(favId) != null)

        repository.deletePlaylist(customId)
        assertTrue(database.playlistDao().getPlaylistById(customId) == null)
    }

    @Test
    fun `search history persists and clears`() = runTest {
        repository.saveSearchQuery("Synthwave")
        repository.saveSearchQuery("Ambient")
        val saved = repository.searchHistoryFlow.first()
        assertTrue(saved.containsAll(listOf("Synthwave", "Ambient")))

        repository.deleteSearchQuery("Synthwave")
        val afterOne = repository.searchHistoryFlow.first()
        assertFalse(afterOne.contains("Synthwave"))

        repository.clearSearchHistory()
        val afterClear = repository.searchHistoryFlow.first()
        assertTrue(afterClear.isEmpty())
    }

    @Test
    fun `lrc parser supports multi timestamps, duplicate timestamps, offset, and plain text`() {
        val lrc = """
            [ti:Night Drive]
            [offset:500]
            [00:10.50][00:30.00]Chorus line
            [00:15.20]First verse
            [00:15.20]Translation line
        """.trimIndent()

        val parsed = LrcParser.parse(lrc)
        assertTrue(parsed.isSynced)
        assertEquals(500L, parsed.metadataOffsetMs)
        assertEquals(4, parsed.lines.size)
        assertEquals(10_500L, parsed.lines[0].timestampMs)
        assertEquals(15_200L, parsed.lines[1].timestampMs)
        assertEquals("First verse", parsed.lines[1].text)
        assertEquals("Translation line", parsed.lines[2].text)
        assertEquals(30_000L, parsed.lines[3].timestampMs)

        // Active indices highlight both duplicate timestamp lines together
        val activeRange = LrcParser.findActiveIndices(parsed.lines, positionMs = 15_000L, offsetMs = 500L)
        assertEquals(1..2, activeRange)

        // Plain text mode
        val plain = LrcParser.parse("Первая строка\nВторая строка")
        assertFalse(plain.isSynced)
        assertEquals(2, plain.lines.size)
    }

    @Test
    fun `embedded lyrics extractor reads ID3v2 USLT frame`() {
        // Minimal ID3v2.3 header + USLT frame (UTF-8 encoding = 3)
        val lyricsBody = "Neon lights on empty road".toByteArray(Charsets.UTF_8)
        val framePayload = byteArrayOf(3, 'e'.code.toByte(), 'n'.code.toByte(), 'g'.code.toByte(), 0) + lyricsBody
        val frameHeader = "USLT".toByteArray(Charsets.ISO_8859_1) +
            byteArrayOf(
                ((framePayload.size shr 24) and 0xFF).toByte(),
                ((framePayload.size shr 16) and 0xFF).toByte(),
                ((framePayload.size shr 8) and 0xFF).toByte(),
                (framePayload.size and 0xFF).toByte(),
                0,
                0,
            )
        val totalTagSize = frameHeader.size + framePayload.size
        val id3Header = "ID3".toByteArray(Charsets.ISO_8859_1) +
            byteArrayOf(
                3, 0, 0,
                ((totalTagSize shr 21) and 0x7F).toByte(),
                ((totalTagSize shr 14) and 0x7F).toByte(),
                ((totalTagSize shr 7) and 0x7F).toByte(),
                (totalTagSize and 0x7F).toByte(),
            )
        val bytes = ByteArrayOutputStream().apply {
            write(id3Header)
            write(frameHeader)
            write(framePayload)
        }.toByteArray()

        val extracted = EmbeddedLyricsExtractor.readEmbeddedFromStream(ByteArrayInputStream(bytes))
        assertEquals("Neon lights on empty road", extracted)
    }

    @Test
    fun `lyrics repository saves, updates offset, and deletes locally`() = runTest {
        val lyricsRepo = LyricsRepository(context, database.trackLyricsDao())
        val track = Track(
            id = 42L,
            title = "Midnight",
            artist = "Vesper",
            album = "Afterglow",
            albumId = 7L,
            durationMs = 200_000L,
            contentUri = "content://media/external/audio/media/42",
            albumArtUri = null,
            filePath = "",
            folderName = "Music",
            folderPath = "/Music",
            genre = "Synthwave",
            sizeBytes = 4_000_000L,
            format = "FLAC",
            dateAddedSec = 1_700_000_000L,
        )

        lyricsRepo.saveLyrics(track, "[00:05.00] Hello world", offsetMs = 0L, source = LyricsSource.MANUAL)
        val saved = lyricsRepo.observeLyricsForTrack(track).first()
        assertNotNull(saved)
        assertTrue(saved!!.isSynced)
        assertEquals("Hello world", saved.lines.first().text)

        lyricsRepo.updateLyricsOffsetIfNeeded(lyricsRepo, track, saved, -500L)
        val updated = lyricsRepo.observeLyricsForTrack(track).first()
        assertEquals(-500L, updated?.offsetMs)

        lyricsRepo.deleteLyrics(track)
        val deleted = lyricsRepo.observeLyricsForTrack(track).first()
        assertEquals(null, deleted)
    }

    @Test
    fun `room MIGRATION_1_2 and MIGRATION_2_3 preserve existing data and add downloads`() = runTest {
        val dbFile = File(context.cacheDir, "test_migration_v1_v3.db")
        if (dbFile.exists()) dbFile.delete()

        // Create authentic v1 SQLite database and insert v1 data
        val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `track_stats` (`trackId` INTEGER NOT NULL, `playCount` INTEGER NOT NULL, `lastPlayedAt` INTEGER NOT NULL, `isFavorite` INTEGER NOT NULL, PRIMARY KEY(`trackId`))")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `playback_history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `trackId` INTEGER NOT NULL, `playedAt` INTEGER NOT NULL)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_playback_history_playedAt` ON `playback_history` (`playedAt`)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `playlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `isSystemFavorites` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `playlist_tracks` (`playlistId` INTEGER NOT NULL, `trackId` INTEGER NOT NULL, `sortOrder` INTEGER NOT NULL, `addedAt` INTEGER NOT NULL, PRIMARY KEY(`playlistId`, `trackId`), FOREIGN KEY(`playlistId`) REFERENCES `playlists`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_tracks_playlistId_sortOrder` ON `playlist_tracks` (`playlistId`, `sortOrder`)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `search_history` (`query` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, PRIMARY KEY(`query`))")
        sqlite.execSQL("INSERT INTO `playlists` (`id`, `name`, `isSystemFavorites`, `createdAt`) VALUES (1, 'Любимые', 1, 1000)")
        sqlite.execSQL("INSERT INTO `track_stats` (`trackId`, `playCount`, `lastPlayedAt`, `isFavorite`) VALUES (777, 5, 2000, 1)")
        sqlite.version = 1
        sqlite.close()

        val migratedDb = Room.databaseBuilder(context, VybeDatabase::class.java, dbFile.absolutePath)
            .addMigrations(VybeDatabase.MIGRATION_1_2, VybeDatabase.MIGRATION_2_3, VybeDatabase.MIGRATION_3_4)
            .allowMainThreadQueries()
            .build()

        val fav = migratedDb.playlistDao().getFavoritesPlaylist()
        val stat = migratedDb.trackStatDao().getStat(777L)
        assertNotNull(fav)
        assertEquals("Любимые", fav?.name)
        assertNotNull(stat)
        assertEquals(5, stat?.playCount)
        assertTrue(stat?.isFavorite == true)

        // Verify downloads table created cleanly by MIGRATION_2_3
        val insertedId = migratedDb.downloadDao().insert(
            DownloadEntity(
                trackKey = "online_-123",
                title = "Open Wave",
                artist = "CC Artist",
                album = "Open Audio",
                sourceName = "Internet Archive • CC",
                downloadUrl = "https://archive.org/download/sample/track.mp3",
                artworkUrl = null,
                format = "MP3",
                durationMs = 180_000L,
                status = DownloadStatus.QUEUED.key,
                progressPercent = 0,
                bytesDownloaded = 0L,
                totalBytes = 3_000_000L,
                createdAt = 1000L,
                updatedAt = 1000L,
            ),
        )
        assertTrue(insertedId > 0L)
        val downloads = migratedDb.downloadDao().observeAll().first()
        assertEquals(1, downloads.size)

        migratedDb.close()
        dbFile.delete()
    }

    @Test
    fun `lrclib client enforces strict title artist and duration tolerance`() {
        val client = LrclibClient()
        val wrongArtist = LrclibRecordDto(
            id = 1,
            trackName = "Starlight",
            artistName = "Unrelated Singer",
            duration = 240.0,
            syncedLyrics = "[00:05.00] Wrong song",
        )
        val wrongDuration = LrclibRecordDto(
            id = 2,
            trackName = "Starlight",
            artistName = "Muse",
            duration = 150.0,
            syncedLyrics = "[00:05.00] Too short remix",
        )
        val exactMatch = LrclibRecordDto(
            id = 3,
            trackName = "Starlight",
            artistName = "Muse",
            duration = 239.0,
            syncedLyrics = "[00:12.00] Far away",
        )

        // Must reject unrelated artist and mismatched duration (>10s diff)
        assertNull(
            client.selectBestMatch(
                candidates = listOf(wrongArtist, wrongDuration),
                targetTitle = "Starlight",
                targetArtist = "Muse",
                targetDurationSec = 240,
                enforceDuration = true,
            ),
        )

        val picked = client.selectBestMatch(
            candidates = listOf(wrongArtist, wrongDuration, exactMatch),
            targetTitle = "Starlight",
            targetArtist = "Muse",
            targetDurationSec = 240,
            enforceDuration = true,
        )
        assertNotNull(picked)
        assertTrue(picked!!.isSynced)
        assertEquals("[00:12.00] Far away", picked.content)
    }

    @Test
    fun `soundcloud official OAuth2 client_credentials enforces playable full tracks and archive excludes FMA`() = runTest {
        // 1. Unconfigured SoundCloud gracefully returns empty without fake data
        val unconfiguredSc = SoundCloudMusicProvider(
            clientIdProvider = { "MY_SOUNDCLOUD_CLIENT_ID" },
            clientSecretProvider = { "MY_SOUNDCLOUD_CLIENT_SECRET" },
        )
        assertTrue(unconfiguredSc.searchBundle("Synth").tracks.isEmpty())

        // 2. Configured SoundCloud exchanges client_credentials token, filters preview/short tracks, resolves http_mp3_128_url
        val scTracksJson = """
            {"collection":[
              {"id":101,"title":"Midnight City Full","duration":245000,"access":"playable","streamable":true,"downloadable":true,"download_url":"https://api.soundcloud.com/tracks/101/download","artwork_url":"https://i1.sndcdn.com/artworks-1-large.jpg","user":{"id":10,"username":"M83 Official"}},
              {"id":102,"title":"Blocked Snippets Track","duration":180000,"access":"preview","streamable":true,"user":{"id":10,"username":"M83 Official"}},
              {"id":103,"title":"Too Short Clip","duration":30000,"access":"playable","streamable":true,"user":{"id":10,"username":"M83 Official"}}
            ]}
        """.trimIndent()
        val scUsersJson = """{"collection":[{"id":10,"username":"M83 Official","avatar_url":"https://i1.sndcdn.com/avatars-1-large.jpg"}]}"""
        val scPlaylistsJson = """{"collection":[{"id":55,"title":"Night Drive Mix","track_count":12,"user":{"id":10,"username":"Curator"}}]}"""

        var capturedAuthHeader = ""
        val configuredSc = SoundCloudMusicProvider(
            clientIdProvider = { "sc_client_id_ok" },
            clientSecretProvider = { "sc_client_secret_ok" },
            tokenFetcher = { _, params, headers ->
                assertEquals("client_credentials", params["grant_type"])
                capturedAuthHeader = headers["Authorization"].orEmpty()
                """{"access_token":"sc_token_valid_999","expires_in":3600}"""
            },
            apiGetFetcher = { url, headers ->
                assertEquals("OAuth sc_token_valid_999", headers["Authorization"])
                when {
                    url.contains("/tracks/101/streams") ->
                        """{"http_mp3_128_url":"https://cf-media.sndcdn.com/full_101.mp3","preview_mp3_128_url":"https://cf-media.sndcdn.com/preview_101.mp3"}"""
                    url.contains("/tracks?") -> scTracksJson
                    url.contains("/users?") -> scUsersJson
                    url.contains("/playlists?") -> scPlaylistsJson
                    else -> """{"collection":[]}"""
                }
            },
        )
        val scBundle = configuredSc.searchBundle("Midnight")
        assertTrue(capturedAuthHeader.startsWith("Basic "))
        assertEquals(1, scBundle.tracks.size)
        assertEquals(2, scBundle.excludedPreviewCount)
        assertEquals("Midnight City Full", scBundle.tracks.first().title)
        assertEquals("SoundCloud", scBundle.tracks.first().sourceName)
        assertEquals("https://cf-media.sndcdn.com/full_101.mp3", scBundle.tracks.first().streamUrl)
        assertTrue(scBundle.tracks.first().isFullTrack)
        assertFalse(scBundle.tracks.first().isPreview)
        assertEquals(1, scBundle.artists.size)
        assertEquals(1, scBundle.playlists.size)

        // 3. Internet Archive excludes Free Music Archive docs while keeping valid CC tracks
        val fmaDoc = ArchiveSearchDoc(
            identifier = "FreeMusicArchive_sample_01",
            title = "FMA Song",
            creator = "Free Music Archive",
        )
        assertNull(
            InternetArchiveMusicProvider().parseTrackFromFilesMetadata(
                fmaDoc,
                """{"result":[{"name":"fma_track.mp3","size":"4194304","length":"200.0"}]}""",
            ),
        )

        val archiveDoc = ArchiveSearchDoc(
            identifier = "cc_synth_01",
            title = "Solar Drift",
            creator = "Open Synth",
            licenseurl = "https://creativecommons.org/licenses/by/4.0/",
        )
        val archiveFilesJson = """
            {"result":[{"name":"solar_drift.mp3","size":"4194304","length":"215.4","title":"Solar Drift","artist":"Open Synth"}]}
        """.trimIndent()
        val archiveTrack = InternetArchiveMusicProvider().parseTrackFromFilesMetadata(archiveDoc, archiveFilesJson)
        assertNotNull(archiveTrack)
        assertTrue(archiveTrack!!.isOnline)
        assertTrue(archiveTrack.isFullTrack)
        assertFalse(archiveTrack.isPreview)
        assertTrue(archiveTrack.isDownloadable)
        assertEquals("https://archive.org/download/cc_synth_01/solar_drift.mp3", archiveTrack.downloadUrl)
    }

    @Test
    fun `hitmos parses Nextjs Flight RSC sections cleanly and ignores unrelated SSR sidebar artists`() = runTest {
        val innerTrackList = """"list":[{"id":"701","title":"Группа крови","artists":[{"name":"Кино"}],"album":{"title":"Группа крови"},"play":"/get/music/20200101/gruppa.mp3","download":"/get/music/20200101/gruppa.mp3","image":"/uploads/gruppa.jpg","duration":285},{"id":"702","title":"Короткий тизер","artists":[{"name":"Тест"}],"play":"/get/music/teaser.mp3","duration":22}]"""
        val flightChunk1 = """1a:["${'$'}","div",null,{"data-reco":"search_artists","children":[{"href":"/artist/44","title":"Кино","src":"/uploads/kino_artist.jpg"}]}]"""
        val flightChunk2 = """1b:["${'$'}","div",null,{"data-reco":"search_albums","children":[{"href":"/album/88","title":"Звезда по имени Солнце","className":"card__subtitle","children":"Кино"}]}]"""
        val flightChunk3 = """1c:["${'$'}","div",null,{"data-reco":"search_tracks","place":"search_tracks",$innerTrackList}]"""
        val sidebarChunk = """1d:["${'$'}","aside",null,{"children":[{"href":"/artist/999","title":"Enzro"}]}]"""

        fun escapeJsString(s: String): String = s
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")

        val htmlWithFlight = """
            <html><head></head><body>
            <a href="/artist/999">Enzro</a>
            <script>self.__next_f.push([1,"${escapeJsString(flightChunk1)}"])</script>
            <script>self.__next_f.push([1,"${escapeJsString(flightChunk2)}"])</script>
            <script>self.__next_f.push([1,"${escapeJsString(flightChunk3)}"])</script>
            <script>self.__next_f.push([1,"${escapeJsString(sidebarChunk)}"])</script>
            </body></html>
        """.trimIndent()

        val provider = HitmosMusicProvider.withDetailedFetcher { url, _ ->
            HttpResponsePayload(code = 200, body = htmlWithFlight, finalUrl = url, contentType = "text/html", durationMs = 18L)
        }
        val bundle = provider.searchBundle("Кино")
        assertEquals(1, bundle.tracks.size)
        assertEquals("Группа крови", bundle.tracks.first().title)
        assertEquals("Кино", bundle.tracks.first().artist)
        assertEquals("https://hitmos.fm/get/music/20200101/gruppa.mp3", bundle.tracks.first().streamUrl)
        assertEquals(1, bundle.excludedPreviewCount)
        assertEquals(listOf("Кино"), bundle.artists.map { it.name })
        assertFalse(bundle.artists.any { it.name == "Enzro" })
        assertEquals("Звезда по имени Солнце", bundle.albums.firstOrNull()?.title)
    }

    @Test
    fun `queue end policy repeats local tracks in circle and plays random after online`() {
        assertEquals(
            QueueEndDecision.REPEAT_QUEUE_LOOP,
            QueueEndPolicy.decide(isOnlineTrackEnded = false, userPreference = EndOfQueueAction.REPEAT_ALL),
        )
        assertEquals(
            QueueEndDecision.PLAY_RANDOM_TRACK,
            QueueEndPolicy.decide(isOnlineTrackEnded = true, userPreference = EndOfQueueAction.REPEAT_ALL),
        )
        assertEquals(
            QueueEndDecision.PLAY_RANDOM_TRACK,
            QueueEndPolicy.decide(isOnlineTrackEnded = true, userPreference = EndOfQueueAction.STOP),
        )
    }

    @Test
    fun `hitmos provider parses data-musmeta, uses rus mirror fallback, blocks hitmoz and short previews`() = runTest {
        val sampleHtml = """
            <ul class="tracks__list">
              <li class="tracks__item track" data-musmeta='{"id":"991","artist":"Кино","title":"Группа крови","album":"Группа крови","url":"/get/music/20200101/kino.mp3","img":"/uploads/kino.jpg","duration":285}'>
                <div class="track__title">Группа крови</div>
                <div class="track__desc">Кино</div>
                <div class="track__fulltime">04:45</div>
                <a class="track__download-btn" href="/get/music/20200101/kino.mp3">Скачать</a>
              </li>
              <li class="tracks__item track" data-musmeta='{"id":"992","artist":"Other","title":"Short Clip","url":"/get/music/clip.mp3","duration":28}'>
                <div class="track__title">Short Clip</div>
              </li>
              <li class="tracks__item track" data-musmeta='{"id":"993","artist":"Bad","title":"Wrong Domain","url":"https://hitmoz.com/bad.mp3","duration":200}'>
                <div class="track__title">Wrong Domain</div>
              </li>
            </ul>
        """.trimIndent()

        val requestedUrls = mutableListOf<String>()
        val provider = HitmosMusicProvider { url, _ ->
            requestedUrls.add(url)
            if (url.startsWith("https://hitmos.fm/")) "" else sampleHtml
        }

        val tracks = provider.searchTracks("Кино")
        assertTrue(requestedUrls.any { it.startsWith("https://hitmos.fm/search") })
        assertTrue(requestedUrls.any { it.startsWith("https://rus.hitmos.fm/search") })
        assertEquals(1, tracks.size)
        val kino = tracks.first()
        assertEquals("Hitmos.fm", kino.sourceName)
        assertEquals("Группа крови", kino.title)
        assertEquals("Кино", kino.artist)
        assertEquals(285_000L, kino.durationMs)
        assertEquals("https://rus.hitmos.fm/get/music/20200101/kino.mp3", kino.streamUrl)
        assertEquals("https://rus.hitmos.fm/uploads/kino.jpg", kino.onlineArtUrl)
        assertFalse(kino.isPreview)
        assertTrue(kino.isDownloadable)
    }

    @Test
    fun `audius and jamendo providers parse full tracks and enforce download flags`() = runTest {
        val audiusJson = """
            {"data":[
              {"id":"tr1","title":"Midnight Run","genre":"Synthwave","duration":210,"is_downloadable":true,"artwork":{"480x480":"https://audius.co/art.jpg"},"user":{"id":"u1","name":"Lazerhawk"}},
              {"id":"tr2","title":"Too Short Intro","duration":25,"is_downloadable":false,"user":{"id":"u2","name":"X"}}
            ]}
        """.trimIndent()
        val audiusProvider = AudiusMusicProvider { audiusJson }
        val audiusTracks = audiusProvider.searchTracks("Midnight")
        assertEquals(1, audiusTracks.size)
        assertEquals("Audius", audiusTracks.first().sourceName)
        assertTrue(audiusTracks.first().isDownloadable)
        assertFalse(audiusTracks.first().isPreview)

        val jamendoJson = """
            {"results":[
              {"id":"j1","name":"Horizon","duration":240,"artist_name":"Open Sky","album_name":"Voyage","album_image":"https://img.jamendo.com/1.jpg","audio":"https://mp3l.jamendo.com/track.mp3","audiodownload":"https://mp3d.jamendo.com/track.mp3","audiodownload_allowed":true},
              {"id":"j2","name":"No Download","duration":190,"artist_name":"Open Sky","audio":"https://mp3l.jamendo.com/stream2.mp3","audiodownload":"","audiodownload_allowed":false}
            ]}
        """.trimIndent()
        val unconfiguredJamendo = JamendoMusicProvider(clientIdProvider = { "MY_JAMENDO_CLIENT_ID" }) { jamendoJson }
        assertTrue(unconfiguredJamendo.searchTracks("Horizon").isEmpty())

        val configuredJamendo = JamendoMusicProvider(clientIdProvider = { "real_client_123" }) { jamendoJson }
        val jamendoTracks = configuredJamendo.searchTracks("Horizon")
        assertEquals(2, jamendoTracks.size)
        assertTrue(jamendoTracks[0].isDownloadable)
        assertFalse(jamendoTracks[1].isDownloadable)
    }

    @Test
    fun `strict full track filter and stream verifier exclude all previews, demos, FMA, and invalid streams`() {
        val blockedPreview = Track(
            id = -9L,
            title = "Nightcall",
            artist = "Kavinsky",
            album = "OutRun",
            albumId = -1L,
            durationMs = 30_000L,
            contentUri = "https://cdns-preview.dzcdn.net/sample.mp3",
            albumArtUri = null,
            filePath = "",
            folderName = "Online",
            folderPath = "",
            genre = null,
            sizeBytes = 0L,
            format = "MP3",
            dateAddedSec = 0L,
            isOnline = true,
            sourceId = "deezer",
            sourceName = "Deezer",
            streamUrl = "https://cdns-preview.dzcdn.net/sample.mp3",
            isPreview = true,
            isFullTrack = false,
            playbackAvailability = PlaybackAvailability.PREVIEW_ONLY,
        )
        assertFalse(StrictFullTrackFilter.isFullTrackCandidate(blockedPreview))

        val fmaBlockedTrack = blockedPreview.copy(
            id = -11L,
            durationMs = 210_000L,
            contentUri = "https://archive.org/download/FreeMusicArchive_01/song.mp3",
            streamUrl = "https://archive.org/download/FreeMusicArchive_01/song.mp3",
            sourceId = "archive",
            sourceName = "Free Music Archive",
            isPreview = false,
            isFullTrack = true,
            playbackAvailability = PlaybackAvailability.FULL_STREAM_AND_DOWNLOAD,
        )
        assertFalse(StrictFullTrackFilter.isFullTrackCandidate(fmaBlockedTrack))

        val demoTrack = Track(
            id = -10L,
            title = "Midnight (Demo Preview)",
            artist = "Artist",
            album = "Single",
            albumId = -1L,
            durationMs = 200_000L,
            contentUri = "https://example.com/audio/track.mp3",
            albumArtUri = null,
            filePath = "",
            folderName = "Online",
            folderPath = "",
            genre = null,
            sizeBytes = 0L,
            format = "MP3",
            dateAddedSec = 0L,
            isOnline = true,
            sourceName = "Test",
            streamUrl = "https://example.com/audio/track.mp3",
        )
        assertFalse(StrictFullTrackFilter.isFullTrackCandidate(demoTrack))

        val verifier = OkHttpStreamVerifier()
        // Reject HTML payload disguised as stream
        val htmlResult = verifier.validateMeasuredStream(
            resolvedUrl = "https://hitmos.fm/get/music/fake.mp3",
            totalBytes = 2_000_000L,
            contentType = "audio/mpeg",
            declaredDurationMs = 200_000L,
            prefixBytes = "<!DOCTYPE html><html>blocked</html>".toByteArray(),
        )
        assertFalse(htmlResult.isAvailableFullTrack)

        // Reject small <450KB preview file
        val smallResult = verifier.validateMeasuredStream(
            resolvedUrl = "https://example.com/sample.mp3",
            totalBytes = 240_000L,
            contentType = "audio/mpeg",
            declaredDurationMs = 180_000L,
            prefixBytes = byteArrayOf(0x49, 0x44, 0x33, 0x03),
        )
        assertFalse(smallResult.isAvailableFullTrack)

        // Accept valid full MP3 audio stream
        val validResult = verifier.validateMeasuredStream(
            resolvedUrl = "https://rus.hitmos.fm/get/music/full.mp3",
            totalBytes = 4_800_000L,
            contentType = "audio/mpeg",
            declaredDurationMs = 210_000L,
            prefixBytes = byteArrayOf(0x49, 0x44, 0x33, 0x03),
        )
        assertTrue(validResult.isAvailableFullTrack)
    }

    @Test
    fun `multi-source search ranks Hitmos first, merges secondary catalogs, and reports full not found cleanly`() = runTest {
        fun makeOnlineTrack(
            id: Long,
            title: String,
            artist: String,
            source: String,
            url: String,
            isPreview: Boolean = false,
            durationMs: Long = 220_000L,
        ) = Track(
            id = id,
            title = title,
            artist = artist,
            album = "Album",
            albumId = -99L,
            durationMs = durationMs,
            contentUri = url,
            albumArtUri = null,
            filePath = "",
            folderName = source,
            folderPath = "",
            genre = null,
            sizeBytes = 0L,
            format = "MP3",
            dateAddedSec = 0L,
            isOnline = true,
            sourceName = source,
            streamUrl = url,
            downloadUrl = url,
            isDownloadable = true,
            isPreview = isPreview,
        )

        val hitmosFake = object : MusicSourceProvider {
            override val sourceType = OnlineSourceType.HITMOS
            override val displayName = "Hitmos.fm"
            override suspend fun searchTracks(query: String, limit: Int) = if (query == "Missing") {
                emptyList()
            } else {
                listOf(makeOnlineTrack(-101L, "Starlight", "Muse", "Hitmos.fm", "https://hitmos.fm/get/music/starlight.mp3"))
            }
            override suspend fun searchAlbums(query: String, limit: Int) = emptyList<OnlineAlbumItem>()
            override suspend fun searchArtists(query: String, limit: Int) = emptyList<OnlineArtistItem>()
            override suspend fun fetchTrendingTracks(limit: Int) = emptyList<Track>()
        }

        val audiusFake = object : MusicSourceProvider {
            override val sourceType = OnlineSourceType.AUDIUS
            override val displayName = "Audius"
            override suspend fun searchTracks(query: String, limit: Int) = if (query == "Missing") {
                emptyList()
            } else {
                listOf(
                    makeOnlineTrack(-201L, "Starlight", "Muse", "Audius", "https://api.audius.co/v1/tracks/1/stream"),
                    makeOnlineTrack(-202L, "Starlight Acoustic", "Muse", "Audius", "https://api.audius.co/v1/tracks/2/stream"),
                )
            }
            override suspend fun searchAlbums(query: String, limit: Int) = emptyList<OnlineAlbumItem>()
            override suspend fun searchArtists(query: String, limit: Int) = emptyList<OnlineArtistItem>()
            override suspend fun fetchTrendingTracks(limit: Int) = emptyList<Track>()
        }

        val previewOnlyFake = object : MusicSourceProvider {
            override val sourceType = OnlineSourceType.ARCHIVE
            override val displayName = "Blocked Preview Catalog"
            override suspend fun searchTracks(query: String, limit: Int) = listOf(
                makeOnlineTrack(
                    -301L,
                    "Missing Song (Preview)",
                    "Artist",
                    "Test",
                    "https://example.com/preview_30s.mp3",
                    isPreview = true,
                    durationMs = 30_000L,
                ).copy(isFullTrack = false, playbackAvailability = PlaybackAvailability.PREVIEW_ONLY),
            )
            override suspend fun searchAlbums(query: String, limit: Int) = emptyList<OnlineAlbumItem>()
            override suspend fun searchArtists(query: String, limit: Int) = emptyList<OnlineArtistItem>()
            override suspend fun fetchTrendingTracks(limit: Int) = emptyList<Track>()
        }

        val alwaysValidVerifier = object : StreamVerificationService {
            override suspend fun verifyFullAudioStream(track: Track): StreamVerificationResult {
                return StreamVerificationResult(true, resolvedUrl = track.streamUrl, contentLengthBytes = 5_000_000L)
            }
        }

        val onlineRepo = OnlineMusicRepository(
            context = context,
            trackStatDao = database.trackStatDao(),
            providers = listOf(previewOnlyFake, audiusFake, hitmosFake),
            streamVerifier = alwaysValidVerifier,
            networkChecker = { true },
        )

        val found = onlineRepo.searchCatalog("Muse Starlight")
        assertFalse(found.fullTrackNotFound)
        // Duplicate "Muse | Starlight" resolved in favor of Priority #1 Hitmos.fm, plus unique Audius acoustic version
        assertEquals(2, found.tracks.size)
        assertEquals("Hitmos.fm", found.tracks[0].sourceName)
        assertEquals("Starlight Acoustic", found.tracks[1].title)

        // Query where only a 30s preview existed must exclude preview and classify as PREVIEW_ONLY_SOURCE
        val missing = onlineRepo.searchCatalog("Missing")
        assertTrue(missing.tracks.isEmpty())
        assertTrue(missing.fullTrackNotFound)
        assertEquals(OnlineErrorType.PREVIEW_ONLY_SOURCE, missing.errorType)
        assertEquals("Источник разрешает только Preview", missing.errorTitle)
    }

    @Test
    fun `hitmos rejects artist and album html pages as tracks and separates entities cleanly`() = runTest {
        val htmlWithNestedTagsAndPageLinks = """
            <div class="p-info">
              <a href="/artist/100">Кино</a>
              <a href="/album/200">Кино — Группа крови</a>
              <a href="/playlist/300">Русский рок 80-х</a>
            </div>
            <ul class="tracks__list">
              <li class="tracks__item track" data-musmeta='{"id":"501","artist":"Кино","title":"Звезда по имени Солнце","album":"Звезда по имени Солнце","url":"/get/music/20210101/zvezda.mp3","img":"/uploads/zvezda.jpg","duration":225}'>
                <div class="track__title"><span>Звезда по имени Солнце</span></div>
                <div class="track__desc"><span>Кино</span></div>
                <div class="track__fulltime">03:45</div>
              </li>
              <li class="tracks__item track" data-url="/artist/100">
                <div class="track__title">Страница артиста без mp3</div>
                <div class="track__desc">Кино</div>
                <div class="track__fulltime">03:20</div>
              </li>
              <li class="tracks__item track" data-url="/song/777.html">
                <div class="track__title">HTML карточка трека</div>
                <div class="track__desc">Кино</div>
                <div class="track__fulltime">04:10</div>
              </li>
            </ul>
        """.trimIndent()

        val provider = HitmosMusicProvider.withDetailedFetcher { url, _ ->
            HttpResponsePayload(code = 200, body = htmlWithNestedTagsAndPageLinks, finalUrl = url, contentType = "text/html")
        }
        val bundle = provider.searchBundle("Кино")
        assertEquals(1, bundle.tracks.size)
        assertEquals("Звезда по имени Солнце", bundle.tracks.first().title)
        assertEquals("hitmos", bundle.tracks.first().sourceId)
        assertEquals("501", bundle.tracks.first().sourceTrackId)
        assertEquals(PlaybackAvailability.FULL_STREAM_AND_DOWNLOAD, bundle.tracks.first().playbackAvailability)
        assertEquals(1, bundle.artists.size)
        assertEquals(OnlineEntityType.ARTIST, bundle.artists.first().entityType)
        assertEquals(1, bundle.albums.size)
        assertEquals(OnlineEntityType.ALBUM, bundle.albums.first().entityType)
        assertEquals(1, bundle.playlists.size)
        assertEquals(OnlineEntityType.PLAYLIST, bundle.playlists.first().entityType)
        assertFalse(StrictFullTrackFilter.isWebPageUrlNotAudio("https://hitmos.fm/get/music/20210101/zvezda.mp3"))
        assertTrue(StrictFullTrackFilter.isWebPageUrlNotAudio("https://hitmos.fm/artist/100"))
        assertTrue(StrictFullTrackFilter.isWebPageUrlNotAudio("https://hitmos.fm/album/200"))
    }

    @Test
    fun `audius separates albums from playlists and excludes stream-gated tracks`() = runTest {
        val trackJson = """
            {"data":[
              {"id":"t1","title":"Open Horizon","duration":200,"is_downloadable":true,"is_stream_gated":false,"is_available":true,"user":{"id":"u1","name":"Neon"}},
              {"id":"t2","title":"Gated VIP","duration":200,"is_downloadable":false,"is_stream_gated":true,"is_available":true,"user":{"id":"u1","name":"Neon"}}
            ]}
        """.trimIndent()
        val playlistJson = """
            {"data":[
              {"id":"a1","playlist_name":"Midnight LP","is_album":true,"playlist_contents":[1,2,3],"user":{"id":"u1","name":"Neon"}},
              {"id":"p1","playlist_name":"Night Drive Mix","is_album":false,"playlist_contents":[1,2],"user":{"id":"u2","name":"Curator"}}
            ]}
        """.trimIndent()
        val artistJson = """{"data":[{"id":"u1","name":"Neon"}]}"""

        val provider = AudiusMusicProvider { url ->
            when {
                url.contains("/tracks/search") -> trackJson
                url.contains("/playlists/search") -> playlistJson
                url.contains("/users/search") -> artistJson
                else -> """{"data":[]}"""
            }
        }
        val bundle = provider.searchBundle("Neon")
        assertEquals(1, bundle.tracks.size)
        assertEquals("Open Horizon", bundle.tracks.first().title)
        assertEquals("audius", bundle.tracks.first().sourceId)
        assertEquals("t1", bundle.tracks.first().sourceTrackId)
        assertEquals(1, bundle.albums.size)
        assertEquals("Midnight LP", bundle.albums.first().title)
        assertEquals(1, bundle.playlists.size)
        assertEquals("Night Drive Mix", bundle.playlists.first().title)
        assertEquals(1, bundle.artists.size)
    }

    @Test
    fun `online repository classifies source unavailable, parse error, search error, track not found, and full unavailable`() = runTest {
        val alwaysRejectVerifier = object : StreamVerificationService {
            override suspend fun verifyFullAudioStream(track: Track) =
                StreamVerificationResult(false, reason = "HTTP 404")
        }

        fun stubProvider(
            type: OnlineSourceType,
            name: String,
            handler: suspend (String) -> ProviderSearchBundle,
        ) = object : MusicSourceProvider {
            override val sourceType = type
            override val displayName = name
            override suspend fun searchTracks(query: String, limit: Int) = handler(query).tracks
            override suspend fun searchAlbums(query: String, limit: Int) = handler(query).albums
            override suspend fun searchArtists(query: String, limit: Int) = handler(query).artists
            override suspend fun fetchTrendingTracks(limit: Int) = emptyList<Track>()
            override suspend fun searchBundle(query: String, limit: Int) = handler(query)
        }

        val parseErrorProvider = stubProvider(OnlineSourceType.HITMOS, "Hitmos.fm") {
            ProviderSearchBundle(errorType = OnlineErrorType.PARSE_ERROR, errorMessage = "Bad HTML")
        }
        val parseRepo = OnlineMusicRepository(
            context = context,
            trackStatDao = database.trackStatDao(),
            providers = listOf(parseErrorProvider),
            streamVerifier = alwaysRejectVerifier,
            networkChecker = { true },
        )
        val parseRes = parseRepo.searchCatalog("anything")
        assertEquals(OnlineErrorType.PARSE_ERROR, parseRes.errorType)

        val sourceDownRepo = OnlineMusicRepository(
            context = context,
            trackStatDao = database.trackStatDao(),
            providers = listOf(
                stubProvider(OnlineSourceType.HITMOS, "Hitmos.fm") {
                    throw HttpStatusException(503, "Service Unavailable")
                },
            ),
            streamVerifier = alwaysRejectVerifier,
            networkChecker = { true },
        )
        assertEquals(OnlineErrorType.SOURCE_UNAVAILABLE, sourceDownRepo.searchCatalog("test").errorType)

        val searchErrRepo = OnlineMusicRepository(
            context = context,
            trackStatDao = database.trackStatDao(),
            providers = listOf(
                stubProvider(OnlineSourceType.HITMOS, "Hitmos.fm") {
                    throw HttpStatusException(400, "Bad Request")
                },
            ),
            streamVerifier = alwaysRejectVerifier,
            networkChecker = { true },
        )
        assertEquals(OnlineErrorType.SEARCH_ERROR, searchErrRepo.searchCatalog("test").errorType)

        val notFoundRepo = OnlineMusicRepository(
            context = context,
            trackStatDao = database.trackStatDao(),
            providers = listOf(
                stubProvider(OnlineSourceType.HITMOS, "Hitmos.fm") { ProviderSearchBundle() },
            ),
            streamVerifier = alwaysRejectVerifier,
            networkChecker = { true },
        )
        assertEquals(OnlineErrorType.TRACK_NOT_FOUND, notFoundRepo.searchCatalog("nothing").errorType)

        val fullUnavailRepo = OnlineMusicRepository(
            context = context,
            trackStatDao = database.trackStatDao(),
            providers = listOf(
                stubProvider(OnlineSourceType.HITMOS, "Hitmos.fm") {
                    ProviderSearchBundle(
                        tracks = listOf(
                            Track(
                                id = -77L,
                                title = "Dead Stream Song",
                                artist = "Singer",
                                album = "Album",
                                albumId = -7L,
                                durationMs = 200_000L,
                                contentUri = "https://hitmos.fm/get/music/dead.mp3",
                                albumArtUri = null,
                                filePath = "",
                                folderName = "Онлайн",
                                folderPath = "",
                                genre = null,
                                sizeBytes = 0L,
                                format = "MP3",
                                dateAddedSec = 0L,
                                isOnline = true,
                                sourceId = "hitmos",
                                sourceTrackId = "dead1",
                                sourceName = "Hitmos.fm",
                                streamUrl = "https://hitmos.fm/get/music/dead.mp3",
                            ),
                        ),
                    )
                },
            ),
            streamVerifier = alwaysRejectVerifier,
            networkChecker = { true },
        )
        assertEquals(OnlineErrorType.FULL_VERSION_UNAVAILABLE, fullUnavailRepo.searchCatalog("Dead Stream").errorType)
    }

    @Test
    fun `switching from Audius to Hitmos keeps exact MiniPlayer metadata and clamps volume`() = runTest {
        val onlineRepo = OnlineMusicRepository(
            context = context,
            trackStatDao = database.trackStatDao(),
            providers = emptyList(),
            networkChecker = { true },
        )
        val audiusTrack = Track(
            id = -1001L,
            title = "Midnight Drift",
            artist = "Audius Artist",
            album = "Synth EP",
            albumId = -1L,
            durationMs = 190_000L,
            contentUri = "https://api.audius.co/v1/tracks/1001/stream",
            albumArtUri = null,
            filePath = "",
            folderName = "Audius",
            folderPath = "",
            genre = null,
            sizeBytes = 3_000_000L,
            format = "MP3",
            dateAddedSec = 0L,
            isOnline = true,
            sourceId = "audius",
            sourceTrackId = "aud_1001",
            sourceName = "Audius",
            streamUrl = "https://api.audius.co/v1/tracks/1001/stream",
            isDownloadable = true,
            isFullTrack = true,
        )
        val hitmosTrack = Track(
            id = -2002L,
            title = "Перемен",
            artist = "Кино",
            album = "Последний герой",
            albumId = -2L,
            durationMs = 295_000L,
            contentUri = "https://hitmos.fm/get/music/peremen.mp3",
            albumArtUri = null,
            filePath = "",
            folderName = "Hitmos",
            folderPath = "",
            genre = null,
            sizeBytes = 5_000_000L,
            format = "MP3",
            dateAddedSec = 0L,
            isOnline = true,
            sourceId = "hitmos",
            sourceTrackId = "hm_2002",
            sourceName = "Hitmos.fm",
            streamUrl = "https://hitmos.fm/get/music/peremen.mp3",
            isDownloadable = true,
            isFullTrack = true,
            onlineArtUrl = "https://hitmos.fm/uploads/kino.jpg",
        )
        onlineRepo.registerTracks(listOf(audiusTrack, hitmosTrack))

        val playbackController = PlaybackController(
            context = context,
            repository = repository,
            preferences = VybePreferences(context),
            onlineRepository = onlineRepo,
            networkChecker = { true },
        )

        // Volume clamping check
        playbackController.setVolume(1.8f)
        assertEquals(1f, playbackController.uiState.value.volume, 0.001f)
        playbackController.setVolume(0.45f)
        assertEquals(0.45f, playbackController.uiState.value.volume, 0.001f)
        playbackController.setVolume(-0.3f)
        assertEquals(0f, playbackController.uiState.value.volume, 0.001f)

        // First select Audius track, then switch to Hitmos track (even before MediaController binds)
        playbackController.playSingle(audiusTrack, contextTitle = "Audius")
        assertEquals("Audius", playbackController.uiState.value.currentTrack?.sourceName)

        playbackController.playSingle(hitmosTrack, contextTitle = "Hitmos.fm")
        val activeAfterSwitch = playbackController.uiState.value.currentTrack
        assertNotNull(activeAfterSwitch)
        assertEquals("hitmos", activeAfterSwitch?.sourceId)
        assertEquals("hm_2002", activeAfterSwitch?.sourceTrackId)
        assertEquals("Hitmos.fm", activeAfterSwitch?.sourceName)
        assertEquals("Перемен", activeAfterSwitch?.title)

        // Verify MediaItem mapping never confuses sourceId
        val resolvedFromMediaItem = playbackController.resolveTrackFromMediaItem(hitmosTrack.toMediaItem())
        assertEquals("hitmos", resolvedFromMediaItem?.sourceId)
        assertEquals("Hitmos.fm", resolvedFromMediaItem?.sourceName)

        // Verify offline PlaybackController strictly refuses non-downloaded online track
        val offlineController = PlaybackController(
            context = context,
            repository = repository,
            preferences = VybePreferences(context),
            onlineRepository = onlineRepo,
            networkChecker = { false },
        )
        offlineController.playSingle(hitmosTrack, contextTitle = "Offline")
        assertNull(offlineController.uiState.value.currentTrack)
        assertTrue(offlineController.uiState.value.errorMessage.orEmpty().contains("скачайте", ignoreCase = true))
    }

    @Test
    fun `diagnostics logger records urls, timings, counts, redacts OAuth secrets, and formats report`() {
        OnlineDiagnosticsLogger.clear()
        OnlineDiagnosticsLogger.log(
            providerName = "SoundCloud",
            query = "Ambient",
            requestUrl = "https://api.soundcloud.com/tracks?client_secret=TOP_SECRET_123&oauth_token=TOK_ABC",
            httpStatus = 200,
            durationMs = 42L,
            foundTracksCount = 3,
            foundArtistsCount = 2,
            foundAlbumsCount = 1,
            availableFullStreamsCount = 3,
            entityTypesSummary = "TRACK:3, ARTIST:2, ALBUM:1",
            errorReason = "Authorization: Bearer SUPER_BEARER_TOKEN rejected",
            message = "GET https://api.jamendo.com/v3.0/tracks/?client_id=SECRET_TOKEN_XYZ&search=Ambient",
        )
        val entries = OnlineDiagnosticsLogger.entries.value
        assertEquals(1, entries.size)
        val e = entries.first()
        assertFalse(e.message.contains("SECRET_TOKEN_XYZ"))
        assertTrue(e.message.contains("client_id=***"))
        assertFalse(e.requestUrl.orEmpty().contains("TOP_SECRET_123"))
        assertFalse(e.requestUrl.orEmpty().contains("TOK_ABC"))
        assertFalse(e.errorReason.orEmpty().contains("SUPER_BEARER_TOKEN"))
        assertTrue(e.errorReason.orEmpty().contains("Bearer ***"))

        val report = OnlineDiagnosticsLogger.formatReport()
        assertTrue(report.contains("SoundCloud"))
        assertTrue(report.contains("HTTP=200"))
        assertTrue(report.contains("time=42ms"))
        assertTrue(report.contains("tracks=3"))
        assertTrue(report.contains("artists=2"))
        assertTrue(report.contains("albums=1"))
        assertTrue(report.contains("fullStreams=3"))
        assertTrue(report.contains("TRACK:3, ARTIST:2, ALBUM:1"))
    }

    @Test
    fun `original tracks rank above slowed edits unless queried and playback speed clamps and persists`() = runTest {
        val studioTrack = Track(
            id = -401L,
            title = "After Dark",
            artist = "Mr.Kitty",
            album = "Time",
            albumId = -4L,
            durationMs = 259_000L,
            contentUri = "https://hitmos.fm/get/music/after_dark.mp3",
            albumArtUri = null,
            filePath = "",
            folderName = "Hitmos",
            folderPath = "",
            genre = null,
            sizeBytes = 0L,
            format = "MP3",
            dateAddedSec = 0L,
            isOnline = true,
            sourceId = "hitmos",
            sourceTrackId = "orig_401",
            sourceName = "Hitmos.fm",
            streamUrl = "https://hitmos.fm/get/music/after_dark.mp3",
            isDownloadable = true,
            isFullTrack = true,
        )
        val slowedTrack = studioTrack.copy(
            id = -402L,
            title = "After Dark (Slowed + Reverb)",
            sourceTrackId = "slow_402",
            durationMs = 310_000L,
            contentUri = "https://hitmos.fm/get/music/after_dark_slowed.mp3",
            streamUrl = "https://hitmos.fm/get/music/after_dark_slowed.mp3",
        )

        val normalSearch = StrictFullTrackFilter.deduplicateAndRank(listOf(slowedTrack, studioTrack), "After Dark")
        assertEquals("After Dark", normalSearch.first().title)

        val slowedSearch = StrictFullTrackFilter.deduplicateAndRank(listOf(studioTrack, slowedTrack), "After Dark slowed")
        assertEquals("After Dark (Slowed + Reverb)", slowedSearch.first().title)

        val defaultSettings = com.example.data.prefs.UserSettings()
        assertEquals(1.0f, defaultSettings.playbackSpeed, 0.001f)
        assertTrue(defaultSettings.preservePitch)

        val playbackController = PlaybackController(
            context = context,
            repository = repository,
            preferences = VybePreferences(context),
        )
        playbackController.setPlaybackSpeed(3.0f)
        assertEquals(2.0f, playbackController.uiState.value.playbackSpeed, 0.001f)
        playbackController.setPlaybackSpeed(0.2f)
        assertEquals(0.5f, playbackController.uiState.value.playbackSpeed, 0.001f)
        playbackController.setPlaybackSpeed(1.25f)
        assertEquals(1.25f, playbackController.uiState.value.playbackSpeed, 0.001f)

        playbackController.setPreservePitch(false)
        assertFalse(playbackController.uiState.value.preservePitch)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
    }

    @Test
    fun `vybe 3 online continuity syncs favorites, history, playlists, and honest offline URIs`() = runTest {
        val fullRepo = MusicRepository(
            scanner = MediaStoreScanner(context),
            trackStatDao = database.trackStatDao(),
            playlistDao = database.playlistDao(),
            searchHistoryDao = database.searchHistoryDao(),
            preferences = VybePreferences(context),
            savedTrackDao = database.savedTrackDao(),
            favoriteArtistDao = database.favoriteArtistDao(),
            downloadDao = database.downloadDao(),
        )
        fullRepo.ensureSystemFavoritesPlaylist()

        val onlineTrack = Track(
            id = -8801L,
            title = "NOBODY",
            artist = "Aarne",
            album = "AA LANGUAGE 2",
            albumId = -88L,
            durationMs = 181_000L,
            contentUri = "https://hitmos.fm/get/music/20231110/nobody.mp3",
            albumArtUri = null,
            filePath = "",
            folderName = "Онлайн",
            folderPath = "",
            genre = "Hip-Hop",
            sizeBytes = 0L,
            format = "MP3",
            dateAddedSec = 0L,
            isOnline = true,
            sourceId = "hitmos",
            sourceTrackId = "8801",
            sourceName = "Hitmos.fm",
            streamUrl = "https://hitmos.fm/get/music/20231110/nobody.mp3",
            downloadUrl = "https://hitmos.fm/get/music/20231110/nobody.mp3",
            isDownloadable = true,
            isFullTrack = true,
        )

        // 1. Online favorite persists track snapshot, adds to system "Любимые", and reflects in playlistsFlow
        val favNow = fullRepo.toggleFavorite(onlineTrack)
        assertTrue(favNow)
        val favoritesPlaylist = fullRepo.playlistsFlow.first().firstOrNull { it.isSystemFavorites }
        assertNotNull(favoritesPlaylist)
        assertTrue(favoritesPlaylist!!.tracks.any { it.id == onlineTrack.id && it.isFavorite })

        // 2. Adding online track to custom playlist works identically to local tracks
        val customPlaylistId = fullRepo.createPlaylist("Дорога 3.0")
        fullRepo.addTrackToPlaylist(customPlaylistId, onlineTrack)
        val customPlaylist = fullRepo.playlistsFlow.first().first { it.id == customPlaylistId }
        assertEquals(listOf("NOBODY"), customPlaylist.tracks.map { it.title })

        // 3. Playing online track records recent history & artist stats
        fullRepo.recordTrackPlayed(onlineTrack)
        val recentHistory = fullRepo.recentHistoryTracksFlow.first()
        assertTrue(recentHistory.any { it.id == onlineTrack.id && it.playCount == 1 })
        val artistStat = fullRepo.getArtistStats("Aarne")
        assertNotNull(artistStat)
        assertEquals(1, artistStat?.playCount)

        // 4. Non-downloaded HTTP stream is NOT falsely treated as playable offline
        val unDownloadedResolved = fullRepo.unifiedTrackMapFlow.first()[onlineTrack.id]!!
        assertNull(unDownloadedResolved.localOfflineUri)
        assertFalse(TrackPersistenceMapper.isTrackPlayableOffline(context, unDownloadedResolved))

        // 5. Completed download with real local file attaches localOfflineUri and allows offline playback
        val offlineFile = File(context.cacheDir, "vybe_offline_nobody.mp3")
        offlineFile.writeBytes(ByteArray(32_768) { 0x55 })
        database.downloadDao().insert(
            DownloadEntity(
                trackKey = "hitmos:8801",
                title = "NOBODY",
                artist = "Aarne",
                album = "AA LANGUAGE 2",
                sourceName = "Hitmos.fm",
                downloadUrl = onlineTrack.downloadUrl!!,
                artworkUrl = null,
                format = "MP3",
                durationMs = 181_000L,
                status = DownloadStatus.COMPLETED.key,
                progressPercent = 100,
                bytesDownloaded = offlineFile.length(),
                totalBytes = offlineFile.length(),
                localContentUri = android.net.Uri.fromFile(offlineFile).toString(),
                localFilePath = offlineFile.absolutePath,
            ),
        )
        val downloadedResolved = fullRepo.unifiedTrackMapFlow.first()[onlineTrack.id]!!
        assertNotNull(downloadedResolved.localOfflineUri)
        assertTrue(TrackPersistenceMapper.isTrackPlayableOffline(context, downloadedResolved))
        offlineFile.delete()
    }

    @Test
    fun `scanner splits Artist - Title when ID3 artist metadata is missing`() {
        val scanner = MediaStoreScanner(context)
        val (parsedTitle, parsedArtist) = scanner.resolveTitleAndArtist("Zivert - Gaz", null)
        assertEquals("Gaz", parsedTitle)
        assertEquals("Zivert", parsedArtist)

        val (dashTitle, dashArtist) = scanner.resolveTitleAndArtist("Кино — Группа крови", "Неизвестный исполнитель")
        assertEquals("Группа крови", dashTitle)
        assertEquals("Кино", dashArtist)

        val (keptTitle, keptArtist) = scanner.resolveTitleAndArtist("Zivert - Gaz", "Real Artist")
        assertEquals("Zivert - Gaz", keptTitle)
        assertEquals("Real Artist", keptArtist)
    }

    @Test
    fun `artist profile disambiguation strictly rejects unrelated tracks whose title matches artist name`() = runTest {
        fun sampleTrack(id: Long, title: String, artist: String) = Track(
            id = id,
            title = title,
            artist = artist,
            album = "Single",
            albumId = -1L,
            durationMs = 210_000L,
            contentUri = "https://hitmos.fm/get/music/$id.mp3",
            albumArtUri = null,
            filePath = "",
            folderName = "Hitmos.fm",
            folderPath = "",
            genre = "Pop",
            sizeBytes = 0L,
            format = "MP3",
            dateAddedSec = 0L,
            isOnline = true,
            sourceId = "hitmos",
            sourceTrackId = "tr_$id",
            sourceName = "Hitmos.fm",
            streamUrl = "https://hitmos.fm/get/music/$id.mp3",
            downloadUrl = "https://hitmos.fm/get/music/$id.mp3",
            isDownloadable = true,
            isFullTrack = true,
        )

        val zainetdinWrong = sampleTrack(-501L, "Shaman", "Zainetdin")
        val amorphisWrong = sampleTrack(-502L, "Shaman", "Amorphis")
        val kvpvWrong = sampleTrack(-503L, "Shaman", "KVPV")
        val realShaman = sampleTrack(-504L, "Встанем", "SHAMAN")
        val realShamanCollab = sampleTrack(-505L, "Я русский", "SHAMAN feat. Test")

        assertFalse(StrictFullTrackFilter.isTrackByArtist(zainetdinWrong, "Shaman"))
        assertFalse(StrictFullTrackFilter.isTrackByArtist(amorphisWrong, "Shaman"))
        assertFalse(StrictFullTrackFilter.isTrackByArtist(kvpvWrong, "Shaman"))
        assertTrue(StrictFullTrackFilter.isTrackByArtist(realShaman, "Shaman"))
        assertTrue(StrictFullTrackFilter.isTrackByArtist(realShamanCollab, "Shaman"))

        val fakeHitmos = object : MusicSourceProvider {
            override val sourceType = OnlineSourceType.HITMOS
            override val displayName = "Hitmos.fm"
            override suspend fun searchTracks(query: String, limit: Int) = listOf(
                zainetdinWrong,
                amorphisWrong,
                kvpvWrong,
                realShaman,
                realShamanCollab,
            )
            override suspend fun searchAlbums(query: String, limit: Int) = emptyList<OnlineAlbumItem>()
            override suspend fun searchArtists(query: String, limit: Int) = emptyList<OnlineArtistItem>()
            override suspend fun fetchTrendingTracks(limit: Int) = emptyList<Track>()
            override suspend fun fetchArtistProfile(artist: OnlineArtistItem) = ArtistProfileBundle(
                artist = artist,
                tracks = listOf(zainetdinWrong, amorphisWrong, realShaman, realShamanCollab),
            )
        }
        val verifier = object : StreamVerificationService {
            override suspend fun verifyFullAudioStream(track: Track) =
                StreamVerificationResult(true, resolvedUrl = track.streamUrl, contentLengthBytes = 4_000_000L)
        }
        val onlineRepo = OnlineMusicRepository(
            context = context,
            trackStatDao = database.trackStatDao(),
            providers = listOf(fakeHitmos),
            streamVerifier = verifier,
            networkChecker = { true },
            downloadDao = database.downloadDao(),
            favoriteArtistDao = database.favoriteArtistDao(),
            savedTrackDao = database.savedTrackDao(),
            waveDao = database.waveDao(),
        )

        val artistObj = OnlineArtistItem(
            id = "shaman_1",
            name = "Shaman",
            artworkUrl = null,
            sourceId = "hitmos",
            sourceType = OnlineSourceType.HITMOS,
            sourceName = "Hitmos.fm",
        )
        val tracks = onlineRepo.fetchArtistTracks(artistObj)
        assertEquals(2, tracks.size)
        assertTrue(tracks.none { it.artist in setOf("Zainetdin", "Amorphis", "KVPV") })

        val profile = onlineRepo.fetchArtistProfile(artistObj)
        assertEquals(2, profile.topTracks.size)
        assertTrue(profile.topTracks.all { StrictFullTrackFilter.isTrackByArtist(it, "Shaman") })
    }

    @Test
    fun `my wave engine ranks by taste, persists feedback, blocks artists, and stays honest offline`() = runTest {
        val fullRepo = MusicRepository(
            scanner = MediaStoreScanner(context),
            trackStatDao = database.trackStatDao(),
            playlistDao = database.playlistDao(),
            searchHistoryDao = database.searchHistoryDao(),
            preferences = VybePreferences(context),
            savedTrackDao = database.savedTrackDao(),
            favoriteArtistDao = database.favoriteArtistDao(),
            downloadDao = database.downloadDao(),
        )

        fun waveTrack(
            id: Long,
            title: String,
            artist: String,
            genre: String,
            isOnline: Boolean = true,
        ) = Track(
            id = id,
            title = title,
            artist = artist,
            album = "LP",
            albumId = -1L,
            durationMs = 210_000L,
            contentUri = if (isOnline) "https://hitmos.fm/get/music/$id.mp3" else "content://media/external/audio/$id",
            albumArtUri = null,
            filePath = "",
            folderName = if (isOnline) "Hitmos" else "Music",
            folderPath = "",
            genre = genre,
            sizeBytes = 0L,
            format = "MP3",
            dateAddedSec = 0L,
            isOnline = isOnline,
            sourceId = if (isOnline) "hitmos" else "local",
            sourceTrackId = "w_$id",
            sourceName = if (isOnline) "Hitmos.fm" else "Локальный файл",
            streamUrl = if (isOnline) "https://hitmos.fm/get/music/$id.mp3" else null,
            isDownloadable = isOnline,
            isFullTrack = true,
        )

        val favArtistTrack = waveTrack(-901L, "Midnight Pulse", "Kavinsky", "Synthwave")
        val otherTrack = waveTrack(-902L, "Random Ballad", "UnknownPop", "Pop")
        val blockedArtistTrack = waveTrack(-903L, "Spam Song", "BlockedBand", "Rock")
        val downloadedOnline = waveTrack(-904L, "Offline Star", "Kavinsky", "Synthwave", isOnline = true)

        fullRepo.saveTrackSnapshots(listOf(favArtistTrack, otherTrack, blockedArtistTrack, downloadedOnline))
        fullRepo.toggleFavoriteArtist(name = "Kavinsky", genres = "Synthwave")

        val fakeOnlineProvider = object : MusicSourceProvider {
            override val sourceType = OnlineSourceType.HITMOS
            override val displayName = "Hitmos.fm"
            override suspend fun searchTracks(query: String, limit: Int) = listOf(favArtistTrack, otherTrack, blockedArtistTrack)
            override suspend fun searchAlbums(query: String, limit: Int) = emptyList<OnlineAlbumItem>()
            override suspend fun searchArtists(query: String, limit: Int) = emptyList<OnlineArtistItem>()
            override suspend fun fetchTrendingTracks(limit: Int) = listOf(favArtistTrack, otherTrack, blockedArtistTrack)
        }
        val verifier = object : StreamVerificationService {
            override suspend fun verifyFullAudioStream(track: Track) =
                StreamVerificationResult(true, resolvedUrl = track.streamUrl, contentLengthBytes = 4_000_000L)
        }

        var isOnlineFlag = true
        val onlineRepo = OnlineMusicRepository(
            context = context,
            trackStatDao = database.trackStatDao(),
            providers = listOf(fakeOnlineProvider),
            streamVerifier = verifier,
            networkChecker = { isOnlineFlag },
            downloadDao = database.downloadDao(),
            favoriteArtistDao = database.favoriteArtistDao(),
            savedTrackDao = database.savedTrackDao(),
            waveDao = database.waveDao(),
        )

        val waveEngine = MyWaveEngine(
            context = context,
            musicRepository = fullRepo,
            onlineRepository = onlineRepo,
            trackStatDao = database.trackStatDao(),
            favoriteArtistDao = database.favoriteArtistDao(),
            waveDao = database.waveDao(),
            networkChecker = { isOnlineFlag },
        )

        val onlineWave = waveEngine.startOrRefreshWave(WaveMood.NIGHT_DRIVE, forceRefresh = true)
        assertTrue(onlineWave.isNotEmpty())
        // Favorite artist Kavinsky (Synthwave) must outrank UnknownPop
        assertEquals("Kavinsky", onlineWave.first().artist)

        // Block BlockedBand and skip callback fires
        var skipped = false
        waveEngine.submitFeedback(blockedArtistTrack, WaveFeedbackType.BLOCKED_ARTIST) { skipped = true }
        assertTrue(skipped)
        assertTrue(waveEngine.waveState.value.blockedArtists.contains("BlockedBand"))
        assertFalse(waveEngine.waveState.value.queue.any { it.artist == "BlockedBand" })

        // Unblock restores ability to receive artist again
        waveEngine.unblockArtist("BlockedBand")
        assertFalse(waveEngine.waveState.value.blockedArtists.contains("BlockedBand"))

        // Offline mode: non-downloaded HTTP tracks are strictly excluded
        isOnlineFlag = false
        val offlineWaveEmpty = waveEngine.startOrRefreshWave(WaveMood.POPULAR, forceRefresh = true)
        assertTrue(offlineWaveEmpty.isEmpty())
        assertTrue(waveEngine.waveState.value.isOfflineMode)
    }

    @Test
    fun `device profile detects low-ram phones and android tv accurately`() {
        val phone2Gb = DeviceProfile.evaluateCapabilities(
            isSystemLowRam = false,
            totalRamBytes = 2_000_000_000L,
            uiModeType = Configuration.UI_MODE_TYPE_NORMAL,
            hasLeanbackFeature = false,
            hasTouchscreen = true,
        )
        assertTrue(phone2Gb.isLowRamDevice)
        assertFalse(phone2Gb.isTelevision)

        val androidGo = DeviceProfile.evaluateCapabilities(
            isSystemLowRam = true,
            totalRamBytes = 3_000_000_000L,
            uiModeType = Configuration.UI_MODE_TYPE_NORMAL,
            hasLeanbackFeature = false,
            hasTouchscreen = true,
        )
        assertTrue(androidGo.isLowRamDevice)
        assertFalse(androidGo.isTelevision)

        val realme6Gb = DeviceProfile.evaluateCapabilities(
            isSystemLowRam = false,
            totalRamBytes = 6_000_000_000L,
            uiModeType = Configuration.UI_MODE_TYPE_NORMAL,
            hasLeanbackFeature = false,
            hasTouchscreen = true,
        )
        assertFalse(realme6Gb.isLowRamDevice)
        assertFalse(realme6Gb.isTelevision)

        val smartTvLowRam = DeviceProfile.evaluateCapabilities(
            isSystemLowRam = false,
            totalRamBytes = 1_500_000_000L,
            uiModeType = Configuration.UI_MODE_TYPE_TELEVISION,
            hasLeanbackFeature = true,
            hasTouchscreen = false,
        )
        assertTrue(smartTvLowRam.isLowRamDevice)
        assertTrue(smartTvLowRam.isTelevision)

        val leanbackBox = DeviceProfile.evaluateCapabilities(
            isSystemLowRam = false,
            totalRamBytes = 2_048_000_000L,
            uiModeType = Configuration.UI_MODE_TYPE_NORMAL,
            hasLeanbackFeature = true,
            hasTouchscreen = false,
        )
        assertTrue(leanbackBox.isTelevision)
        assertTrue(leanbackBox.isLowRamDevice)
    }

    @Test
    fun `playback progress state updates sleep timer independently without mutating uiState`() = runTest {
        val controller = PlaybackController(
            context = context,
            repository = repository,
            preferences = VybePreferences(context),
        )
        val initialUiState = controller.uiState.value
        assertEquals(0L, controller.progressState.value.positionMs)
        assertNull(controller.progressState.value.sleepTimerRemainingMs)

        controller.startSleepTimer(5)
        assertTrue((controller.progressState.value.sleepTimerRemainingMs ?: 0L) > 0L)
        assertEquals(initialUiState.currentTrack, controller.uiState.value.currentTrack)
        assertEquals(initialUiState.isPlaying, controller.uiState.value.isPlaying)

        controller.cancelSleepTimer()
        assertNull(controller.progressState.value.sleepTimerRemainingMs)
    }

    @Test
    fun `vybe 5 artwork cache factory clears caches cleanly and diagnostics header reports 5_0`() {
        val loader = com.example.util.VybeImageLoaderFactory.create(context)
        assertNotNull(loader)

        val thumbDir = File(context.cacheDir, "vybe_thumb_cache")
        thumbDir.mkdirs()
        File(thumbDir, "sample.jpg").writeBytes(ByteArray(1024) { 0x11 })
        assertTrue(com.example.util.VybeImageLoaderFactory.getArtworkCacheSizeBytes(context) >= 1024L)

        com.example.util.VybeImageLoaderFactory.clearLocalCaches(context)
        assertEquals(0L, com.example.util.VybeImageLoaderFactory.getArtworkCacheSizeBytes(context))

        OnlineDiagnosticsLogger.clear()
        val report = OnlineDiagnosticsLogger.formatReport()
        assertTrue(report.contains("VYBE 5.0"))
        assertEquals("VYBE-Music-Player/5.0.0 (Android)", com.example.data.online.VybeNetworkClient.USER_AGENT)
    }

    private suspend fun LyricsRepository.updateLyricsOffsetIfNeeded(
        repo: LyricsRepository,
        track: Track,
        current: com.example.domain.model.TrackLyrics,
        newOffset: Long,
    ) {
        repo.updateOffset(track, current, newOffset)
    }
}
