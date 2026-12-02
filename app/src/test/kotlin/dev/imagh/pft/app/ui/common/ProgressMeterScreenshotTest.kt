package dev.imagh.pft.app.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Golden screenshots of a budget-style `EntityRow` with its `ProgressMeter` (plan D4a): under the alert level, at it,
 * over the limit, and with an unverified (hatched) segment, each in light and dark, and the unverified row at font
 * scale 2.0. Each is one row of the real list section (the `ProgressMeterSamples` rows) on the canvas, captured by its
 * bounds, on a 393x851dp xxhdpi screen with the committed default colours (dynamic colour off). Fake data only.
 *
 * `./gradlew check` verifies against `src/test/screenshots`; deliberate visual changes are recorded with
 * `./gradlew :app:recordRoborazziDebug --tests '*ProgressMeterScreenshotTest'` and reviewed. Pixels catch visual
 * regressions; `ProgressMeterTest` carries correctness.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
class ProgressMeterScreenshotTest {
    @get:Rule
    val compose = HostedComposeRule()

    private fun capture(
        name: String,
        row: EntityRow,
        fontScale: Float = 1f,
    ) {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                PftTheme(ThemePrefs(dynamicColor = false)) { Sample(row) }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("sample").captureRoboImage("src/test/screenshots/$name.png")
    }

    @Composable
    private fun Sample(row: EntityRow) {
        Surface(Modifier.testTag("sample"), color = PftTheme.surfaces.canvas) {
            Box(Modifier.padding(vertical = PftTheme.spacing.lg)) { EntitySection(listOf(row)) }
        }
    }

    @Test
    @Config(qualifiers = "+notnight")
    fun underLight() = capture("progress-meter-under-light", MeterUnderRow)

    @Test
    @Config(qualifiers = "+night")
    fun underDark() = capture("progress-meter-under-dark", MeterUnderRow)

    @Test
    @Config(qualifiers = "+notnight")
    fun atThresholdLight() = capture("progress-meter-at-threshold-light", MeterAtThresholdRow)

    @Test
    @Config(qualifiers = "+night")
    fun atThresholdDark() = capture("progress-meter-at-threshold-dark", MeterAtThresholdRow)

    @Test
    @Config(qualifiers = "+notnight")
    fun overLight() = capture("progress-meter-over-light", MeterOverRow)

    @Test
    @Config(qualifiers = "+night")
    fun overDark() = capture("progress-meter-over-dark", MeterOverRow)

    @Test
    @Config(qualifiers = "+notnight")
    fun withUnverifiedLight() = capture("progress-meter-unverified-light", MeterUnverifiedRow)

    @Test
    @Config(qualifiers = "+night")
    fun withUnverifiedDark() = capture("progress-meter-unverified-dark", MeterUnverifiedRow)

    @Test
    @Config(qualifiers = "+notnight")
    fun withUnverifiedLightFont200() = capture("progress-meter-unverified-light-2x", MeterUnverifiedRow, fontScale = 2f)
}
