package dev.imagh.pft.app.ui.search

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.app.ui.transactions.DayEntries
import dev.imagh.pft.app.ui.transactions.EntryFixtures.groceries
import dev.imagh.pft.app.ui.transactions.EntryFixtures.line
import dev.imagh.pft.app.ui.transactions.EntryFixtures.names
import dev.imagh.pft.app.ui.transactions.EntryFixtures.single
import dev.imagh.pft.app.ui.transactions.EntryFixtures.txn
import dev.imagh.pft.ledger.query.LedgerEntry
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

/**
 * [SearchScreen] from a hand-made state (slice C C5b): the field, what shows for an empty query, for no matches
 * and for a capped result, the day groups of rows with their taps, and Back. The flow with real data is
 * `SearchFlowTest`; pixels are `SearchScreenshotTest`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1400dp-xxhdpi")
class SearchScreenTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val today = LocalDate.of(2026, 11, 15)
    private val typed = mutableListOf<String>()
    private val opened = mutableListOf<LedgerEntry>()
    private var backs = 0

    private val novemberEntry =
        single(
            txn("n-1", amount = 25_000, title = "Notebook", occurredAt = Instant.parse("2026-11-14T06:00:00Z")),
            line("n-1", amount = 25_000, category = groceries),
        )
    private val octoberEntry =
        single(
            txn("o-1", amount = 4_000, title = "Notebook refill", occurredAt = Instant.parse("2026-10-03T06:00:00Z")),
            line("o-1", amount = 4_000, category = groceries),
        )
    private val days =
        listOf(
            DayEntries(LocalDate.of(2026, 11, 14), listOf(novemberEntry), Paise(-25_000)),
            DayEntries(LocalDate.of(2026, 10, 3), listOf(octoberEntry), Paise(-4_000)),
        )

    private fun show(
        state: SearchUiState,
        openable: Boolean = true,
    ) {
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                SearchScreen(
                    state,
                    onQueryChange = { typed += it },
                    onBack = { backs++ },
                    onOpen = if (openable) ({ opened += it }) else null,
                )
            }
        }
    }

    private fun state(
        query: String = "",
        searched: Boolean = false,
        truncated: Boolean = false,
        days: List<DayEntries> = emptyList(),
    ) = SearchUiState(today, query, days, searched, truncated, names)

    @Test
    fun `the field shows the typed text and hands every edit back exactly as typed`() {
        show(state(query = "note"))

        compose.onAllNodes(hasSetTextAction()).assertCountEquals(1)
        compose.onNodeWithText("note").assertExists()
        compose.onNode(hasSetTextAction()).performTextReplacement("  Note\" OR * ")

        typed shouldBe listOf("  Note\" OR * ")
    }

    @Test
    fun `the field is the only text input, and an empty one is named for TalkBack by its label`() {
        show(state())

        compose.onAllNodes(hasSetTextAction()).assertCountEquals(1)
        compose.onNode(hasSetTextAction() and hasText("Search transactions")).assertExists()
    }

    @Test
    fun `an empty query draws the field and nothing else, not even the no-matches message`() {
        show(state())

        compose.onAllNodesWithText("No matches").assertCountEquals(0)
        compose.onAllNodesWithText("Showing the first", substring = true).assertCountEquals(0)
        compose.onAllNodesWithContentDescription("Notebook", substring = true).assertCountEquals(0)
    }

    @Test
    fun `text typed but not yet searched says nothing about matches`() {
        show(state(query = "zomato", searched = false))

        compose.onAllNodesWithText("No matches").assertCountEquals(0)
    }

    @Test
    fun `a finished search with no rows says there are no matches`() {
        show(state(query = "zomato", searched = true))

        compose.onAllNodesWithText("No matches").assertCountEquals(1)
    }

    @Test
    fun `results are day groups across months, each row a button that opens its entry`() {
        show(state(query = "notebook", searched = true, days = days))

        compose.onAllNodesWithText("No matches").assertCountEquals(0)
        // Rows of two months, each under its own day heading, with no day total (the rows are only the matches).
        compose.onAllNodesWithContentDescription("Notebook, Groceries, HDFC, Expense, ₹250.00").assertCountEquals(1)
        compose
            .onAllNodesWithContentDescription("Notebook refill, Groceries, HDFC, Expense, ₹40.00")
            .assertCountEquals(1)
        compose.onAllNodesWithContentDescription("Net", substring = true).assertCountEquals(0)

        compose.onNodeWithContentDescription("Notebook refill, Groceries, HDFC, Expense, ₹40.00").performClick()

        opened shouldBe listOf(octoberEntry)
    }

    @Test
    fun `rows are not tappable when the screen has nowhere to open them`() {
        show(state(query = "notebook", searched = true, days = days), openable = false)

        compose.onNodeWithContentDescription("Notebook, Groceries, HDFC, Expense, ₹250.00").performClick()

        opened shouldBe emptyList()
    }

    @Test
    fun `a capped result says it shows the first 500, and an uncapped one does not`() {
        show(state(query = "notebook", searched = true, truncated = true, days = days))

        compose.onAllNodesWithText("Showing the first 500").assertCountEquals(1)
    }

    @Test
    fun `an uncapped result has no cap message`() {
        show(state(query = "notebook", searched = true, truncated = false, days = days))

        compose.onAllNodesWithText("Showing the first", substring = true).assertCountEquals(0)
    }

    @Test
    fun `Back hands control to the screen's owner`() {
        show(state())

        compose.onNodeWithContentDescription("Back").performClick()

        backs shouldBe 1
    }
}
