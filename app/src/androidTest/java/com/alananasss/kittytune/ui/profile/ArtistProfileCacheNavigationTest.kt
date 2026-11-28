package com.alananasss.kittytune.ui.profile

import android.app.Application
import android.os.StrictMode
import android.os.Build
import android.os.ParcelFileDescriptor
import android.net.ConnectivityManager
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.lifecycle.viewModelScope
import com.alananasss.kittytune.data.ArtistProfileStore
import com.alananasss.kittytune.data.CachedArtistProfile
import com.alananasss.kittytune.domain.Track
import com.alananasss.kittytune.domain.User
import com.alananasss.kittytune.utils.NetworkUtils
import com.google.gson.Gson
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executor

@RunWith(AndroidJUnit4::class)
class ArtistProfileCacheNavigationTest {
    @Test fun offlineProfileReadsStayOffMainRestoreCompleteContentAndRespectLatestRequest() = runBlocking {
        val app=ApplicationProvider.getApplicationContext<Application>()
        // Establish offline state here, after installation/build work, rather than
        // relying on host commands issued several minutes before instrumentation.
        check(Build.HARDWARE == "ranchu" || Build.HARDWARE == "goldfish") {
            "This network-isolating regression requires a dedicated Android emulator"
        }
        val automation=InstrumentationRegistry.getInstrumentation().uiAutomation
        fun shell(command:String):String = ParcelFileDescriptor.AutoCloseInputStream(
            automation.executeShellCommand(command)
        ).bufferedReader().use { it.readText().trim() }
        val airplane=shell("settings get global airplane_mode_on")
        val wifi=shell("settings get global wifi_on")
        val data=shell("settings get global mobile_data")
        fun networkState():String {
            val manager=app.getSystemService(ConnectivityManager::class.java)
            return "active=${manager.activeNetwork}, capabilities=${manager.getNetworkCapabilities(manager.activeNetwork)}"
        }
        try {
            shell("cmd connectivity airplane-mode enable")
            shell("svc wifi disable")
            shell("svc data disable")
            val offline=withTimeoutOrNull(10000) {
                while(NetworkUtils.isInternetAvailable(app)) delay(100)
                true
            } == true
            assertTrue("Offline test precondition failed: ${networkState()}",offline)
            fun profile(id:Long) = CachedArtistProfile(user=User(id,"Artist $id",null),
                allTracks=List(3){Track(id*100+it,"Track $it",null,1000,User(id,"Artist $id",null))},savedAtMs=1000)
            val profiles=(987654301L..987654303L).map(::profile)
            val directory=File(app.filesDir,"artist_profiles")
            val seed=ArtistProfileStore(directory,Gson())
            withContext(Dispatchers.IO) { profiles.forEachIndexed{index,p ->seed.save(listOf("sc:${p.user!!.id}"),p,index.toLong())} }
            val violations=ConcurrentLinkedQueue<Throwable>()
            lateinit var model:ProfileViewModel
            lateinit var previous:StrictMode.ThreadPolicy
            withContext(Dispatchers.Main) {
                model=ProfileViewModel(app)
                // Simulate a header published by a cancelled, incomplete profile load.
                model.user=profiles[0].user
                model.allTracks.add(profiles[0].allTracks.first())
                previous=StrictMode.getThreadPolicy()
                StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.Builder(previous).detectDiskReads().detectDiskWrites()
                    .penaltyListener(Executor{it.run()}) { violation ->
                        if(violation.stackTrace.any{it.className.contains("ArtistProfileStore")||it.className.contains("ArtistProfileCache")}) violations.add(violation)
                    }.build())
            }
            suspend fun awaitProfile(p:CachedArtistProfile) {
                val loaded=withTimeoutOrNull(10000) {
                    while(!withContext(Dispatchers.Main){model.user?.id==p.user!!.id && !model.isLoading && model.allTracks.toList()==p.allTracks}) delay(25)
                    true
                } == true
                val observed=withContext(Dispatchers.Main){"user=${model.user?.id}, loading=${model.isLoading}, tracks=${model.allTracks.size}"}
                assertTrue("Cached profile ${p.user!!.id} not restored ($observed); ${networkState()}",loaded)
            }
            try {
                assertFalse("Emulator reconnected before cached load: ${networkState()}",NetworkUtils.isInternetAvailable(app))
                withContext(Dispatchers.Main){model.loadProfile(profiles[0].user!!.id)}
                awaitProfile(profiles[0])
                assertFalse("Emulator reconnected before navigation: ${networkState()}",NetworkUtils.isInternetAvailable(app))
                withContext(Dispatchers.Main){model.loadProfile(profiles[1].user!!.id);model.loadProfile(profiles[2].user!!.id)}
                awaitProfile(profiles[2])
                delay(150)
                withContext(Dispatchers.Main){assertEquals(profiles[2].user,model.user);assertEquals(profiles[2].allTracks,model.allTracks.toList())}
                assertTrue(violations.toString(),violations.isEmpty())
            } finally {
                withContext(Dispatchers.Main){model.viewModelScope.cancel();StrictMode.setThreadPolicy(previous)}
            }
        } finally {
            shell("cmd connectivity airplane-mode ${if(airplane == "1") "enable" else "disable"}")
            if(wifi == "0" || wifi == "1" || wifi == "2") shell("svc wifi ${if(wifi == "0") "disable" else "enable"}")
            if(data == "0" || data == "1") shell("svc data ${if(data == "0") "disable" else "enable"}")
        }
    }
}
