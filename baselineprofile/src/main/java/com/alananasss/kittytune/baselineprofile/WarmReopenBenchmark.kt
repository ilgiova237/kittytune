package com.alananasss.kittytune.baselineprofile

import android.os.SystemClock
import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Rule
import org.junit.Test

/** A prepared-graphics reopening scenario, separate from ordinary warm startup. */
class WarmReopenBenchmark {
    @get:Rule val rule = MacrobenchmarkRule()

    @Test fun preparedLibraryReopen() {
        val args = InstrumentationRegistry.getArguments()
        val compilation = when (args.getString("compilation")) {
            "none" -> CompilationMode.None()
            "baseline" -> CompilationMode.Partial(BaselineProfileMode.Require, warmupIterations = 0)
            else -> error("Pass compilation none|baseline")
        }
        val output = File(checkNotNull(args.getString("additionalTestOutputDir"))).apply { mkdirs() }
        val preparation = File(output, "preparation.csv")
        preparation.writeText("iteration,rehearsal,elapsedMs,pid\n")
        prepareFixture("LIBRARY")
        var preparedPid = ""
        rule.measureRepeated(
            packageName = PACKAGE,
            metrics = listOf(StartupTimingMetric()),
            compilationMode = compilation,
            startupMode = StartupMode.WARM,
            iterations = 5,
            setupBlock = {
                // Identical count, destination, lifecycle and settle time for every condition.
                // No selective retries or removal of slow measured launches.
                repeat(3) { rehearsal ->
                    val start = SystemClock.elapsedRealtime()
                    launchMain("LIBRARY")
                    SystemClock.sleep(1_500)
                    preparedPid = device.executeShellCommand("pidof $PACKAGE").trim()
                    check(preparedPid.isNotEmpty())
                    preparation.appendText("$iteration,$rehearsal,${SystemClock.elapsedRealtime() - start},$preparedPid\n")
                    pressHome()
                }
            }
        ) {
            launchMain("LIBRARY")
            check(device.executeShellCommand("pidof $PACKAGE").trim() == preparedPid) {
                "Process restarted: this is not a prepared warm reopening"
            }
        }
    }
}
