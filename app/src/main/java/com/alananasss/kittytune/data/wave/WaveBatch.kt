package com.alananasss.kittytune.data.wave

import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

internal fun <T> List<T>.randomPair(random: Random = Random.Default): List<T> {
    if (size < 2) return toList()
    val first = random.nextInt(size)
    val second = random.nextInt(size - 1)
    return listOf(this[first], this[if (second >= first) second + 1 else second])
}

internal suspend fun <T, R> relatedPages(seeds: List<T>, fetch: suspend (T) -> List<R>): List<List<R>> =
    coroutineScope {
        seeds.map { seed ->
            async {
                try {
                    fetch(seed)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
            }
        }.awaitAll()
    }

// WaveFeedback holds its monitor while reading. Reload on preference changes, including resets.
internal class ParsedPreference<T>(private val empty: T, private val parse: (String) -> T) {
    private var raw: String? = null
    private var value = empty

    fun read(text: String?): T {
        if (text != raw) {
            value = if (text == null) empty else runCatching { parse(text) }.getOrDefault(empty)
            raw = text
        }
        return value
    }
}

internal fun <T> rankWave(
    candidates: List<T>,
    penalty: Float,
    cutoff: Float? = null,
    score: (T) -> Float,
): Pair<List<T>, List<T>> {
    val ranked = ArrayList<Pair<T, Float>>(candidates.size)
    val dropped = mutableListOf<T>()
    for (track in candidates) {
        val points = score(track)
        if (cutoff != null && points <= cutoff) dropped.add(track)
        else ranked.add(track to (points - ranked.size * penalty))
    }
    ranked.sortByDescending { it.second }
    return ranked.map { it.first } to dropped
}
