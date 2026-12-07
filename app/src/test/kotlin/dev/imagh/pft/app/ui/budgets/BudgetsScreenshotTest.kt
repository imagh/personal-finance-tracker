package dev.imagh.pft.app.ui.budgets

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.budget.BudgetCounting
import dev.imagh.pft.budget.period.BudgetPeriod
import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * Golden screenshots of the Budgets list (slice D D4b) on a 393x851dp xxhdpi screen with the committed default scheme
 * (dynamic colour off): an alert-reached budget with unverified spending (the pill, the hatched segment and its
 * words), an over budget, a budget under its alert level, and a manual budget with no end. A collapsed Archived
 * section sits under the list (below the fold on this screen). The large-text golden shows the 200% layout. Fake data
 * only; no tab bar (the host draws that).
 *
 * Record with `./gradlew :app:recordRoborazziDebug --tests '*BudgetsScreenshotTest'`; verify runs as part of `check`.
 * A new class of its own, so recording it touches no other golden.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
class BudgetsScreenshotTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val state =
        BudgetsUiState(
            active =
                listOf(
                    BudgetFixtures.summary("Groceries", verifiedRupees = 5_700, unverifiedRupees = 800),
                    BudgetFixtures.summary("Eating out", limitRupees = 3_000, verifiedRupees = 4_200),
                    BudgetFixtures.summary("Bills", limitRupees = 5_000, verifiedRupees = 1_500),
                    BudgetFixtures.summary(
                        "Goa trip",
                        limitRupees = 40_000,
                        verifiedRupees = 9_000,
                        schedule = BudgetSchedule(PeriodType.NONE, LocalDate.of(2026, 10, 5)),
                        period = BudgetPeriod(LocalDate.of(2026, 10, 5), null),
                        counting = BudgetCounting.Manual,
                    ),
                ),
            archived = listOf(BudgetFixtures.summary("Old festival", archived = true, verifiedRupees = 2_000)),
            today = BudgetFixtures.today,
            loaded = true,
        )

    private fun capture(
        name: String,
        fontScale: Float = 1f,
    ) {
        compose.setContent {
            val snackbars = remember { SnackbarHostState() }
            PftTheme(ThemePrefs(dynamicColor = false)) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    Surface(Modifier.fillMaxSize().testTag("screen"), color = PftTheme.surfaces.canvas) {
                        BudgetsScreen(state, BudgetsActions(archive = {}, unarchive = {}, delete = {}), snackbars)
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("screen").captureRoboImage("src/test/screenshots/$name.png")
    }

    @Test
    @Config(qualifiers = "+notnight")
    fun budgetsListLight() = capture("budgets-list-light")

    @Test
    @Config(qualifiers = "+night")
    fun budgetsListDark() = capture("budgets-list-dark")

    @Test
    @Config(qualifiers = "+notnight")
    fun budgetsListLargeTextLight() = capture("budgets-list-large-text-light", fontScale = 2f)
}
