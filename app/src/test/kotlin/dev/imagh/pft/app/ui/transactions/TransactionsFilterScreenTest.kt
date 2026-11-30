package dev.imagh.pft.app.ui.transactions

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.query.MonthSpan
import dev.imagh.pft.ledger.transaction.TransactionType
import io.kotest.matchers.shouldBe
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.YearMonth

/**
 * The Transactions screen's filter controls from a hand-made state (slice C C5c): the overflow menu with Filters (Sort
 * is `TransactionsSortScreenTest`), the sheet it opens, the chips row, and the empty text for a filtered month. What a
 * filter does to real rows is `TransactionsViewModelFilterTest` and `TransactionsFilterFlowTest`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h2400dp-xxhdpi")
class TransactionsFilterScreenTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val november = YearMonth.of(2026, 11)
    private val applied = mutableListOf<FilterState>()
    private val removed = mutableListOf<FilterKey>()
    private var clears = 0

    private fun show(
        filter: FilterState = FilterState(),
        loaded: Boolean = true,
        withFilters: Boolean = true,
        searchable: Boolean = false,
    ) {
        val state =
            TransactionsUiState(
                month = november,
                span = MonthSpan(YearMonth.of(2026, 9), november),
                today = LocalDate.of(2026, 11, 15),
                names = EntryFixtures.names,
                loaded = loaded,
                filter = filter,
                amountCeilingRupees = 1_000,
            )
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                TransactionsScreen(
                    state,
                    onSelectMonth = {},
                    onPreviousMonth = {},
                    onNextMonth = {},
                    onSearch = if (searchable) ({}) else null,
                    filters =
                        if (withFilters) {
                            FilterActions(
                                onApply = { applied += it },
                                onRemove = { removed += it },
                                onClear = { clears++ },
                            )
                        } else {
                            null
                        },
                )
            }
        }
    }

    private fun openFilters() {
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Filters").performClick()
        compose.waitForIdle()
    }

    private val sheetTitle = SemanticsMatcher.expectValue(SemanticsProperties.Heading, Unit) and hasText("Filters")

    // --- The overflow menu

    @Test
    fun `a screen that can filter but not sort has an overflow button whose menu holds Filters alone`() {
        show()

        compose.onNodeWithContentDescription("More options").performClick()

        compose.onAllNodesWithText("Filters").assertCountEquals(1)
        compose.onAllNodesWithText("Sort").assertCountEquals(0)
    }

    @Test
    fun `a screen with nowhere to filter draws no overflow button`() {
        show(withFilters = false)

        compose.onAllNodesWithContentDescription("More options").assertCountEquals(0)
    }

    @Test
    fun `a screen that can search but not filter has a Search button and no overflow button`() {
        show(withFilters = false, searchable = true)

        compose.onAllNodesWithContentDescription("Search").assertCountEquals(1)
        compose.onAllNodesWithContentDescription("More options").assertCountEquals(0)
    }

    @Test
    fun `Filters closes the menu and opens the sheet`() {
        show()

        openFilters()

        compose.onAllNodes(sheetTitle).assertCountEquals(1)
        compose.onAllNodesWithText("Apply").assertCountEquals(1)
        // The menu item is gone: the only "Filters" text left is the sheet's heading.
        compose.onAllNodesWithText("Filters").assertCountEquals(1)
    }

    @Test
    fun `the sheet opens on the filter that is active and Apply hands its draft to the owner`() {
        show(FilterState(types = setOf(TransactionType.INCOME)))
        openFilters()

        compose.onNodeWithText("Expense").performClick()
        compose.onNodeWithText("Apply").performClick()
        compose.waitForIdle()

        applied shouldBe listOf(FilterState(types = setOf(TransactionType.INCOME, TransactionType.EXPENSE)))
        compose.onAllNodesWithText("Apply").assertCountEquals(0)
    }

    // --- The chips row

    @Test
    fun `no filter, no chips row`() {
        show()

        compose.onAllNodesWithContentDescription("Clear all filters").assertCountEquals(0)
    }

    @Test
    fun `each active filter is a chip, named from the names the rows use`() {
        show(FilterState(categoryIds = setOf(EntryFixtures.groceries), accountIds = setOf(EntryFixtures.hdfc)))

        compose.onAllNodesWithContentDescription("Remove filter: Groceries").assertCountEquals(1)
        compose.onAllNodesWithContentDescription("Remove filter: HDFC").assertCountEquals(1)
        compose.onAllNodesWithContentDescription("Clear all filters").assertCountEquals(1)
    }

    @Test
    fun `a chip removes only its own filter, and the all-clear X clears everything`() {
        show(FilterState(categoryIds = setOf(EntryFixtures.groceries), accountIds = setOf(EntryFixtures.hdfc)))

        compose.onNodeWithContentDescription("Remove filter: HDFC").performClick()
        removed shouldBe listOf(FilterKey.Account(EntryFixtures.hdfc))
        clears shouldBe 0

        compose.onNodeWithContentDescription("Clear all filters").performClick()
        clears shouldBe 1
    }

    @Test
    fun `chips show while the month loads, so a removed filter's chip is gone at once`() {
        show(FilterState(types = setOf(TransactionType.EXPENSE)), loaded = false)

        compose.onAllNodesWithContentDescription("Remove filter: Expense").assertCountEquals(1)
        compose.onAllNodesWithText("No transactions match these filters").assertCountEquals(0)
    }

    // --- The empty month

    @Test
    fun `a filtered month with no match says so, and an unfiltered one keeps its own words`() {
        show(FilterState(types = setOf(TransactionType.EXPENSE)))

        compose.onAllNodesWithText("No transactions match these filters").assertCountEquals(1)
        compose.onAllNodesWithText("No transactions this month").assertCountEquals(0)
    }

    @Test
    fun `an unfiltered empty month still says there are no transactions this month`() {
        show()

        compose.onAllNodesWithText("No transactions this month").assertCountEquals(1)
        compose.onAllNodesWithText("No transactions match these filters").assertCountEquals(0)
    }
}
