package com.alananasss.kittytune.data

import com.alananasss.kittytune.data.spotify.SpotifyArtist
import com.alananasss.kittytune.domain.User
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/** IO-only store. Metadata never retains track lists; complete profiles have a bounded LRU. */
internal class ArtistProfileStore(
    private val directory: File,
    private val gson: Gson,
    private val maxEntries: Int = 6,
    private val maxSerializedBytes: Long = 8L * 1024 * 1024,
) {
    init { require(maxEntries > 0 && maxSerializedBytes > 0) }

    // Same non-list fields/adapters as CachedArtistProfile: malformed metadata must not
    // become a valid artist merely because we no longer deserialize its track lists.
    private data class Header(
        val user: User? = null,
        @SerializedName("isSpotify", alternate = ["is_spotify"]) val isSpotify: Boolean = false,
        @SerializedName("isVk", alternate = ["is_vk"]) val isVk: Boolean = false,
        @SerializedName("vkPageUrl", alternate = ["vk_page_url"]) val vkPageUrl: String? = null,
        @SerializedName("spotifyArtist", alternate = ["spotify_artist"]) val spotifyArtist: SpotifyArtist? = null,
        @SerializedName("savedAtMs", alternate = ["saved_at_ms"]) val savedAtMs: Long = 0,
    )
    private data class Card(val fileName: String, val length: Long, val modified: Long, val user: User?)
    private data class Index(val version: Int = 1, val cards: List<Card> = emptyList())
    private data class Entry(val profile: CachedArtistProfile, val weight: Long)
    internal data class Stats(val fullReads: Int, val headerReads: Int, val retainedEntries: Int, val serializedWeight: Long)

    private val memory = LinkedHashMap<String, Entry>(8, 0.75f, true)
    private val cards = LinkedHashMap<String, Card>()
    private val versions = HashMap<String, Long>()
    private var loadedIndex = false
    private var weight = 0L
    private var fullReads = 0
    private var headerReads = 0
    private val indexFile get() = File(directory, "artist-users-v1.index")

    @Synchronized fun stats(): Stats = Stats(fullReads, headerReads, memory.size, weight)

    private fun fileFor(key: String) = File(directory, fileName(key))

    private fun fileName(key: String): String = try {
        MessageDigest.getInstance("MD5").digest(key.toByteArray())
            .joinToString("") { "%02x".format(it) } + ".json"
    } catch (_: Exception) {
        key.replace(Regex("[^a-zA-Z0-9_-]"), "_") + ".json"
    }

    private fun ensureIndex() {
        if (loadedIndex) return
        loadedIndex = true
        try {
            if (indexFile.isFile) indexFile.bufferedReader().use { reader ->
                val saved = gson.fromJson(reader, Index::class.java)
                if (saved?.version == 1) saved.cards.filterNotNull().forEach { cards[it.fileName] = it }
            }
        } catch (_: Exception) { cards.clear() }
    }

    private fun writeAtomically(target: File, write: (File) -> Unit) {
        directory.mkdirs()
        val temporary = File.createTempFile("artist-", ".tmp", directory)
        try {
            write(temporary)
            try {
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally { temporary.delete() }
    }

    private fun persistIndex() {
        // This is a disposable acceleration structure. A failed index write must not
        // hide an otherwise successfully saved offline profile.
        try { writeAtomically(indexFile) { file -> file.bufferedWriter().use { gson.toJson(Index(cards = cards.values.toList()), it) } } }
        catch (_: Exception) { }
    }

    private fun retain(file: File, profile: CachedArtistProfile) {
        memory.remove(file.name)?.let { weight -= it.weight }
        val bytes = file.length()
        if (profile.user == null || bytes > maxSerializedBytes) return
        memory[file.name] = Entry(profile, bytes)
        weight += bytes
        val iterator = memory.entries.iterator()
        while (memory.size > maxEntries || weight > maxSerializedBytes) {
            val removed = iterator.next(); weight -= removed.value.weight; iterator.remove()
        }
    }

    private fun readProfile(file: File): CachedArtistProfile? {
        memory[file.name]?.let { return it.profile }
        if (!file.isFile || file.length() == 0L) return null
        return try {
            fullReads++
            val profile = file.bufferedReader().use { gson.fromJson(it, CachedArtistProfile::class.java) }
            if (profile?.user == null) {
                file.delete(); cards.remove(file.name); null
            } else {
                val safe = profile.sanitized()
                retain(file, safe)
                cards[file.name] = Card(file.name, file.length(), file.lastModified(), safe.user)
                safe
            }
        } catch (_: Exception) {
            file.delete(); cards.remove(file.name); null
        }
    }

    /** Keys passed here are already canonical; name aliases must not be normalized twice. */
    @Synchronized fun get(canonicalKey: String): CachedArtistProfile? {
        ensureIndex()
        return readProfile(fileFor(canonicalKey))
    }

    /** Revision is issued before dispatching IO so older queued writes cannot win a race. */
    @Synchronized fun save(keys: List<String>, profile: CachedArtistProfile, revision: Long) {
        ensureIndex()
        val safe = profile.sanitized()
        val targets = keys.distinct().map(::fileFor).filter { revision >= (versions[it.name] ?: Long.MIN_VALUE) }
        if (targets.isEmpty()) return
        // Serialize once to a temporary file instead of constructing a full JSON String.
        directory.mkdirs()
        val serialized = File.createTempFile("profile-", ".tmp", directory)
        try {
            serialized.bufferedWriter().use { gson.toJson(safe, it) }
            for (target in targets) {
                writeAtomically(target) { copy -> serialized.inputStream().use { input -> copy.outputStream().use { input.copyTo(it) } } }
                versions[target.name] = revision
                cards[target.name] = Card(target.name, target.length(), target.lastModified(), safe.user)
                retain(target, safe)
            }
        } finally { serialized.delete() }
        persistIndex()
    }

    private fun diskCards(): List<Card> {
        ensureIndex()
        val files = directory.listFiles { file -> file.isFile && file.extension == "json" } ?: emptyArray()
        val present = files.mapTo(HashSet()) { it.name }
        var changed = cards.keys.retainAll(present)
        val result = ArrayList<Card>(files.size)
        for (file in files) {
            var card = cards[file.name]
            if (card == null || card.length != file.length() || card.modified != file.lastModified()) {
                // Gson streams past the safe-adapter lists: no Track/Playlist trees.
                val user = try {
                    headerReads++
                    file.bufferedReader().use { gson.fromJson(it, Header::class.java)?.user }
                } catch (_: Exception) { null }
                card = Card(file.name, file.length(), file.lastModified(), user)
                cards[file.name] = card
                memory.remove(file.name)?.let { weight -= it.weight }
                changed = true
            }
            result.add(card)
        }
        if (changed) persistIndex()
        return result
    }

    @Synchronized fun artists(): List<User> {
        val disk = diskCards()
        val remembered = memory.values.mapNotNull { it.profile.user }
        return (remembered + disk.mapNotNull { it.user }).distinctBy { it.username?.trim()?.lowercase() }
    }

    @Synchronized fun getByName(name: String): CachedArtistProfile? {
        if (name.isBlank()) return null
        val clean = name.trim().lowercase()
        get("name:$clean")?.let { return it }
        memory.values.firstOrNull { it.profile.user?.username?.trim()?.lowercase() == clean }?.let { return it.profile }
        for (card in diskCards()) {
            if (card.user?.username?.trim()?.lowercase() == clean) {
                readProfile(File(directory, card.fileName))?.let { return it }
            }
        }
        return null
    }

    @Synchronized fun profiles(): List<CachedArtistProfile> {
        val profiles = memory.values.map { it.profile }.toMutableList()
        for (card in diskCards()) readProfile(File(directory, card.fileName))?.let { profiles.add(it) }
        return profiles.distinctBy { it.user?.username?.trim()?.lowercase() }
    }
}
