package com.alananasss.kittytune.baselineprofile

import android.content.ComponentName
import android.content.Intent
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until

internal const val PACKAGE = "com.alananasss.kittytune.benchmark"
private const val TIMEOUT_MS = 30_000L

internal fun UiDevice.requireObject(selector: BySelector) =
    checkNotNull(wait(Until.findObject(selector), TIMEOUT_MS)) {
        "Missing UI node: $selector; current package: $currentPackageName"
    }

internal fun prepareFixture(destination: String) {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val device = UiDevice.getInstance(instrumentation)
    // Only the disposable benchmark package is cleared; the regular app is never targeted.
    check(device.executeShellCommand("pm clear $PACKAGE").trim() == "Success")
    instrumentation.context.startActivity(Intent().apply {
        component = ComponentName(PACKAGE, "com.alananasss.kittytune.benchmark.FixtureActivity")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        putExtra("destination", destination)
    })
    device.requireObject(By.desc("fixture-ready"))
    device.executeShellCommand("am force-stop $PACKAGE")
    device.pressHome()
}

internal fun MacrobenchmarkScope.launchMain(destination: String) {
    startActivityAndWait(Intent().apply {
        component = ComponentName(PACKAGE, "com.alananasss.kittytune.MainActivity")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    })
    device.requireObject(By.desc("Library"))
    if (destination == "LIBRARY") device.requireObject(By.text("Profile playlist 01"))
    device.waitForIdle(1_000)
}

internal fun MacrobenchmarkScope.libraryNavigation() {
    device.requireObject(By.text("Profile playlist 01")).click()
    device.requireObject(By.text("Profile track 01"))
    device.waitForIdle(1_000)
    device.pressBack()
    device.requireObject(By.text("Profile playlist 01"))
    device.requireObject(By.desc("Home")).click()
    check(device.wait(Until.gone(By.text("Profile playlist 01")), TIMEOUT_MS))
    device.waitForIdle(1_000)
    device.requireObject(By.desc("Library")).click()
    device.requireObject(By.text("Profile playlist 01"))
    val x = device.displayWidth / 2
    repeat(2) {
        device.swipe(x, device.displayHeight * 3 / 4, x, device.displayHeight / 3, 24)
        device.waitForIdle(1_000)
    }
}
