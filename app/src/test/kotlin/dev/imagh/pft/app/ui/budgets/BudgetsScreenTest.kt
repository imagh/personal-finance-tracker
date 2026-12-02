package dev.imagh.pft.app.ui.budgets

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import io.kotest.matchers.shouldBe
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * [BudgetsScreen] drawn from fake state: it must not say "No budgets yet" (or list anything) before the first read
 * has finished (`loaded` false), only once the list is known to be empty; it has no add button and its rows are not
 * tappable until the form and the detail exist.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
class BudgetsScreenTest {
    @get:Rule
    val compose = HostedComposeRule()

    private fun summary(name: String) = BudgetFixtures.summary(name, verifiedRupees = 1_000)

    private fun show(state: BudgetsUiState) =
        compose.setContent {
            val snackbars = remember { SnackbarHostState() }
            PftTheme(ThemePrefs(dynamicColor = false)) {
                BudgetsScreen(state, BudgetsActions(archive = {}, unarchive = {}, delete = {}), snackbars)
            }
        }

    @Test
    fun `before the first read it says nothing about there being no budgets, and lists nothing`() {
        show(BudgetsUiState(loaded = false))
        compose.waitForIdle()

        compose.onAllNodesWithText("No budgets yet").fetchSemanticsNodes().size shouldBe 0
        compose.onNodeWithText("Budgets").assertIsDisplayed()
    }

    @Test
    fun `once read and empty it says there are no budgets`() {
        show(BudgetsUiState(loaded = true, today = BudgetFixtures.today))
        compose.waitForIdle()

        compose.onNodeWithText("No budgets yet").assertIsDisplayed()
    }

    @Test
    fun `a loaded budget is listed and there is no add button and no empty text`() {
        show(BudgetsUiState(active = listOf(summary("Groceries")), loaded = true, today = BudgetFixtures.today))
        compose.waitForIdle()

        compose.onNodeWithText("Groceries").assertIsDisplayed()
        compose.onAllNodesWithText("No budgets yet").fetchSemanticsNodes().size shouldBe 0
        compose.onAllNodesWithContentDescription("Add budget").fetchSemanticsNodes().size shouldBe 0
    }

    @Test
    fun `a state without a day draws no rows, never a row with made-up days left`() {
        show(BudgetsUiState(active = listOf(summary("Groceries")), loaded = true, today = null))
        compose.waitForIdle()

        compose.onAllNodesWithText("Groceries").fetchSemanticsNodes().size shouldBe 0
    }
}
