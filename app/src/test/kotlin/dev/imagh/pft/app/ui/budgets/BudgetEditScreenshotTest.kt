package dev.imagh.pft.app.ui.budgets

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.common.FieldError
import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.TagId
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * Golden screenshots of the budget form (slice D D4c) on a 393x1100dp xxhdpi screen (tall enough for the whole form)
 * with the committed default scheme (dynamic colour off): a new budget in light and dark (every create field,
 * monthly, by category over all spending), a new Fixed-dates budget (on a 1400dp screen, so its scope fields show)
 * that chooses its scope and shows a refused limit and an end before the start, an existing budget being edited (no
 * period, dates or counting mode), and the new form at 200% text on a 1500dp screen. Fake data only: the budget
 * "Groceries" and the amounts are made up.
 *
 * Record with `./gradlew :app:recordRoborazziDebug --tests '*BudgetEditScreenshotTest'`; verify runs as part of
 * `check`. A new class of its own, so recording it touches no other golden. `BudgetEditScreenTest` carries
 * correctness.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1100dp-xxhdpi")
class BudgetEditScreenshotTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val today = LocalDate.of(2026, 11, 22)

    private val create =
        BudgetEditUiState(
            loaded = true,
            today = today,
            startsOn = LocalDate.of(2026, 11, 1),
            name = FieldState("Groceries"),
            limit = FieldState("8,000"),
        )

    private val fixedDates =
        create.copy(
            name = FieldState("Wedding"),
            limit = FieldState("12.345", FieldError.InvalidAmount),
            periodType = PeriodType.CUSTOM,
            startsOn = LocalDate.of(2026, 12, 10),
            endsOn = LocalDate.of(2026, 12, 9),
            endsError = FieldError.EndsBeforeStart,
            scopeChosen = true,
            categoryIds = setOf(CategoryId("c1"), CategoryId("c2")),
            tagIds = setOf(TagId("t1")),
        )

    private val edit =
        create.copy(
            editing = true,
            limit = FieldState("8,000.00"),
            scopeChosen = true,
            categoryIds = setOf(CategoryId("c1")),
            alertAt = FieldState("90"),
        )

    private fun capture(
        name: String,
        state: BudgetEditUiState,
        fontScale: Float = 1f,
    ) {
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    Surface(Modifier.fillMaxSize().testTag("screen"), color = PftTheme.surfaces.canvas) {
                        BudgetEditScreen(state, BudgetEditActions(onChange = {}, save = {}), onBack = {})
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("screen").captureRoboImage("src/test/screenshots/$name.png")
    }

    @Test
    @Config(qualifiers = "+notnight")
    fun createLight() = capture("budget-edit-create-light", create)

    @Test
    @Config(qualifiers = "+night")
    fun createDark() = capture("budget-edit-create-dark", create)

    @Test
    @Config(qualifiers = "w393dp-h1400dp-notnight-xxhdpi")
    fun createFixedDatesLight() = capture("budget-edit-create-fixed-dates-light", fixedDates)

    @Test
    @Config(qualifiers = "+notnight")
    fun editLight() = capture("budget-edit-edit-light", edit)

    @Test
    @Config(qualifiers = "w393dp-h1500dp-notnight-xxhdpi")
    fun createLargeTextLight() = capture("budget-edit-create-large-text-light", create, fontScale = 2f)
}
