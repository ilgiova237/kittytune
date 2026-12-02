package com.alananasss.kittytune.baselineprofile

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MemoryUsageMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.platform.app.InstrumentationRegistry
import android.os.SystemClock
import java.io.File
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalMetricApi::class)
class AppBenchmarks {
    @get:Rule val rule = MacrobenchmarkRule()

    private val arguments = InstrumentationRegistry.getArguments()
    private val compilation by lazy {
        when (arguments.getString("compilation")) {
            "none" -> CompilationMode.None()
            "baseline" -> CompilationMode.Partial(BaselineProfileMode.Require, warmupIterations = 0)
            else -> error("Pass -e compilation none|baseline explicitly")
        }
    }
    @Test fun coldHome() = startup(StartupMode.COLD, "HOME")
    @Test fun coldLibrary() = startup(StartupMode.COLD, "LIBRARY")
    @Test fun warmLibrary() = startup(StartupMode.WARM, "LIBRARY")

    private fun startup(mode: StartupMode, destination: String) {
        prepareFixture(destination)
        rule.measureRepeated(
            packageName = PACKAGE,
            metrics = listOf(StartupTimingMetric(), MemoryUsageMetric(MemoryUsageMetric.Mode.Last)),
            compilationMode = compilation,
            startupMode = mode,
            iterations = 5,
            setupBlock = { pressHome() }
        ) { launchMain(destination) }
    }

    @Test fun navigation() {
        prepareFixture("LIBRARY")
        rule.measureRepeated(
            packageName = PACKAGE,
            metrics = listOf(FrameTimingMetric(), MemoryUsageMetric(MemoryUsageMetric.Mode.Last)),
            compilationMode = compilation,
            iterations = 5,
            setupBlock = {
                killProcess()
                pressHome()
                launchMain("LIBRARY")
            }
        ) { libraryNavigation() }
    }

    @Test fun memoryAfterNavigation() {
        prepareFixture("LIBRARY")
        var sample = 0
        rule.measureRepeated(
            packageName = PACKAGE,
            metrics = listOf(MemoryUsageMetric(MemoryUsageMetric.Mode.Last)),
            compilationMode = compilation,
            iterations = 3,
            setupBlock = { killProcess(); pressHome() }
        ) {
            launchMain("LIBRARY")
            libraryNavigation()
            // Memory is sampled separately from startup/frame timing, after a fixed quiet period.
            SystemClock.sleep(3_000)
            val output = checkNotNull(arguments.getString("additionalTestOutputDir"))
            File(output, "pss-${sample++}.txt").writeText(
                device.executeShellCommand("dumpsys meminfo -d $PACKAGE")
            )
        }
    }
}
