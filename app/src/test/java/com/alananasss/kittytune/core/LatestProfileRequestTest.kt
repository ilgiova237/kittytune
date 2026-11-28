package com.alananasss.kittytune.core

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class LatestProfileRequestTest {
    @Test fun sameActiveRequestIsSharedAndNavigationCancelsTheWholeOldTree() = runBlocking {
        val requests=LatestProfileRequest(this)
        val entered=CompletableDeferred<Unit>();val release=CompletableDeferred<Unit>()
        var shown=""
        val first=requests.launch("a",false){entered.complete(Unit);coroutineScope{launch{release.await();shown="old"}}}
        entered.await()
        assertSame(first,requests.launch("a",false){error("duplicate")})
        val next=requests.launch("b",false){shown="new"}
        next.join();release.complete(Unit);first.join()
        assertTrue(first.isCancelled);assertEquals("new",shown)
    }
    @Test fun explicitRefreshReplacesSameKeyAndCompletedRequestCanRunAgain() = runBlocking {
        val requests=LatestProfileRequest(this)
        val waiting=CompletableDeferred<Unit>()
        val first=requests.launch("a",false){waiting.await()}
        var count=0
        val refresh=requests.launch("a",true){count++}
        refresh.join();first.join()
        assertTrue(first.isCancelled)
        requests.launch("a",false){count++}.join();assertEquals(2,count)
    }
}
