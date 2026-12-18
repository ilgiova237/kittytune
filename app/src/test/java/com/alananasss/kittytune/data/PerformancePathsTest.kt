package com.alananasss.kittytune.data

import com.alananasss.kittytune.data.mix.MixPlaylistAnalyzer.MixTrackProfile
import com.alananasss.kittytune.data.mix.MixQueuePlanner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class PerformancePathsTest {
    @Test fun smartOrderMatchesReferenceWithTiesMissingKeysAndRepeatedSongs() {
        val random = Random(231)
        val pool = List(25) { i ->
            if (i % 3 == 0) null else MixTrackProfile(
                i.toString(), random.nextInt(70, 165), listOf("7B", "1A", "8A", null).random(random),
                if (i % 2 == 0) null else random.nextFloat()
            )
        }
        repeat(80) {
            val input = List(random.nextInt(3, 80)) { pool.random(random) }
            val rest = input.indices.drop(1).toMutableList()
            val expected = mutableListOf(0)
            while (rest.isNotEmpty()) {
                val index = rest.minBy { MixQueuePlanner.mixDistance(input[expected.last()], input[it]) }
                expected.add(index)
                rest.remove(index)
            }
            var calls = 0
            assertEquals(expected, MixQueuePlanner.greedyMixOrder(input.indices.toList()) { calls++; input[it] })
            assertEquals(input.size, calls)
        }
    }

    @Test fun unchangedQueueDoesNotHideMetadataOrOrderChanges() {
        data class Song(val id: Int, val title: String)
        val a = Song(1, "A")
        val b = Song(2, "B")
        val queue = listOf(a, b, a)
        assertTrue(sameQueueEntries(queue, queue.toList()))
        assertFalse(sameQueueEntries(queue, listOf(a, a, b)))
        assertFalse(sameQueueEntries(queue, listOf(a, b.copy(title = "Updated"), a)))
        assertFalse(sameQueueEntries(queue, listOf(a, b)))
    }

    @Test fun syncWindowMatchesTheOriginalSliceAtBothEndsAndInTheMiddle() {
        for (size in listOf(1, 499, 500, 501, 10000)) {
            val queue = (0 until size).toList()
            for (index in listOf(0, size / 2, size - 1)) {
                val start = playbackWindowStart(size, index, 500)
                val old = if (size > 500) (index - 250).coerceIn(0, size - 500) else 0
                val window = queue.subList(start, minOf(size, start + 500))
                assertEquals(queue.drop(old).take(500), window)
                assertEquals(index, window[index - start])
            }
        }
    }

    @Test fun hydrationIsBoundedOrderedAndToleratesAnUnavailableBatch() = runBlocking {
        var active = 0
        var peak = 0
        val ids = (1L..220L).toList()
        val results = fetchTrackBatches<Long>(ids + ids, { it }) { query ->
            val batch = query.split(",").map { it.toLong() }
            assertTrue(batch.size <= 50)
            active++
            peak = maxOf(peak, active)
            delay(if (batch.first() == 1L) 20L else 1L)
            active--
            if (batch.first() == 51L) error("offline")
            batch
        }
        assertEquals(3, peak)
        assertEquals(ids.filterNot { it in 51L..100L }, results.values.toList())
    }

    @Test(expected = CancellationException::class)
    fun cancelledRequestsDoNotTurnIntoEmptyResults() {
        runBlocking {
            fetchTrackBatches<Long>(listOf(1L), { it }) { throw CancellationException() }
        }
    }

    @Test fun failedFirstRequestDoesNotBlockLaterPagesAndDuplicatesAreFetchedOnce() = runBlocking {
        val requested = mutableListOf<Long>()
        val ids = (1L..500L).toList()
        val byId = fetchTrackBatches<Long>(ids + ids.reversed(), { it }) { query ->
            val batch = query.split(",").map { it.toLong() }
            requested.addAll(batch)
            if (1L in batch) error("first request failed")
            batch
        }
        assertEquals(ids, requested.sorted())
        assertEquals(ids.drop(50), byId.keys.toList())
    }
}
