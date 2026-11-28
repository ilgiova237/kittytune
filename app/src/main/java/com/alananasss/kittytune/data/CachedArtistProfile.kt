package com.alananasss.kittytune.data

import com.alananasss.kittytune.domain.*
import com.alananasss.kittytune.data.spotify.SpotifyArtist
import com.google.gson.annotations.JsonAdapter
import com.google.gson.annotations.SerializedName

data class CachedArtistProfile(
    @SerializedName("user") val user: User? = null,
    @SerializedName("isSpotify", alternate = ["is_spotify"]) val isSpotify: Boolean = false,
    @SerializedName("isVk", alternate = ["is_vk"]) val isVk: Boolean = false,
    @SerializedName("vkPageUrl", alternate = ["vk_page_url"]) val vkPageUrl: String? = null,
    @SerializedName("spotifyArtist", alternate = ["spotify_artist"]) val spotifyArtist: SpotifyArtist? = null,
    @SerializedName("popularTracks", alternate = ["popular_tracks"]) @JsonAdapter(SafeTrackListAdapter::class) val popularTracks: List<Track> = emptyList(),
    @SerializedName("allTracks", alternate = ["all_tracks"]) @JsonAdapter(SafeTrackListAdapter::class) val allTracks: List<Track> = emptyList(),
    @SerializedName("popularReleases", alternate = ["popular_releases"]) @JsonAdapter(SafePlaylistListAdapter::class) val popularReleases: List<Playlist> = emptyList(),
    @SerializedName("albums") @JsonAdapter(SafePlaylistListAdapter::class) val albums: List<Playlist> = emptyList(),
    @SerializedName("singles") @JsonAdapter(SafePlaylistListAdapter::class) val singles: List<Playlist> = emptyList(),
    @SerializedName("compilations") @JsonAdapter(SafePlaylistListAdapter::class) val compilations: List<Playlist> = emptyList(),
    @SerializedName("appearsOn", alternate = ["appears_on"]) @JsonAdapter(SafePlaylistListAdapter::class) val appearsOn: List<Playlist> = emptyList(),
    @SerializedName("discoveredOn", alternate = ["discovered_on"]) @JsonAdapter(SafePlaylistListAdapter::class) val discoveredOn: List<Playlist> = emptyList(),
    @SerializedName("similarArtists", alternate = ["similar_artists"]) @JsonAdapter(SafeUserListAdapter::class) val similarArtists: List<User> = emptyList(),
    @SerializedName("playlists") @JsonAdapter(SafePlaylistListAdapter::class) val playlists: List<Playlist> = emptyList(),
    @SerializedName("likedTracks", alternate = ["liked_tracks"]) @JsonAdapter(SafeTrackListAdapter::class) val likedTracks: List<Track> = emptyList(),
    @SerializedName("repostedTracks", alternate = ["reposted_tracks"]) @JsonAdapter(SafeTrackListAdapter::class) val repostedTracks: List<Track> = emptyList(),
    @SerializedName("savedAtMs", alternate = ["saved_at_ms"]) val savedAtMs: Long = System.currentTimeMillis()
)

fun CachedArtistProfile.sanitized(): CachedArtistProfile = copy(
    popularTracks = (popularTracks as? List<*>)?.filterIsInstance<Track>() ?: emptyList(),
    allTracks = (allTracks as? List<*>)?.filterIsInstance<Track>() ?: emptyList(),
    popularReleases = (popularReleases as? List<*>)?.filterIsInstance<Playlist>() ?: emptyList(),
    albums = (albums as? List<*>)?.filterIsInstance<Playlist>() ?: emptyList(),
    singles = (singles as? List<*>)?.filterIsInstance<Playlist>() ?: emptyList(),
    compilations = (compilations as? List<*>)?.filterIsInstance<Playlist>() ?: emptyList(),
    appearsOn = (appearsOn as? List<*>)?.filterIsInstance<Playlist>() ?: emptyList(),
    discoveredOn = (discoveredOn as? List<*>)?.filterIsInstance<Playlist>() ?: emptyList(),
    similarArtists = (similarArtists as? List<*>)?.filterIsInstance<User>() ?: emptyList(),
    playlists = (playlists as? List<*>)?.filterIsInstance<Playlist>() ?: emptyList(),
    likedTracks = (likedTracks as? List<*>)?.filterIsInstance<Track>() ?: emptyList(),
    repostedTracks = (repostedTracks as? List<*>)?.filterIsInstance<Track>() ?: emptyList(),
)
