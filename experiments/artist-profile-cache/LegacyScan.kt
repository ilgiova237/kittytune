package com.alananasss.kittytune.data
import com.alananasss.kittytune.domain.User
import com.google.gson.Gson
import java.io.File
object LegacyScan { lateinit var dir:File; private val memory=java.util.concurrent.ConcurrentHashMap<String,CachedArtistProfile>();private val gson=Gson()
    fun getAllCachedArtists(): List<User> {
        val artists = mutableListOf<User>()
        // From memory
        artists.addAll(memory.values.mapNotNull { it.user })

        // From disk
        try {
            val files = dir.listFiles { f -> f.extension == "json" } ?: emptyArray()
            for (file in files) {
                try {
                    val json = file.readText()
                    val profile: CachedArtistProfile = gson.fromJson(json, CachedArtistProfile::class.java)
                    profile.user?.let { artists.add(it) }
                } catch (_: Exception) {}
            }
        } catch (_: Exception) {}

        return artists.distinctBy { it.username?.trim()?.lowercase() }
    }

}