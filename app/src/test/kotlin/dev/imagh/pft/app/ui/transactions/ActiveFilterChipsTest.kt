package dev.imagh.pft.app.ui.transactions

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.transaction.TransactionType
import io.kotest.matchers.shouldBe
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The active-filter chips row (slice C C5c): one chip per filter, each a single button that says what it removes, an X
 * that removes only its own filter, and the all-clear X.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
class ActiveFilterChipsTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val groceries = ActiveChip(FilterKey.Category(CategoryId("c-groceries")), "Groceries")
    private val expense = ActiveChip(FilterKey.Type(TransactionType.EXPENSE), "Expense")
    private val hdfc = ActiveChip(FilterKey.Account(AccountId("a-hdfc")), "HDFC")

    private val removed = mutableListOf<FilterKey>()
    private var clears = 0

    private fun show(vararg chips: ActiveChip) =
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                ActiveFilterChips(chips.toList(), onRemove = { removed += it }, onClearAll = { clears++ })
            }
        }

    @Test
    fun `there is one chip button for each filter, and each says what tapping it does`() {
        show(groceries, expense, hdfc)

        listOf("Groceries", "Expense", "HDFC").forEach { name ->
            val node = compose.onAllNodesWithContentDescription("Remove filter: $name").fetchSemanticsNodes().single()
            node.config.getOrNull(SemanticsProperties.Role) shouldBe Role.Button
        }
    }

    @Test
    fun `a chip is one spoken node, so its name is not read twice`() {
        show(groceries)

        // Only the description speaks: the visible label is not a second node in the merged tree.
        compose.onAllNodesWithText("Groceries").assertCountEquals(0)
        compose.onAllNodesWithContentDescription("Remove filter: Groceries").assertCountEquals(1)
        val inTheChip =
            SemanticsMatcher("an image inside a chip") {
                it.config.getOrNull(SemanticsProperties.Role) ==
                    Role.Image
            }
        compose.onAllNodes(inTheChip).assertCountEquals(0)
    }

    @Test
    fun `the X on a chip removes only that filter`() {
        show(groceries, expense, hdfc)

        compose.onNodeWithContentDescription("Remove filter: Expense").performClick()

        removed shouldBe listOf(expense.key)
        clears shouldBe 0
    }

    @Test
    fun `the all-clear button clears everything once and removes no single filter`() {
        show(groceries, expense)

        compose.onNodeWithContentDescription("Clear all filters").performClick()

        clears shouldBe 1
        removed shouldBe emptyList()
    }

    @Test
    fun `chips and the all-clear button are at least 48dp tall`() {
        show(groceries)

        // An IconButton is drawn 40dp and its 48dp target lives outside its bounds, so read the touch bounds.
        listOf("Remove filter: Groceries", "Clear all filters").forEach { description ->
            val touch = compose.onNodeWithContentDescription(description).fetchSemanticsNode().touchBoundsInRoot
            (
                touch.height /
                    RuntimeEnvironment
                        .getApplication()
                        .resources.displayMetrics.density >= 48f
            ) shouldBe true
        }
    }

    @Test
    fun `with no chips nothing is drawn, not even the all-clear button`() {
        show()

        compose.onAllNodesWithContentDescription("Clear all filters").assertCountEquals(0)
        compose.onAllNodes(hasClickAction()).assertCountEquals(0)
    }
}
