package dev.imagh.pft.app.ui.transactions

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.app.ui.transactions.EntryFixtures.single
import dev.imagh.pft.app.ui.transactions.EntryFixtures.txn
import dev.imagh.pft.ledger.query.MonthSpan
import dev.imagh.pft.ledger.query.TransactionSort
import dev.imagh.pft.ledger.query.TransactionSort.Key
import dev.imagh.pft.money.Paise
import io.kotest.matchers.shouldBe
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

/**
 * The Transactions screen's sort controls from a hand-made state (slice C C5d): "Sort" in the overflow menu beside
 * "Filters", the sheet it opens, and the list drawn flat (no day headers) for a sort that does not group by day. How
 * the rows are ordered is core's, and `TransactionsViewModelSortTest` and `TransactionsFilterFlowTest` cover it on real
 * rows.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h2400dp-xxhdpi")
class TransactionsSortScreenTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val november = YearMonth.of(2026, 11)
    private val applied = mutableListOf<TransactionSort>()
    private val yesterday = Instant.parse("2026-11-14T06:00:00Z")
    private val entry = single(txn(title = "Big Basket", occurredAt = yesterday))

    private fun show(
        sort: TransactionSort = TransactionSort.DEFAULT,
        withSort: Boolean = true,
        withFilters: Boolean = true,
        flat: Boolean = false,
        empty: Boolean = false,
    ) {
        val day = DayEntries(LocalDate.of(2026, 11, 14), listOf(entry), Paise.ZERO)
        val state =
            TransactionsUiState(
                month = november,
                span = MonthSpan(YearMonth.of(2026, 9), november),
                today = LocalDate.of(2026, 11, 15),
                days = if (empty || flat) emptyList() else listOf(day),
                flat = if (empty || !flat) emptyList() else listOf(entry),
                names = EntryFixtures.names,
                loaded = true,
                sort = sort,
            )
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                TransactionsScreen(
                    state,
                    onSelectMonth = {},
                    onPreviousMonth = {},
                    onNextMonth = {},
                    filters = if (withFilters) FilterActions({}, {}, {}) else null,
                    onSort = if (withSort) ({ applied += it }) else null,
                )
            }
        }
    }

    private fun openSort() {
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Sort").performClick()
        compose.waitForIdle()
    }

    @Test
    fun `the overflow menu holds Filters and Sort`() {
        show()

        compose.onNodeWithContentDescription("More options").performClick()

        compose.onAllNodesWithText("Filters").assertCountEquals(1)
        compose.onAllNodesWithText("Sort").assertCountEquals(1)
    }

    @Test
    fun `a screen that can sort but not filter has a menu with Sort alone`() {
        show(withFilters = false)

        compose.onNodeWithContentDescription("More options").performClick()

        compose.onAllNodesWithText("Sort").assertCountEquals(1)
        compose.onAllNodesWithText("Filters").assertCountEquals(0)
    }

    @Test
    fun `a screen that can filter but not sort has no Sort item`() {
        show(withSort = false)

        compose.onNodeWithContentDescription("More options").performClick()

        compose.onAllNodesWithText("Filters").assertCountEquals(1)
        compose.onAllNodesWithText("Sort").assertCountEquals(0)
    }

    @Test
    fun `a screen with nowhere to sort or filter draws no overflow button`() {
        show(withSort = false, withFilters = false)

        compose.onAllNodesWithContentDescription("More options").assertCountEquals(0)
    }

    @Test
    fun `Sort closes the menu and opens the sheet on the current sort`() {
        show(TransactionSort(Key.TITLE, descending = false))

        openSort()

        compose
            .onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Heading, Unit) and hasText("Sort"))
            .assertCountEquals(1)
        compose.onAllNodesWithText("Sort").assertCountEquals(1)
        compose.onNodeWithText("Title").assertIsSelected()
        compose.onNodeWithText("Ascending").assertIsSelected()
    }

    @Test
    fun `Apply hands the draft to the owner and closes the sheet`() {
        show()
        openSort()

        compose.onNodeWithText("Amount").performClick()
        compose.onNodeWithText("Apply").performClick()
        compose.waitForIdle()

        applied shouldBe listOf(TransactionSort(Key.AMOUNT, descending = true))
        compose.onAllNodesWithText("Apply").assertCountEquals(0)
    }

    @Test
    fun `a day-grouped list shows its day header`() {
        show()

        compose.onAllNodesWithText("Yesterday").assertCountEquals(1)
        compose.onAllNodesWithContentDescription("Big Basket", substring = true).assertCountEquals(1)
    }

    @Test
    fun `a flat list shows its rows with no day header`() {
        show(TransactionSort(Key.AMOUNT), flat = true)

        compose.onAllNodesWithText("Yesterday").assertCountEquals(0)
        compose.onAllNodesWithContentDescription("Big Basket", substring = true).assertCountEquals(1)
        compose.onAllNodesWithText("No transactions this month").assertCountEquals(0)
    }

    @Test
    fun `an empty month under a flat sort still says there are no transactions`() {
        show(TransactionSort(Key.AMOUNT), flat = true, empty = true)

        compose.onAllNodesWithText("No transactions this month").assertCountEquals(1)
    }
}
