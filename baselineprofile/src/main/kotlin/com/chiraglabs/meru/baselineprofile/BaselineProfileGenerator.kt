package com.chiraglabs.meru.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Writes the app's Baseline Profile: the code a cold start and the first visit
 * to each tab run, compiled ahead of time on install instead of interpreted.
 *
 * `ANDROID_SERIAL=emulator-5554 ./gradlew :app:generateReleaseBaselineProfile`
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    /** Cold start to Today: also the startup profile that orders the primary dex. */
    @Test
    fun startup() = rule.collect(packageName = targetAppId, includeInStartupProfile = true) {
        allowNotifications()
        pressHome()
        startActivityAndWait()
        onboardIfNeeded()
        awaitToday()
    }

    /** A fresh install's first minutes: onboarding through to Today, every time from cleared data. */
    @Test
    fun onboarding() = rule.collect(packageName = targetAppId, maxIterations = 6, stableIterations = 2) {
        device.executeShellCommand("pm clear $targetAppId")
        // Clearing data also clears profileinstaller's skip file; without it the
        // app copies its shipped profile into the one being recorded.
        device.executeShellCommand(
            "am broadcast -a androidx.profileinstaller.action.SKIP_FILE --es EXTRA_SKIP_FILE_OPERATION WRITE_SKIP_FILE " +
                "$targetAppId/androidx.profileinstaller.ProfileInstallReceiver",
        )
        allowNotifications()
        pressHome()
        startActivityAndWait()
        onboardIfNeeded()
        awaitToday()
    }

    /** First visit to every tab and a habit's page. */
    @Test
    fun journeys() = rule.collect(packageName = targetAppId) {
        allowNotifications()
        pressHome()
        startActivityAndWait()
        onboardIfNeeded()
        awaitToday()
        visitTabs()
        openHabitPage()
    }
}
