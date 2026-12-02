package com.alananasss.kittytune.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule val rule = BaselineProfileRule()

    @Test fun startupHome() {
        prepareFixture("HOME")
        rule.collect(PACKAGE, includeInStartupProfile = true) {
            pressHome()
            launchMain("HOME")
        }
    }

    @Test fun startupLibrary() {
        prepareFixture("LIBRARY")
        rule.collect(PACKAGE, includeInStartupProfile = true) {
            pressHome()
            launchMain("LIBRARY")
        }
    }

    @Test fun navigateLibrary() {
        prepareFixture("LIBRARY")
        rule.collect(PACKAGE, includeInStartupProfile = false) {
            pressHome()
            launchMain("LIBRARY")
            libraryNavigation()
        }
    }
}
