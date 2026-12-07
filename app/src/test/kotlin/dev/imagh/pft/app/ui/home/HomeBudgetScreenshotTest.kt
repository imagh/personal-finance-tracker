package dev.imagh.pft.app.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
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
 * Golden screenshots of Home's budget pages (plan D4f, BD17) in light and dark, on a 393x851dp xxhdpi screen with the
 * committed default scheme (dynamic colour off, so the goldens are deterministic): `BudgetHomeCard` in two halves per
 * mode (under its alert level and at it; over its limit and one with no end and some unverified spend, so each
 * golden stays under the large-file limit) and the `HomeCardPager` on "This month" with its dots. Each shows the same
 * `*Samples` composables as the preview and the debug catalogue, on the canvas. Fake data only. A class of its
 * own, so recording it never rewrites an older golden.
 *
 * Record with `./gradlew :app:recordRoborazziDebug --tests '*HomeBudgetScreenshotTest'`; verify runs as part of
 * `check`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
class HomeBudgetScreenshotTest {
    @get:Rule
    val compose = HostedComposeRule()

    private fun capture(
        name: String,
        sample: @Composable () -> Unit,
    ) {
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                Surface(Modifier.testTag("sample"), color = PftTheme.surfaces.canvas) {
                    Box(Modifier.padding(vertical = PftTheme.spacing.xl)) { sample() }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("sample").captureRoboImage("src/test/screenshots/$name.png")
    }

    @Test
    @Config(qualifiers = "+notnight")
    fun budgetPagesUnderLight() = capture("budget-home-card-under-light") { BudgetHomeCardUnderSamples() }

    @Test
    @Config(qualifiers = "+night")
    fun budgetPagesUnderDark() = capture("budget-home-card-under-dark") { BudgetHomeCardUnderSamples() }

    @Test
    @Config(qualifiers = "+notnight")
    fun budgetPagesOverLight() = capture("budget-home-card-over-light") { BudgetHomeCardOverSamples() }

    @Test
    @Config(qualifiers = "+night")
    fun budgetPagesOverDark() = capture("budget-home-card-over-dark") { BudgetHomeCardOverSamples() }

    @Test
    @Config(qualifiers = "+notnight")
    fun cardPagerLight() = capture("home-card-pager-light") { HomeCardPagerSamples() }

    @Test
    @Config(qualifiers = "+night")
    fun cardPagerDark() = capture("home-card-pager-dark") { HomeCardPagerSamples() }
}
