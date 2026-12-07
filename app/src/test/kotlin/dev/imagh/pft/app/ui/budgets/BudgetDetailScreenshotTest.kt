package dev.imagh.pft.app.ui.budgets

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import com.github.takahirom.roborazzi.captureRoboImage
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.budget.BudgetCounting
import dev.imagh.pft.budget.BudgetScope
import dev.imagh.pft.budget.PeriodProgress
import dev.imagh.pft.budget.period.BudgetPeriod
import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.ids.CategoryId
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * Golden screenshots of the budget detail (slice D D4d) on a 393x851dp xxhdpi screen with the committed default scheme
 * (dynamic colour off), light and dark: a budget **under** its alert level, one **at** its alert level with unverified
 * spending (the pill, the hatched segment and its words), one **over** its limit, a **past** period (the stepper's
 * next chevron enabled) and a budget with **no end** (no stepper, no past periods, no daily pace). Fake data only; the
 * tab bar is not drawn (the detail is not a tab root).
 *
 * Record with `./gradlew :app:recordRoborazziDebug --tests '*BudgetDetailScreenshotTest'`; verify runs as part of
 * `check`. A new class of its own, so recording it touches no other golden.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
class BudgetDetailScreenshotTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val groceriesScope = BudgetCounting.Auto(BudgetScope(setOf(CategoryId("c-groceries"))))
    private val covers = listOf(ScopeName("Groceries", deleted = false))

    private val october = BudgetPeriod(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31))

    private fun past(
        spentRupees: Long,
        period: BudgetPeriod,
    ) = PeriodProgress(
        BudgetFixtures.summary("Groceries", verifiedRupees = spentRupees, period = period).progress,
    )

    private val under =
        BudgetDetailFixtures.state(
            BudgetFixtures.summary("Groceries", verifiedRupees = 3_000, counting = groceriesScope, paceRupees = 555),
            canPrevious = true,
            entries =
                listOf(
                    BudgetDetailFixtures.entry("t-1", 2_000, title = "Big Basket"),
                    BudgetDetailFixtures.entry("t-2", 1_000, title = "Milk and eggs"),
                ),
            past =
                listOf(
                    past(7_000, october),
                    past(8_400, BudgetPeriod(LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 30))),
                ),
            covers = covers,
        )

    private val atThreshold =
        BudgetDetailFixtures.state(
            BudgetFixtures.summary(
                "Groceries",
                verifiedRupees = 5_940,
                unverifiedRupees = 560,
                counting = groceriesScope,
                paceRupees = 166,
            ),
            canPrevious = true,
            entries =
                listOf(
                    BudgetDetailFixtures.entry("t-1", 5_000, title = "Big Basket"),
                    BudgetDetailFixtures.entry("t-2", 2_000, countedRupees = 1_500, title = "Mart"),
                ),
            past = listOf(past(7_000, october)),
            covers = covers,
        )

    private val over =
        BudgetDetailFixtures.state(
            BudgetFixtures.summary("Eating out", limitRupees = 3_000, verifiedRupees = 4_200),
            canPrevious = true,
            entries = listOf(BudgetDetailFixtures.entry("t-1", 4_200, title = "Party")),
            pinned = true,
        )

    private val pastPeriod =
        BudgetDetailFixtures.state(
            BudgetFixtures.summary("Groceries", verifiedRupees = 7_000, counting = groceriesScope, period = october),
            canPrevious = true,
            canNext = true,
            entries = listOf(BudgetDetailFixtures.entry("t-1", 7_000, title = "Monthly shop")),
            past = listOf(past(8_400, BudgetPeriod(LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 30)))),
            covers = covers,
        )

    private val noEnd =
        BudgetDetailFixtures.state(
            BudgetFixtures.summary(
                "Goa trip",
                limitRupees = 40_000,
                verifiedRupees = 9_000,
                schedule = BudgetSchedule(PeriodType.NONE, LocalDate.of(2026, 10, 5)),
                period = BudgetPeriod(LocalDate.of(2026, 10, 5), null),
                counting = BudgetCounting.Manual,
            ),
            entries =
                listOf(
                    BudgetDetailFixtures.entry("t-1", 6_000, title = "Flights"),
                    BudgetDetailFixtures.entry("t-2", 3_000, title = "Hotel"),
                ),
        )

    private fun capture(
        name: String,
        state: BudgetDetailUiState,
    ) {
        compose.setContent {
            val snackbars = remember { SnackbarHostState() }
            val actions =
                BudgetDetailActions(
                    onBack = {},
                    onStep = {},
                    onArchive = {},
                    onUnarchive = {},
                    onShowOnHome = {},
                    onEdit = {},
                    onOpenTransaction = {},
                )
            PftTheme(ThemePrefs(dynamicColor = false)) {
                Surface(Modifier.fillMaxSize().testTag("screen"), color = PftTheme.surfaces.canvas) {
                    BudgetDetailScreen(state, actions, snackbars)
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("screen").captureRoboImage("src/test/screenshots/$name.png")
    }

    @Test
    @Config(qualifiers = "+notnight")
    fun underLight() = capture("budget-detail-under-light", under)

    @Test
    @Config(qualifiers = "+night")
    fun underDark() = capture("budget-detail-under-dark", under)

    @Test
    @Config(qualifiers = "+notnight")
    fun atThresholdLight() = capture("budget-detail-threshold-light", atThreshold)

    @Test
    @Config(qualifiers = "+night")
    fun atThresholdDark() = capture("budget-detail-threshold-dark", atThreshold)

    @Test
    @Config(qualifiers = "+notnight")
    fun overLight() = capture("budget-detail-over-light", over)

    @Test
    @Config(qualifiers = "+night")
    fun overDark() = capture("budget-detail-over-dark", over)

    @Test
    @Config(qualifiers = "+notnight")
    fun pastPeriodLight() = capture("budget-detail-past-period-light", pastPeriod)

    @Test
    @Config(qualifiers = "+night")
    fun pastPeriodDark() = capture("budget-detail-past-period-dark", pastPeriod)

    @Test
    @Config(qualifiers = "+notnight")
    fun noEndLight() = capture("budget-detail-no-end-light", noEnd)

    @Test
    @Config(qualifiers = "+night")
    fun noEndDark() = capture("budget-detail-no-end-dark", noEnd)
}
