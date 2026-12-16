package com.alananasss.kittytune.data

import kotlinx.coroutines.*
import org.junit.Test
import org.junit.Assert.*
import kotlin.system.measureNanoTime
import java.io.File
import java.io.FileOutputStream

class MaintenanceBenchTest {
    @Test fun compare() = runBlocking {
        val ids = (1..80).toList()
        val tmp = File.createTempFile("journal", ".bin")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val worker = LikeJournalQueue(scope)
        val bytes = ByteArray(256)
        try {
            for (round in -2..6) for (order in 0..1) {
                val after = (round + order) % 2 == 0
                val count = java.util.concurrent.atomic.AtomicInteger()
                val metadata = measureNanoTime {
                    if (after) ids.forEachMaintenanceItem {
                        if (it % 4 != 0) { delay(5); count.incrementAndGet() }
                    } else ids.forEach { delay(5); count.incrementAndGet() }
                }
                assertEquals(if (after) 60 else 80, count.get())
                val done = CompletableDeferred<Unit>()
                var submit = 0L
                val total = measureNanoTime {
                    FileOutputStream(tmp).use { output ->
                        val write = { output.write(bytes); output.fd.sync() }
                        submit = measureNanoTime {
                            repeat(12) { if (after) worker.enqueue(write) else write() }
                        }
                        if (after) {
                            worker.enqueue { done.complete(Unit) }
                            withTimeout(30000) { done.await() }
                        }
                    }
                }
                assertEquals(12L * bytes.size,tmp.length())
                println("MAINT_RESULT,$round,$after,$metadata,$submit,$total")
            }
        } finally {
            scope.cancel()
            tmp.delete()
        }
    }
}
