package com.chiraglabs.meru.baselineprofile

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.TraceSectionMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Cold start and first tab visits, without and with the Baseline Profile.
 *
 * `ANDROID_SERIAL=emulator-5554 ./gradlew :baselineprofile:connectedBenchmarkReleaseAndroidTest`
 */
@RunWith(AndroidJUnit4::class)
class StartupBenchmarks {

    @get:Rule
    val rule = MacrobenchmarkRule()

    @Before
    fun setUp() = prepareApp()

    @Test
    fun startupNoCompilation() = startup(CompilationMode.None())

    @Test
    fun startupBaselineProfile() = startup(CompilationMode.Partial(BaselineProfileMode.Require))

    @Test
    fun tabsNoCompilation() = tabs(CompilationMode.None())

    @Test
    fun tabsBaselineProfile() = tabs(CompilationMode.Partial(BaselineProfileMode.Require))

    private fun startup(mode: CompilationMode) = rule.measureRepeated(
        packageName = targetAppId,
        metrics = listOf(StartupTimingMetric()),
        compilationMode = mode,
        startupMode = StartupMode.COLD,
        iterations = 10,
        setupBlock = { pressHome() },
    ) {
        startActivityAndWait()
        awaitToday()
    }

    // A fresh process each time, so every tab is a first visit (the slow
    // one): killed and opened in setup, measured while visiting the tabs.
    // Frame times on an emulator are mostly software rendering, so the UI
    // thread's own work (frames, recomposition) is summed separately.
    @OptIn(ExperimentalMetricApi::class)
    private fun tabs(mode: CompilationMode) = rule.measureRepeated(
        packageName = targetAppId,
        metrics = listOf(
            FrameTimingMetric(),
            TraceSectionMetric("Choreographer#doFrame%", TraceSectionMetric.Mode.Sum, label = "uiThreadFrames"),
            TraceSectionMetric("Recomposer:recompose", TraceSectionMetric.Mode.Sum, label = "recompose"),
        ),
        compilationMode = mode,
        iterations = 5,
        setupBlock = {
            killProcess()
            startActivityAndWait()
            awaitToday()
        },
    ) {
        visitTabs()
    }
}
