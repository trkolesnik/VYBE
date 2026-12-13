package com.example.data.online

import com.example.domain.model.OnlineAlbumItem
import com.example.domain.model.OnlineArtistItem
import com.example.domain.model.OnlineErrorType
import com.example.domain.model.OnlinePlaylistItem
import com.example.domain.model.OnlineSourceType
import com.example.domain.model.Track
import kotlin.math.abs

data class ProviderSearchBundle(
    val tracks: List<Track> = emptyList(),
    val albums: List<OnlineAlbumItem> = emptyList(),
    val artists: List<OnlineArtistItem> = emptyList(),
    val playlists: List<OnlinePlaylistItem> = emptyList(),
    val httpStatus: Int? = null,
    val errorType: OnlineErrorType? = null,
    val errorMessage: String? = null,
    val excludedPreviewCount: Int = 0,
)

data class ArtistProfileBundle(
    val artist: OnlineArtistItem,
    val bio: String? = null,
    val listenersLabel: String? = null,
    val genres: List<String> = emptyList(),
    val tracks: List<Track> = emptyList(),
    val albums: List<OnlineAlbumItem> = emptyList(),
    val similarArtists: List<OnlineArtistItem> = emptyList(),
)

interface MusicSourceProvider {
    val sourceType: OnlineSourceType
    val displayName: String

    suspend fun searchTracks(query: String, limit: Int = 25): List<Track>
    suspend fun searchAlbums(query: String, limit: Int = 12): List<OnlineAlbumItem>
    suspend fun searchArtists(query: String, limit: Int = 12): List<OnlineArtistItem>
    suspend fun searchPlaylists(query: String, limit: Int = 12): List<OnlinePlaylistItem> = emptyList()
    suspend fun fetchTrendingTracks(limit: Int = 20): List<Track>
    suspend fun fetchAlbumTracks(albumId: String): List<Track> = emptyList()
    suspend fun fetchArtistTracks(artistIdOrName: String, limit: Int = 25): List<Track> = emptyList()
    suspend fun fetchArtistProfile(artist: OnlineArtistItem): ArtistProfileBundle? = null
    suspend fun fetchPlaylistTracks(playlistId: String): List<Track> = emptyList()

    suspend fun searchBundle(query: String, limit: Int = 20): ProviderSearchBundle {
        val tracks = searchTracks(query, limit)
        val albums = runCatching { searchAlbums(query, 10) }.getOrDefault(emptyList())
        val artists = runCatching { searchArtists(query, 10) }.getOrDefault(emptyList())
        val playlists = runCatching { searchPlaylists(query, 10) }.getOrDefault(emptyList())
        return ProviderSearchBundle(
            tracks = tracks,
            albums = albums,
            artists = artists,
            playlists = playlists,
            httpStatus = 200,
        )
    }
}

internal object OnlineTrackIdGenerator {
    fun deterministicNegativeId(key: String): Long {
        var hash = -3750763034362895579L // FNV-1a offset basis
        for (ch in key) {
            hash = hash xor ch.code.toLong()
            hash *= 1099511628211L
        }
        val positive = abs(hash).let { if (it < 10_000L) it + 10_000L else it }
        return -positive
    }
}
