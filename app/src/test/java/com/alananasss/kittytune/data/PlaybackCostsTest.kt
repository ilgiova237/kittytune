package com.alananasss.kittytune.data

import com.alananasss.kittytune.data.wave.ParsedPreference
import com.alananasss.kittytune.data.wave.randomPair
import com.alananasss.kittytune.data.wave.rankWave
import com.alananasss.kittytune.data.wave.relatedPages
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class PlaybackCostsTest {
    @Test fun clearKeepsCurrentAndEarlierDuplicates() {
        for (index in -1..5) {
            val original = listOf(4, 2, 4, 3, 5)
            val queue = CopyOnWriteArrayList(original)
            clearQueueTail(queue, index)
            assertEquals(original.take(index + 1), queue)
        }
    }

    @Test fun waveSlotsPreserveManualDuplicates() {
        for (count in 0..3) {
            val queue = CopyOnWriteArrayList(listOf(0, 1, 2, 2, 1, 3))
            val ordered = listOf(3, 2, 1).take(count)
            val expected = queue.toMutableList()
            val slots = listOf(1, 3, 5)
            ordered.forEachIndexed { i, t -> expected[slots[i]] = t }
            slots.drop(count).reversed().forEach { expected.removeAt(it) }
            replaceWaveSlots(queue, slots, ordered)
            assertEquals(expected, queue)
        }
    }

    @Test fun cancellingWaiterDoesNotStartDuplicateDecode() = runBlocking {
        val shared = SharedDecode<Int?>()
        val gate = CompletableDeferred<Int?>()
        val owner = async(start = CoroutineStart.UNDISPATCHED) { shared.run(1) { gate.await() } }
        val waiter = async(start = CoroutineStart.UNDISPATCHED) { shared.run(1) { error("duplicate") } }
        waiter.cancelAndJoin()
        val next = async(start = CoroutineStart.UNDISPATCHED) { shared.run(1) { error("lost owner") } }
        assertEquals(7, shared.run(2) { 7 })
        gate.complete(null)
        assertNull(owner.await())
        assertNull(next.await())
        assertEquals(4, shared.run(1) { 4 })
    }

    @Test fun survivingWaiterTakesOverAfterOwnerCancellation() = runBlocking {
        val shared = SharedDecode<Int>()
        val owner = launch(start = CoroutineStart.UNDISPATCHED) { shared.run(1) { awaitCancellation() } }
        val other = async(start = CoroutineStart.UNDISPATCHED) { shared.run(1) { 12 } }
        owner.cancelAndJoin()
        assertEquals(12, withTimeout(2000) { other.await() })
    }

    @Test fun rankOnlyOnceAndPenalizeAfterFiltering() {
        val scores = listOf(0f, -2.5f, 0.05f, 5f, -4f)
        var calls = 0
        val (ordered, dropped) = rankWave(scores.indices.toList(), 0.05f, -2.5f) { calls++; scores[it] }
        assertEquals(listOf(3, 0, 2), ordered)
        assertEquals(listOf(1, 4), dropped)
        assertEquals(scores.size, calls)
    }

    @Test fun preferenceInvalidationAndReset() {
        var parses = 0
        val cache = ParsedPreference(0) { parses++; it.toInt() }
        repeat(1000) { assertEquals(1, cache.read("1")) }
        assertEquals(1, parses)
        assertEquals(2, cache.read("2"))
        assertEquals(0, cache.read(null))
        assertEquals(0, cache.read("bad"))
        assertEquals(1, cache.read("1"))
    }

    @Test fun sampleReadsOnlyTwoEntries() {
        var reads = 0
        val likes = object : AbstractList<Int>() {
            override val size = 100000
            override fun get(index: Int): Int { reads++; return index }
        }
        repeat(100) { assertEquals(2, likes.randomPair().distinct().size) }
        assertEquals(200, reads)
        assertEquals(listOf(1), listOf(1).randomPair())
        assertTrue(emptyList<Int>().randomPair().isEmpty())
    }

    @Test fun pagesOverlapAndFailuresStayIsolated() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val result = withTimeout(2000) {
            relatedPages(listOf(1, 2, 3)) {
                if (it == 1) gate.await()
                if (it == 2) error("offline")
                if (it == 3) gate.complete(Unit)
                listOf(it)
            }
        }
        assertEquals(listOf(listOf(1), emptyList(), listOf(3)), result)
    }

    @Test fun incrementalSaveMatchesFullJsonAndFallsBackOnEdits() {
        val file = File.createTempFile("likes", ".json")
        try {
            val cache = FavoriteSnapshot<String>()
            val sizes = mutableListOf<Int>()
            fun save(items: List<String>) {
                cache.save(file, items) { values, out ->
                    sizes.add(values.size)
                    out.write(values.joinToString(",", "[", "]") { "\"$it\"" })
                }
                assertEquals(items.joinToString(",", "[", "]") { "\"$it\"" }, file.readText())
            }
            save(listOf("é", "b"))
            save(listOf("c", "é", "b"))
            save(listOf("c", "é", "b"))
            save(listOf("d", "c", "a", "b"))
            save(listOf("b"))
            save(emptyList())
            assertEquals(listOf(2, 1, 4, 1, 0), sizes)
        } finally {
            file.delete()
        }
    }

    @Test fun insertionMatchesStableSortAcrossClockSkewAndImports() {
        for (old in listOf(listOf(3, 2, 1), listOf(2, 3, 1), emptyList())) {
            val tracks = old.map { it to "old" }
            for (time in 0..4) {
                val new = time to "new"
                assertEquals((listOf(new) + tracks).sortedByDescending { it.first },
                    insertLike(tracks, new) { it.first.toLong() })
            }
        }
    }
}
