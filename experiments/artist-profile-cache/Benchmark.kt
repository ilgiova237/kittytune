package com.alananasss.kittytune.data
import com.alananasss.kittytune.domain.*
import com.google.gson.Gson
import com.google.gson.stream.JsonReader
import java.io.File
import kotlin.system.measureNanoTime
import java.lang.management.ManagementFactory
fun main(args:Array<String>) {
 val dir=File(args[0]);dir.mkdirs();val gson=Gson();LegacyScan.dir=dir
 for(i in 0 until 6) {
  val user=User(i+1L,"Artist $i","https://example.invalid/avatar/$i")
  val tracks=List(500){Track(id=i*10000L+it,title="Track $it",artworkUrl="https://example.invalid/cover/$it",durationMs=240000,user=user)}
  val profile=CachedArtistProfile(user=user,allTracks=tracks,popularTracks=tracks.take(50),likedTracks=tracks.take(100))
  val json=gson.toJson(profile)
  File(dir,"primary-$i.json").writeText(json);File(dir,"name-$i.json").writeText(json)
 }
 val index=File(dir,"artist-users-v1.index")
 fun candidate():List<User> { index.delete();return ArtistProfileStore(dir,gson).artists() }
 check(LegacyScan.getAllCachedArtists()==candidate())
 repeat(3){LegacyScan.getAllCachedArtists();candidate()}
 val bean=ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
 bean.isThreadAllocatedMemoryEnabled=true
 val id=Thread.currentThread().threadId()
 fun measure(old:Boolean):Pair<Long,Long>{val before=bean.getThreadAllocatedBytes(id);val nanos=measureNanoTime{val users=if(old)LegacyScan.getAllCachedArtists() else candidate();check(users.size==6)};return nanos to (bean.getThreadAllocatedBytes(id)-before)}
 val old=mutableListOf<Pair<Long,Long>>();val now=mutableListOf<Pair<Long,Long>>()
 repeat(7){if(it%2==0){old+=measure(true);now+=measure(false)}else{now+=measure(false);old+=measure(true)}}
 val warmStore=ArtistProfileStore(dir,gson)
 check(warmStore.artists()==LegacyScan.getAllCachedArtists())
 val beforeWarm=warmStore.stats()
 val warmBefore=bean.getThreadAllocatedBytes(id)
 val warmTime=measureNanoTime {repeat(100){check(warmStore.artists().size==6)}}
 val warmBytes=bean.getThreadAllocatedBytes(id)-warmBefore
 check(warmStore.stats().headerReads==beforeWarm.headerReads && warmStore.stats().fullReads==0)
 println("scope=synthetic JVM component; actual production store/models; no Android whole-app timing or retained-heap claim")
 println("warmIndexMeanMs=${warmTime/100e6} warmAllocatedBytesPerScan=${warmBytes/100} fullProfileReads=${warmStore.stats().fullReads}")
 println("artists=6 files=12 serializedTracksPerFile=650 totalBytes=${dir.listFiles()!!.sumOf{it.length()}}")
 println("baselineMedianMs=${old.map{it.first/1e6}.sorted()[3]} indexedColdMedianMs=${now.map{it.first/1e6}.sorted()[3]}")
 println("baselineAllocatedBytes=${old.map{it.second}.sorted()[3]} indexedColdAllocatedBytes=${now.map{it.second}.sorted()[3]}")
}
