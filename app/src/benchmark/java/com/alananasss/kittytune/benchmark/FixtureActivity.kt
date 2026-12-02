package com.alananasss.kittytune.benchmark

import android.os.Bundle
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/** Only packaged in the isolated benchmark application, never in release/debug. */
class FixtureActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        check(packageName == "com.alananasss.kittytune.benchmark")
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                val destination = StartDestination.valueOf(
                    intent.getStringExtra("destination") ?: "LIBRARY"
                )
                TokenManager(this@FixtureActivity).setGuestMode(true)
                PlayerPreferences(this@FixtureActivity).apply {
                    setSetupCompleted(true)
                    setStartDestination(destination)
                    setAppLanguage(AppLanguage.ENGLISH)
                    setAutoUpdateEnabled(false)
                    setAchievementPopupsEnabled(false)
                }
                // Drain pending apply() writes before the harness force-stops the process.
                check(getSharedPreferences("player_state", MODE_PRIVATE).edit().commit())
                check(getSharedPreferences("soundtune_auth", MODE_PRIVATE).edit().commit())

                val database = AppDatabase.getDatabase(this@FixtureActivity)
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
            }
            setContentView(TextView(this@FixtureActivity).apply {
                text = "fixture-ready"
                contentDescription = "fixture-ready"
            })
        }
    }
}
