package com.alananasss.kittytune.data

import com.alananasss.kittytune.domain.*
import com.google.gson.Gson
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ArtistProfileStoreTest {
    @get:Rule val temp = TemporaryFolder()
    private val gson = Gson()
    private fun profile(id:Long, name:String="Artist $id") = CachedArtistProfile(
        user=User(id,name,"https://example.invalid/$id"),
        allTracks=listOf(Track(id*100,"track",null,1000,User(id,name,null))),
        savedAtMs=1000,
    )
    private fun file(key:String) = File(temp.root, MessageDigest.getInstance("MD5").digest(key.toByteArray()).joinToString(""){"%02x".format(it)}+".json")
    private fun legacy(key:String,p:CachedArtistProfile) { file(key).writeText(gson.toJson(p)) }

    @Test fun directNameAliasLoadsOneFullProfileWithoutScanning() {
        val p=profile(1)
        ArtistProfileStore(temp.root,gson).save(listOf("sc:1","name:artist 1"),p,1)
        val reopened=ArtistProfileStore(temp.root,gson)
        assertEquals(p,reopened.getByName("  ARTIST 1  "))
        assertEquals(1,reopened.stats().fullReads);assertEquals(0,reopened.stats().headerReads)
        assertEquals(p,reopened.get("sc:1"))
    }
    @Test fun literalNamePrefixesRemainLiteral() {
        val p=profile(1,"name:Artist")
        val store=ArtistProfileStore(temp.root,gson)
        store.save(listOf("sc:1","name:name:artist"),p,1)
        assertEquals(p,store.getByName("name:Artist"))
    }
    @Test fun legacyFallbackReadsOnlyMatchingFullProfile() {
        for(id in 1L..5L) legacy("sc:$id",profile(id))
        val store=ArtistProfileStore(temp.root,gson)
        assertEquals(profile(4),store.getByName("Artist 4"))
        assertEquals(1,store.stats().fullReads);assertEquals(5,store.stats().headerReads)
        assertNull(store.getByName("missing artist"));assertEquals(1,store.stats().fullReads)
    }
    @Test fun artistEnumerationUsesPersistentLightIndexWithoutFullProfiles() {
        for(id in 1L..4L) legacy("sc:$id",profile(id))
        val store=ArtistProfileStore(temp.root,gson)
        val artists=store.artists()
        assertEquals(4,artists.size);assertEquals(0,store.stats().fullReads);assertEquals(4,store.stats().headerReads)
        val reopened=ArtistProfileStore(temp.root,gson)
        assertEquals(artists,reopened.artists())
        assertEquals(0,reopened.stats().headerReads);assertEquals(0,reopened.stats().retainedEntries)
    }
    @Test fun corruptIndexRebuildsAndChangedFilesInvalidateHeaders() {
        legacy("sc:1",profile(1))
        val store=ArtistProfileStore(temp.root,gson);assertEquals(1,store.artists().size)
        File(temp.root,"artist-users-v1.index").writeText("invalid index")
        val reopened=ArtistProfileStore(temp.root,gson);assertEquals(1,reopened.artists().size)
        legacy("sc:1",profile(1,"A different artist name"))
        assertEquals("A different artist name",reopened.artists().single().username)
        file("sc:1").delete();assertTrue(reopened.artists().isEmpty())
    }
    @Test fun malformedMetadataIsRejectedLikeTheFullModelButSafeListsRemainSafe() {
        val valid=gson.toJson(profile(1))
        file("sc:1").writeText(valid.replace("\"isSpotify\":false","\"isSpotify\":123"))
        file("sc:2").writeText("{\"user\":")
        file("sc:3").writeText("null")
        val store=ArtistProfileStore(temp.root,gson)
        assertTrue(store.artists().isEmpty())
        assertNull(store.get("sc:1"))
        file("sc:4").writeText("{\"user\":{\"id\":4,\"username\":\"Safe\"},\"all_tracks\":[null,{\"id\":0},false]}")
        assertEquals("Safe",store.artists().single().username)
        assertTrue(store.get("sc:4")!!.allTracks.isEmpty())
    }
    @Test fun evictionPreservesOfflineDataAndCachedHitsReuseSanitizedProfile() {
        val store=ArtistProfileStore(temp.root,gson,maxEntries=2)
        for(id in 1L..8L) store.save(listOf("sc:$id"),profile(id),id)
        assertEquals(2,store.stats().retainedEntries)
        assertEquals(profile(1),store.get("sc:1"))
        val first=store.get("sc:1");assertSame(first,store.get("sc:1"))
        assertEquals(8,ArtistProfileStore(temp.root,gson).artists().size)
    }
    @Test fun oversizedProfilesRemainReadableWithoutBeingRetained() {
        val store=ArtistProfileStore(temp.root,gson,maxSerializedBytes=10)
        store.save(listOf("sc:1"),profile(1),1)
        assertEquals(0,store.stats().retainedEntries)
        assertEquals(profile(1),store.get("sc:1"));assertEquals(0,store.stats().retainedEntries)
        assertTrue(store.stats().serializedWeight<=10)
    }
    @Test fun olderQueuedWritesCannotOverwriteNewerPrimaryOrNameAliases() {
        val store=ArtistProfileStore(temp.root,gson)
        store.save(listOf("sc:2","name:shared"),profile(2,"Shared"),20)
        store.save(listOf("sc:1","name:shared"),profile(1,"Shared"),10)
        assertEquals(2L,store.getByName("Shared")!!.user!!.id)
        assertEquals(1L,store.get("sc:1")!!.user!!.id)
        store.save(listOf("sc:2","name:shared"),profile(3,"Shared"),15)
        assertEquals(2L,ArtistProfileStore(temp.root,gson).get("sc:2")!!.user!!.id)
    }
    @Test fun serializationFailureLeavesTheExistingOfflineFileIntact() {
        val original=profile(1)
        ArtistProfileStore(temp.root,gson).save(listOf("sc:1"),original,1)
        val bytes=file("sc:1").readBytes()
        val failing=com.google.gson.GsonBuilder().registerTypeAdapter(User::class.java,
            com.google.gson.JsonSerializer<User> { _,_,_ -> throw com.google.gson.JsonIOException("test write failure") }).create()
        try {
            ArtistProfileStore(temp.root,failing).save(listOf("sc:1"),profile(2),2)
            fail("expected serialization failure")
        } catch (_: com.google.gson.JsonIOException) { }
        assertArrayEquals(bytes,file("sc:1").readBytes())
        assertEquals(original,ArtistProfileStore(temp.root,gson).get("sc:1"))
        assertTrue(temp.root.listFiles()!!.none{it.extension=="tmp"})
    }
    @Test fun totalSerializedWeightEvictsWithoutDeletingAnyProfile() {
        val budget=gson.toJson(profile(1)).toByteArray().size*2L
        val store=ArtistProfileStore(temp.root,gson,maxEntries=20,maxSerializedBytes=budget)
        for(id in 1L..8L) store.save(listOf("sc:$id"),profile(id),id)
        assertTrue(store.stats().serializedWeight<=budget)
        assertTrue(store.stats().retainedEntries in 1..2)
        for(id in 1L..8L) assertEquals(profile(id),store.get("sc:$id"))
    }
    @Test fun concurrentReadsAndWritesProduceCompleteFilesAndBoundedRetention() {
        val store=ArtistProfileStore(temp.root,gson,maxEntries=3)
        val pool=Executors.newFixedThreadPool(4)
        try {
            val tasks=(1L..12L).map{id ->pool.submit {
                store.save(listOf("sc:$id","name:shared"),profile(id,"Shared"),id)
                assertNotNull(store.get("sc:$id"));store.artists()
            }}
            tasks.forEach{it.get(10,TimeUnit.SECONDS)}
            assertEquals(12L,store.getByName("Shared")!!.user!!.id)
            assertTrue(store.stats().retainedEntries<=3)
            assertEquals(12L,ArtistProfileStore(temp.root,gson).getByName("Shared")!!.user!!.id)
        } finally { pool.shutdownNow() }
    }
}
