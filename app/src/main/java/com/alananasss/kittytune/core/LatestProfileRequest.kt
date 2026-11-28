package com.alananasss.kittytune.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** One structured profile request; navigation cancels the previous read/network tree. */
internal class LatestProfileRequest(private val scope: CoroutineScope) {
    private var active: Job? = null
    private var activeKey: String? = null

    @Synchronized
    fun launch(key: String, force: Boolean, block: suspend CoroutineScope.() -> Unit): Job {
        active?.takeIf { it.isActive && activeKey == key && !force }?.let { return it }
        active?.cancel()
        val next = scope.launch(start = CoroutineStart.LAZY, block = block)
        activeKey = key
        active = next
        next.start()
        return next
    }
}
