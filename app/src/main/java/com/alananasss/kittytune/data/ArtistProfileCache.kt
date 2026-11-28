package com.alananasss.kittytune.data

import android.content.Context
import android.util.Log
import com.alananasss.kittytune.KittyTuneApp
import com.alananasss.kittytune.data.local.AppDatabase
import com.alananasss.kittytune.data.local.toTrack
import com.alananasss.kittytune.domain.Track
import com.alananasss.kittytune.domain.User
import com.alananasss.kittytune.utils.AppUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File


object ArtistProfileCache {
    private const val TAG = "ArtistProfileCache"
    private val gson = AppUtils.gson

    private val dir: File by lazy {
        File(KittyTuneApp.instance.filesDir, "artist_profiles").apply { mkdirs() }
    }

    private val revisions = java.util.concurrent.atomic.AtomicLong()
    private val store by lazy { ArtistProfileStore(dir, gson) }

    fun normalizeKey(rawKey: String): String {
        val trimmed = rawKey.trim()
        val clean = com.alananasss.kittytune.data.spotify.SpotifyRepository.extractId(trimmed)
        return when {
            trimmed.startsWith("spotify") -> "spotify:$clean"
            clean.length == 22 && clean.all { it.isLetterOrDigit() } -> "spotify:$clean"
            trimmed.startsWith("sc:") || trimmed.startsWith("profile:") -> "sc:${trimmed.substringAfter(':')}"
            trimmed.toLongOrNull() != null -> "sc:$trimmed"
            trimmed.startsWith("vk") -> "vk:$trimmed"
            else -> "name:${trimmed.lowercase()}"
        }
    }

    suspend fun save(rawKey: String, profile: CachedArtistProfile) {
        val primary = normalizeKey(rawKey)
        val keys = listOfNotNull(primary, profile.user?.username?.takeIf { it.isNotBlank() }
            ?.let { "name:${it.trim().lowercase()}" }).distinct()
        val revision = revisions.incrementAndGet()
        withContext(Dispatchers.IO) {
            try { store.save(keys, profile, revision) }
            catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Log.w(TAG, "Failed to persist artist profile", e)
            }
        }
    }

    suspend fun get(rawKey: String): CachedArtistProfile? = withContext(Dispatchers.IO) {
        store.get(normalizeKey(rawKey))
    }

    suspend fun getByName(artistName: String): CachedArtistProfile? = withContext(Dispatchers.IO) {
        // This is already a canonical name key: do not normalize it a second time.
        store.getByName(artistName)
    }

    suspend fun getAllCachedArtists(): List<User> = withContext(Dispatchers.IO) { store.artists() }

    suspend fun getAllCachedProfiles(): List<CachedArtistProfile> = withContext(Dispatchers.IO) { store.profiles() }

    suspend fun synthesizeFromDownloads(rawQuery: String, context: Context): CachedArtistProfile? = withContext(Dispatchers.IO) {
        val clean = rawQuery.trim().lowercase()
        if (clean.isBlank()) return@withContext null

        try {
            val db = AppDatabase.getDatabase(context).downloadDao()
            val allLocal = db.getAllTracksList().filter { it.localAudioPath.isNotEmpty() }
            val matching = allLocal.filter {
                val aName = it.artist.lowercase()
                aName == clean || aName.contains(clean) || clean.contains(aName)
            }

            if (matching.isNotEmpty()) {
                val primaryName = matching.first().artist
                val artwork = matching.firstOrNull { it.localArtworkPath.isNotEmpty() || it.artworkUrl.isNotEmpty() }
                    ?.let { it.localArtworkPath.ifEmpty { it.artworkUrl } }

                val tracks = matching.map { local ->
                    local.toTrack(
                        artworkOverride = local.localArtworkPath.ifEmpty { local.artworkUrl },
                        isLiked = true
                    )
                }

                val stableId = kotlin.math.abs(primaryName.hashCode().toLong())
                val synthesizedUser = User(
                    id = stableId,
                    username = primaryName,
                    avatarUrl = artwork,
                    trackCount = tracks.size
                )

                val profile = CachedArtistProfile(
                    user = synthesizedUser,
                    popularTracks = tracks,
                    allTracks = tracks
                )
                save(rawQuery, profile)
                profile
            } else {
                null
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            null
        }
    }
}
