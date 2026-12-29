package com.example.data.cloud

import android.content.Context
import com.example.R
import com.example.data.db.FavoriteArtistEntity
import com.example.domain.model.PlaylistWithTracks
import com.example.domain.model.Track
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot.ServerTimestampBehavior
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

data class CloudLibrarySnapshot(
    val favoriteTracks: List<CloudFavoriteTrack>,
    val favoriteArtists: List<CloudFavoriteArtist>,
    val recentTracks: List<CloudRecentTrack>,
    val playlists: List<CloudPlaylist>,
)

class VybeCloudRepository(
    private val context: Context,
) {
    private val dbProvider: FirebaseFirestore? by lazy {
        if (!GoogleAuthHelper.isFirebaseAvailable(context)) {
            null
        } else {
            runCatching {
                val databaseId = context.applicationContext.getString(R.string.firestore_database_id)
                FirebaseFirestore.getInstance(databaseId)
            }.getOrNull()
        }
    }

    private fun requireDb(): FirebaseFirestore {
        return dbProvider ?: throw IllegalStateException("Облачная база данных недоступна")
    }

    private fun requireUserId(): String {
        val uid = runCatching { Firebase.auth.currentUser?.uid }.getOrNull()
        if (uid.isNullOrBlank()) {
            throw IllegalStateException("Войдите в аккаунт Google для синхронизации")
        }
        return uid
    }

    private fun userDoc(uid: String) = requireDb().collection("users").document(uid)
    private fun favoriteTracksCol(uid: String) = userDoc(uid).collection("favorite_tracks")
    private fun favoriteArtistsCol(uid: String) = userDoc(uid).collection("favorite_artists")
    private fun recentTracksCol(uid: String) = userDoc(uid).collection("recent_tracks")
    private fun playlistsCol(uid: String) = userDoc(uid).collection("playlists")

    private suspend fun upsertPreservingCreatedAt(
        ref: DocumentReference,
        createMap: Map<String, Any>,
        updateMap: Map<String, Any>,
    ) {
        val existing = ref.get().await()
        if (existing.exists()) {
            ref.update(updateMap).await()
        } else {
            ref.set(createMap).await()
        }
    }

    suspend fun upsertUserProfile(user: FirebaseUser): Result<Unit> {
        val uid = user.uid
        val path = "users/$uid"
        return try {
            val email = user.email?.trim().orEmpty()
            if (email.length < 3) {
                return Result.failure(IllegalArgumentException("У аккаунта Google отсутствует email"))
            }
            val model = CloudUserProfile(
                userId = uid,
                displayName = user.displayName.orEmpty().ifBlank { email.substringBefore('@') },
                email = email,
                photoUrl = user.photoUrl?.toString(),
            )
            upsertPreservingCreatedAt(userDoc(uid), model.toCreateMap(), model.toUpdateMap())
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun upsertFavoriteTrack(track: Track): Result<Unit> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        val model = CloudFavoriteTrack.fromTrack(uid, track)
            ?: return Result.failure(IllegalArgumentException("У трека нет ссылки для сохранения"))
        val docId = CloudDocIds.forTrack(track.id)
        val path = "users/$uid/favorite_tracks/$docId"
        return try {
            upsertPreservingCreatedAt(
                ref = favoriteTracksCol(uid).document(docId),
                createMap = model.toCreateMap(),
                updateMap = model.toUpdateMap(),
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteFavoriteTrack(trackId: Long): Result<Unit> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        val docId = CloudDocIds.forTrack(trackId)
        val path = "users/$uid/favorite_tracks/$docId"
        return try {
            favoriteTracksCol(uid).document(docId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun upsertFavoriteArtist(entity: FavoriteArtistEntity): Result<Unit> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        if (entity.artistKey.isBlank() || entity.name.isBlank()) {
            return Result.failure(IllegalArgumentException("Пустой исполнитель"))
        }
        val docId = CloudDocIds.forArtist(entity.artistKey)
        val path = "users/$uid/favorite_artists/$docId"
        val model = CloudFavoriteArtist(
            userId = uid,
            artistKey = entity.artistKey,
            name = entity.name,
            artworkUrl = entity.artworkUrl,
            genres = entity.genres,
            sourceId = entity.sourceId,
            sourceArtistId = entity.sourceArtistId.takeIf { it.isNotBlank() },
            playCount = entity.playCount.coerceAtLeast(0).toLong(),
            followed = entity.isFavorite,
        )
        return try {
            upsertPreservingCreatedAt(
                ref = favoriteArtistsCol(uid).document(docId),
                createMap = model.toCreateMap(),
                updateMap = model.toUpdateMap(),
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun upsertRecentTrack(track: Track, playCount: Int, playedAtMs: Long): Result<Unit> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        if (track.isLive) return Result.success(Unit)
        val model = CloudRecentTrack.fromTrack(uid, track, playCount, playedAtMs)
            ?: return Result.success(Unit)
        val docId = CloudDocIds.forTrack(track.id)
        val path = "users/$uid/recent_tracks/$docId"
        return try {
            upsertPreservingCreatedAt(
                ref = recentTracksCol(uid).document(docId),
                createMap = model.toCreateMap(),
                updateMap = model.toUpdateMap(),
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun clearRecentTracks(): Result<Unit> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        val path = "users/$uid/recent_tracks"
        return try {
            val snap = recentTracksCol(uid).limit(100).get().await()
            val batch = requireDb().batch()
            snap.documents.forEach { batch.delete(it.reference) }
            if (!snap.isEmpty) {
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun upsertPlaylist(playlist: PlaylistWithTracks): Result<Unit> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        val docId = CloudDocIds.forPlaylist(playlist.id)
        val path = "users/$uid/playlists/$docId"
        val model = CloudPlaylist(
            userId = uid,
            localPlaylistId = playlist.id,
            name = playlist.name.ifBlank { "Плейлист" },
            systemFavorites = playlist.isSystemFavorites,
            trackIds = playlist.tracks.map { it.id }.distinct().take(500),
        )
        return try {
            upsertPreservingCreatedAt(
                ref = playlistsCol(uid).document(docId),
                createMap = model.toCreateMap(),
                updateMap = model.toUpdateMap(),
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deletePlaylist(localPlaylistId: Long): Result<Unit> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        val docId = CloudDocIds.forPlaylist(localPlaylistId)
        val path = "users/$uid/playlists/$docId"
        return try {
            playlistsCol(uid).document(docId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun fetchLibrarySnapshot(): Result<CloudLibrarySnapshot> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        val basePath = "users/$uid"
        return try {
            val favTracksSnap = favoriteTracksCol(uid).limit(200).get().await()
            val favArtistsSnap = favoriteArtistsCol(uid).limit(150).get().await()
            val recentSnap = recentTracksCol(uid)
                .orderBy("playedAtMs", Query.Direction.DESCENDING)
                .limit(60)
                .get()
                .await()
            val playlistsSnap = playlistsCol(uid).limit(100).get().await()

            val favoriteTracks = favTracksSnap.documents.mapNotNull {
                it.toObject(CloudFavoriteTrack::class.java, ServerTimestampBehavior.ESTIMATE)
            }
            val favoriteArtists = favArtistsSnap.documents.mapNotNull {
                it.toObject(CloudFavoriteArtist::class.java, ServerTimestampBehavior.ESTIMATE)
            }
            val recentTracks = recentSnap.documents.mapNotNull {
                it.toObject(CloudRecentTrack::class.java, ServerTimestampBehavior.ESTIMATE)
            }
            val playlists = playlistsSnap.documents.mapNotNull {
                it.toObject(CloudPlaylist::class.java, ServerTimestampBehavior.ESTIMATE)
            }
            Result.success(
                CloudLibrarySnapshot(
                    favoriteTracks = favoriteTracks,
                    favoriteArtists = favoriteArtists,
                    recentTracks = recentTracks,
                    playlists = playlists,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, basePath)
            Result.failure(e)
        }
    }

    suspend fun pushLocalSnapshot(
        user: FirebaseUser,
        favoriteTracks: List<Track>,
        favoriteArtists: List<FavoriteArtistEntity>,
        recentTracks: List<Track>,
        playlists: List<PlaylistWithTracks>,
    ): Result<Unit> {
        val profileRes = upsertUserProfile(user)
        if (profileRes.isFailure) return profileRes

        var firstError: Throwable? = null
        favoriteTracks.filter { !it.isLive }.take(120).forEach { track ->
            upsertFavoriteTrack(track).onFailure { if (firstError == null) firstError = it }
        }
        favoriteArtists.filter { it.isFavorite || it.playCount > 0 }.take(80).forEach { artist ->
            upsertFavoriteArtist(artist).onFailure { if (firstError == null) firstError = it }
        }
        recentTracks.filter { !it.isLive }.take(40).forEach { track ->
            val playedAt = track.lastPlayedAt.takeIf { it > 0L } ?: System.currentTimeMillis()
            upsertRecentTrack(track, track.playCount.coerceAtLeast(1), playedAt)
                .onFailure { if (firstError == null) firstError = it }
        }
        playlists.filter { !it.isSystemFavorites }.take(50).forEach { pl ->
            upsertPlaylist(pl).onFailure { if (firstError == null) firstError = it }
        }
        return firstError?.let { Result.failure(it) } ?: Result.success(Unit)
    }

    fun observeFavoriteTrackIds(uid: String): Flow<List<CloudFavoriteTrack>> =
        if (uid.isBlank() || dbProvider == null) {
            flow { emit(emptyList()) }
        } else {
            val path = "users/$uid/favorite_tracks"
            favoriteTracksCol(uid)
                .limit(200)
                .snapshots()
                .map { snapshot ->
                    snapshot.documents.mapNotNull { doc ->
                        doc.toObject(CloudFavoriteTrack::class.java, ServerTimestampBehavior.ESTIMATE)
                    }
                }
                .catch { error ->
                    val unwrapped = unwrapFirestoreError(error)
                    if (unwrapped is CancellationException) throw unwrapped
                    handleFirestoreError(unwrapped, OperationType.LIST, path)
                    emit(emptyList())
                }
        }

    fun observeFavoriteArtists(uid: String): Flow<List<CloudFavoriteArtist>> =
        if (uid.isBlank() || dbProvider == null) {
            flow { emit(emptyList()) }
        } else {
            val path = "users/$uid/favorite_artists"
            favoriteArtistsCol(uid)
                .limit(150)
                .snapshots()
                .map { snapshot ->
                    snapshot.documents.mapNotNull { doc ->
                        doc.toObject(CloudFavoriteArtist::class.java, ServerTimestampBehavior.ESTIMATE)
                    }
                }
                .catch { error ->
                    val unwrapped = unwrapFirestoreError(error)
                    if (unwrapped is CancellationException) throw unwrapped
                    handleFirestoreError(unwrapped, OperationType.LIST, path)
                    emit(emptyList())
                }
        }

    fun observeRecentTracks(uid: String): Flow<List<CloudRecentTrack>> =
        if (uid.isBlank() || dbProvider == null) {
            flow { emit(emptyList()) }
        } else {
            val path = "users/$uid/recent_tracks"
            recentTracksCol(uid)
                .orderBy("playedAtMs", Query.Direction.DESCENDING)
                .limit(60)
                .snapshots()
                .map { snapshot ->
                    snapshot.documents.mapNotNull { doc ->
                        doc.toObject(CloudRecentTrack::class.java, ServerTimestampBehavior.ESTIMATE)
                    }
                }
                .catch { error ->
                    val unwrapped = unwrapFirestoreError(error)
                    if (unwrapped is CancellationException) throw unwrapped
                    handleFirestoreError(unwrapped, OperationType.LIST, path)
                    emit(emptyList())
                }
        }

    private fun unwrapFirestoreError(error: Throwable): Throwable {
        if (error is CancellationException) {
            var cause: Throwable? = error.cause
            while (cause != null) {
                if (cause is FirebaseFirestoreException) return cause
                cause = cause.cause
            }
        }
        return error
    }
}
