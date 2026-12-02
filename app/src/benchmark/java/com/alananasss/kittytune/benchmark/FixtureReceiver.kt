package com.alananasss.kittytune.benchmark

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.room.withTransaction
import com.alananasss.kittytune.data.TokenManager
import com.alananasss.kittytune.data.local.AppDatabase
import com.alananasss.kittytune.data.local.AppLanguage
import com.alananasss.kittytune.data.local.LocalPlaylist
import com.alananasss.kittytune.data.local.LocalTrack
import com.alananasss.kittytune.data.local.PlayerPreferences
import com.alananasss.kittytune.data.local.PlaylistTrackCrossRef
import com.alananasss.kittytune.data.local.StartDestination
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.util.Locale

/** Shell-only setup endpoint, packaged solely in the isolated benchmark application. */
class FixtureReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        check(context.packageName == "com.alananasss.kittytune.benchmark")
        val result = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                withTimeout(8_000) {
                    val destination = StartDestination.valueOf(
                        intent.getStringExtra("destination") ?: "LIBRARY"
                    )
                    TokenManager(context).setGuestMode(true)
                    PlayerPreferences(context).apply {
                        setSetupCompleted(true)
                        setStartDestination(destination)
                        setAppLanguage(AppLanguage.ENGLISH)
                        setAutoUpdateEnabled(false)
                        setAchievementPopupsEnabled(false)
                    }
                    // Drain pending apply() writes before the harness force-stops the process.
                    check(context.getSharedPreferences("player_state", Context.MODE_PRIVATE).edit().commit())
                    check(context.getSharedPreferences("soundtune_auth", Context.MODE_PRIVATE).edit().commit())

                    val database = AppDatabase.getDatabase(context)
                    database.withTransaction {
                        val dao = database.downloadDao()
                        for (playlist in 1..20) {
                            val playlistId = -10_000L - playlist
                            dao.insertPlaylist(LocalPlaylist(
                                id = playlistId,
                                title = String.format(Locale.ROOT, "Profile playlist %02d", playlist),
                                artist = "Benchmark Artist",
                                artworkUrl = "",
                                trackCount = 25,
                                isUserCreated = true,
                                addedAt = 1_700_000_000_000L - playlist
                            ))
                            for (track in 1..25) {
                                val trackId = -100_000L - playlist * 100L - track
                                dao.insertTrack(LocalTrack(
                                    id = trackId,
                                    title = String.format(Locale.ROOT, "Profile track %02d", track),
                                    artist = "Benchmark Artist",
                                    artworkUrl = "",
                                    duration = 180_000,
                                    localAudioPath = "",
                                    localArtworkPath = "",
                                    downloadedAt = 1_700_000_000_000L - track
                                ))
                                dao.insertPlaylistTrackRef(PlaylistTrackCrossRef(
                                    playlistId, trackId, 1_700_000_000_000L + track
                                ))
                            }
                        }
                    }
                    result.resultCode = Activity.RESULT_OK
                    result.resultData = "fixture-ready:${destination.name}:20:500"
                }
            } catch (error: Exception) {
                Log.e("BenchmarkFixture", "Fixture setup failed", error)
                result.resultCode = Activity.RESULT_CANCELED
                result.resultData = "fixture-error:${error.javaClass.simpleName}:${error.message}"
            } finally {
                result.finish()
            }
        }
    }
}
