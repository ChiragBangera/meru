package com.chiraglabs.meru.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.util.regex.Pattern

/** The app under test: the ".bench" build the plugin installs. */
internal val targetAppId: String
    get() = InstrumentationRegistry.getArguments().getString("targetAppId")?.takeIf { it.isNotBlank() }
        ?: error("targetAppId not passed as an instrumentation argument")

private const val WAIT = 5_000L

/**
 * Finds and taps [selector], finding it again if it was redrawn in between
 * (lists redraw as their data arrives). False when it never shows.
 */
private fun UiDevice.tap(selector: BySelector, timeout: Long = WAIT): Boolean {
    repeat(3) {
        val target = wait(Until.findObject(selector), timeout) ?: return false
        try {
            target.click()
            waitForIdle()
            return true
        } catch (_: StaleObjectException) {
            waitForIdle()
        }
    }
    return false
}

/** A fresh install onboards (Onboard1-5); afterwards the app opens on Today. */
internal fun MacrobenchmarkScope.onboardIfNeeded() = device.onboardIfNeeded()

/**
 * Once onboarded, the app asks for notifications on every launch until they
 * are allowed; the dialog would sit over every screen we mean to visit.
 */
internal fun UiDevice.allowNotifications() {
    executeShellCommand("pm grant $targetAppId android.permission.POST_NOTIFICATIONS")
}

internal fun MacrobenchmarkScope.allowNotifications() = device.allowNotifications()

/** Today with its practices on screen: what "fully drawn" means for a start. */
internal fun MacrobenchmarkScope.awaitToday() {
    device.wait(Until.hasObject(By.textContains("Meditate")), WAIT)
}

/**
 * Before measuring: open the app once and get past onboarding, so every
 * measured start lands on Today.
 */
internal fun prepareApp() {
    val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    device.allowNotifications()
    device.executeShellCommand("am start -W -n $targetAppId/com.chiraglabs.meru.MainActivity")
    device.onboardIfNeeded()
    device.pressHome()
}

internal fun UiDevice.onboardIfNeeded() {
    if (!wait(Until.hasObject(By.text("Get started")), 3_000)) return
    tap(By.text("Get started"))
    wait(Until.hasObject(By.text("Pick your practices")), WAIT)
    for (name in listOf("Meditate", "Drink water", "Read", "Journal")) tap(By.textContains(name))
    tap(By.text("Continue"))
    wait(Until.hasObject(By.text("When will you do it?")), WAIT)
    repeat(6) { if (!tap(By.textStartsWith("Next: "), 1_000)) return@repeat }
    tap(By.text("Continue"))
    tap(By.text("Not now"))
    tap(By.text("Start practicing"))
    wait(Until.hasObject(By.desc("Today")), WAIT)
}

/** Opens a tab from the dock (its label is the tab's description; Tasks may add a badge). */
internal fun MacrobenchmarkScope.openTab(label: String) {
    device.tap(By.desc(Pattern.compile("^" + label + "(, \\d+ overdue)?$")))
    // The open tab shows its name (header and dock pill); wait for it, so the
    // next tap never lands on a dock that is still moving.
    device.wait(Until.hasObject(By.text(label)), WAIT)
    device.waitForIdle()
}

/** Every tab once, the way someone looks around after opening the app. */
internal fun MacrobenchmarkScope.visitTabs() {
    for (label in listOf("Habits", "Tasks", "Effort", "Calendar", "Today")) openTab(label)
}

/** A habit's page from the Habits list, then back. */
internal fun MacrobenchmarkScope.openHabitPage() {
    openTab("Habits")
    if (!device.tap(By.text("Meditate"))) return
    device.pressBack()
    device.waitForIdle()
}
