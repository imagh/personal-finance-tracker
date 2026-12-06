package dev.imagh.pft.app.ui.transactions

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import com.github.takahirom.roborazzi.captureRoboImage
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.budgets.BudgetFixtures
import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.app.ui.common.drawSheetWindow
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.app.ui.transactions.EntryFixtures.groceries
import dev.imagh.pft.app.ui.transactions.EntryFixtures.hdfc
import dev.imagh.pft.app.ui.transactions.EntryFixtures.names
import dev.imagh.pft.budget.Budget
import dev.imagh.pft.budget.BudgetCounting
import dev.imagh.pft.budget.BudgetLists
import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.transaction.TransactionType
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * Golden screenshots of the "Budgets (optional)" field of the transaction form and its picker (slice D D4g), in new
 * goldens only: the expense form with two budgets chosen (light and dark), the form after a chosen budget was
 * refused, and the picker with one budget chosen beside an archived one and one outside the date, both kept and
 * marked. The existing form goldens are unchanged because none of them has a MANUAL budget to offer. Hand-built
 * state, no database. Fake data only.
 *
 * Record with `./gradlew :app:recordRoborazziDebug --tests '*TransactionBudgetsScreenshotTest'`; verify runs as
 * part of `check`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1300dp-xxhdpi")
class TransactionBudgetsScreenshotTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val none =
        TransactionEditActions({}, { _, _ -> }, {}, TransactionPickActions({}, {}, {}, {}, {}), {})

    private fun manual(
        name: String,
        schedule: BudgetSchedule = BudgetSchedule(PeriodType.MONTHLY, LocalDate.of(2026, 11, 1)),
        archived: Boolean = false,
    ): Budget =
        BudgetFixtures.summary(name, schedule = schedule, counting = BudgetCounting.Manual, archived = archived).budget

    private val goa = manual("Goa trip")
    private val wedding = manual("Wedding", BudgetSchedule(PeriodType.NONE, LocalDate.of(2026, 10, 1)))
    private val old = manual("Old trip", archived = true)
    private val future = manual("Diwali", BudgetSchedule(PeriodType.MONTHLY, LocalDate.of(2026, 12, 1)))
    private val lists = BudgetLists(active = listOf(future, goa, wedding), archived = listOf(old))

    private val expense =
        TransactionEditUiState(
            loaded = true,
            typeOptions = listOf(TransactionType.EXPENSE, TransactionType.INCOME, TransactionType.TRANSFER),
            date = LocalDate.of(2026, 11, 15),
            names = names.copy(budgets = (lists.active + lists.archived).associate { it.meta.id to it.name }),
            amount = FieldState("486.00"),
            accountId = hdfc,
            title = FieldState("Flights"),
            categoryId = groceries,
            offeredBudgets = listOf(goa, wedding),
            budgetIds = setOf(goa.meta.id, wedding.meta.id),
        )

    private fun captureForm(
        name: String,
        state: TransactionEditUiState,
    ) {
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                Surface(Modifier.fillMaxSize().testTag("screen"), color = PftTheme.surfaces.canvas) {
                    TransactionEditScreen(state, none, onBack = {})
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("screen").captureRoboImage("src/test/screenshots/$name.png")
    }

    @Test
    @Config(qualifiers = "+notnight")
    fun formLight() = captureForm("transaction-edit-budgets-light", expense)

    @Test
    @Config(qualifiers = "+night")
    fun formDark() = captureForm("transaction-edit-budgets-dark", expense)

    // Taller than the others: the message is the last item of the form, and a 1300dp window cuts it off.
    @Test
    @Config(qualifiers = "+h1700dp-notnight")
    fun refusedLight() = captureForm("transaction-edit-budgets-refused-light", expense.copy(budgetRefused = true))

    @Test
    @Config(qualifiers = "+notnight")
    fun pickerLight() {
        var canvas = 0
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                canvas = PftTheme.surfaces.canvas.toArgb()
                BudgetPicker(
                    offered = listOf(goa, wedding),
                    lists = lists,
                    selected = setOf(goa.meta.id, old.meta.id, future.meta.id),
                    onDone = {},
                    onDismiss = {},
                )
            }
        }
        compose.waitForIdle()
        compose
            .drawSheetWindow(containing = "Choose budgets", background = canvas)
            .captureRoboImage("src/test/screenshots/transaction-budgets-picker-light.png")
    }
}
