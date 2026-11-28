package com.alananasss.kittytune.ui.profile

import android.app.Application
import android.os.StrictMode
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
        withTimeout(10000) { while(NetworkUtils.isInternetAvailable(app)) delay(100) }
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
            withTimeout(10000) {
                while(!withContext(Dispatchers.Main){model.user?.id==p.user!!.id && !model.isLoading && model.allTracks.toList()==p.allTracks}) delay(25)
            }
        }
        try {
            withContext(Dispatchers.Main){model.loadProfile(profiles[0].user!!.id)}
            awaitProfile(profiles[0])
            withContext(Dispatchers.Main){model.loadProfile(profiles[1].user!!.id);model.loadProfile(profiles[2].user!!.id)}
            awaitProfile(profiles[2])
            delay(150)
            withContext(Dispatchers.Main){assertEquals(profiles[2].user,model.user);assertEquals(profiles[2].allTracks,model.allTracks.toList())}
            assertTrue(violations.toString(),violations.isEmpty())
        } finally {
            withContext(Dispatchers.Main){model.viewModelScope.cancel();StrictMode.setThreadPolicy(previous)}
        }
    }
}
