package com.alananasss.kittytune.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

private val metadataRequests = Semaphore(3)

// Preserve input order even if later requests finish first. One failed
// batch leaves only its own placeholders intact.
internal suspend fun <T> fetchTrackBatches(
    ids: List<Long>,
    key: (T) -> Long,
    fetch: suspend (String) -> List<T>,
): Map<Long, T> = coroutineScope {
    ids.distinct().chunked(50).map { batch ->
        async {
            metadataRequests.withPermit {
                try {
                    fetch(batch.joinToString(","))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    emptyList()
                }
            }
        }
    }.awaitAll().flatten().associateBy(key)
}
