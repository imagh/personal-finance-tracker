package dev.imagh.pft.app.ui.search

import android.os.Looper
import dev.imagh.pft.app.data.QueryWorld
import dev.imagh.pft.app.data.QueryWorld.Companion.ist
import dev.imagh.pft.app.data.QueryWorld.Companion.rs
import dev.imagh.pft.app.log.SafeLog
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.closeWhenIdle
import dev.imagh.pft.app.ui.transactions.NameLookups
import dev.imagh.pft.app.ui.transactions.TransactionUndo
import dev.imagh.pft.app.ui.transactions.UndoNotice
import dev.imagh.pft.ledger.query.LedgerEntry
import dev.imagh.pft.ledger.query.SearchPage
import dev.imagh.pft.ledger.query.TransactionFilter
import dev.imagh.pft.ledger.query.TransactionQueries
import dev.imagh.pft.ledger.query.TransactionSort
import dev.imagh.pft.ledger.validation.LedgerLimits
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * [SearchViewModel] over real in-memory Room through the production reads (slice C C5b): the 300 ms wait after the
 * last keystroke (driven on Robolectric's virtual main-looper clock, no sleeping), that an empty query shows nothing,
 * that the text is capped before it reaches core, the cap on results, a fresh read on resume and the Undo of a delete.
 * "Now" is 2026-11-15 10:00 in `Asia/Kolkata`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SearchViewModelTest {
    private val database = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val world = QueryWorld(kit)
    private val now = Clock.fixed(ist(2026, 11, 15, 10), RoomTestKit.ZONE)
    private val queries = CountingQueries(kit.transactionQueries)

    // closeWhenIdle, not close(): a debounced/resumed search runs on viewModelScope and reads through
    // runner.inTransaction, so a plain close() can tear the database down with that read still in flight
    // (its coroutine then throws "no current transaction", leaking into the next test's fork, digest 2026-11-28).
    @After
    fun closeDatabase() = database.closeWhenIdle()

    private fun <T> blocking(block: suspend () -> T): T = runBlocking { block() }

    private fun viewModel(): SearchViewModel =
        SearchViewModel(
            queries,
            { NameLookups.read(kit.accounts, kit.categories, kit.tags) },
            TransactionUndo(kit.transactions),
        ) { now }

    private fun SearchViewModel.await(condition: (SearchUiState) -> Boolean) = awaitMain { condition(state.value) }

    /** Moves the virtual main-looper clock on by [millis] and runs what became due. */
    private fun advance(millis: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))

    private fun SearchViewModel.titles(): List<String?> =
        state.value.days
            .flatMap { it.entries }
            .map { (it as LedgerEntry.Single).transaction.title }

    private fun swiggy(
        id: String,
        at: Instant,
    ) = blocking { world.row(id, at, title = "Swiggy order") }

    // --- The wait after the last keystroke

    @Test
    fun `a search runs only after 300 ms without typing, and each keystroke restarts the wait`() {
        blocking { world.start() }
        swiggy("s1", ist(2026, 11, 10))
        val vm = viewModel()

        vm.onQueryChange("sw")
        advance(299)
        queries.texts shouldBe emptyList()

        vm.onQueryChange("swi")
        // 2 ms on: the first keystroke's 300 ms is up, but it was restarted by the second.
        advance(2)
        queries.texts shouldBe emptyList()

        advance(298)
        vm.await { it.searched }

        queries.texts shouldBe listOf("swi")
        vm.titles() shouldBe listOf("Swiggy order")
    }

    // --- Nothing for an empty query

    @Test
    fun `an empty or blank query shows nothing and never reads, though rows exist`() {
        blocking { world.start() }
        swiggy("s1", ist(2026, 11, 10))
        val vm = viewModel()

        vm.onQueryChange("   ")
        advance(1_000)

        vm.state.value.days shouldBe emptyList()
        vm.state.value.searched shouldBe false
        queries.texts shouldBe emptyList()
    }

    @Test
    fun `clearing the text drops the results at once and cancels a search that was waiting`() {
        blocking { world.start() }
        swiggy("s1", ist(2026, 11, 10))
        val vm = viewModel()
        vm.onQueryChange("swiggy")
        advance(300)
        vm.await { it.searched }
        vm.titles() shouldBe listOf("Swiggy order")

        vm.onQueryChange("")

        // No waiting: the old results are gone the moment the text is.
        vm.state.value.days shouldBe emptyList()
        vm.state.value.searched shouldBe false

        vm.onQueryChange("zom")
        vm.onQueryChange("")
        advance(1_000)
        queries.texts shouldBe listOf("swiggy")
    }

    // --- What a search shows

    @Test
    fun `results span months, grouped by day, newest day first, with an itemised note found`() {
        blocking { world.start() }
        blocking {
            world.spend(ist(2026, 10, 3), world.item(rs(40)).copy(note = "Notebook for school"))
            world.spend(ist(2026, 11, 9), world.item(rs(10)).copy(note = "notebook"))
            world.spend(ist(2026, 11, 9, 15), world.item(rs(20)).copy(note = "Notebooks"))
            world.spend(ist(2026, 11, 9, 16), world.item(rs(30)).copy(note = "pencil"))
        }
        val vm = viewModel()

        vm.onQueryChange("notebook")
        advance(300)
        vm.await { it.searched }

        vm.state.value.days
            .map { it.day } shouldBe listOf(LocalDate.of(2026, 11, 9), LocalDate.of(2026, 10, 3))
        vm.state.value.days
            .map { it.entries.size } shouldBe listOf(2, 1)
        vm.state.value.today shouldBe LocalDate.of(2026, 11, 15)
    }

    @Test
    fun `a query that matches nothing is searched, with no rows`() {
        blocking { world.start() }
        swiggy("s1", ist(2026, 11, 10))
        val vm = viewModel()

        vm.onQueryChange("zomato")
        advance(300)
        vm.await { it.searched }

        vm.state.value.days shouldBe emptyList()
        vm.state.value.truncated shouldBe false
    }

    @Test
    fun `punctuation alone searches for nothing and does not list every row`() {
        blocking { world.start() }
        swiggy("s1", ist(2026, 11, 10))
        val vm = viewModel()

        vm.onQueryChange("\" * - ()")
        advance(300)
        vm.await { it.searched }

        queries.texts.size shouldBe 1
        vm.state.value.days shouldBe emptyList()
    }

    @Test
    fun `text over the length core accepts is cut before it is read, and still finds its words`() {
        blocking { world.start() }
        swiggy("s1", ist(2026, 11, 10))
        val vm = viewModel()
        val tooLong = "swiggy" + " ".repeat(LedgerLimits.MAX_SEARCH_TEXT_LENGTH) + "zomato"

        vm.onQueryChange(tooLong)
        advance(300)
        vm.await { it.searched }

        vm.state.value.query.length shouldBe LedgerLimits.MAX_SEARCH_TEXT_LENGTH
        queries.texts.single()!!.length shouldBe LedgerLimits.MAX_SEARCH_TEXT_LENGTH
        vm.titles() shouldBe listOf("Swiggy order")
    }

    @Test
    fun `more matches than the cap show the first 500 and say so, and exactly the cap does not`() {
        blocking { world.start() }
        val max = LedgerLimits.MAX_SEARCH_RESULTS
        blocking { repeat(max) { world.row("r$it", ist(2026, 11, 1).plusSeconds(it.toLong()), title = "Swiggy") } }
        val vm = viewModel()
        vm.onQueryChange("swiggy")
        advance(300)
        vm.await { it.searched }
        vm.state.value.days
            .sumOf { it.entries.size } shouldBe max
        vm.state.value.truncated shouldBe false

        blocking { world.row("one-more", ist(2026, 11, 2), title = "Swiggy") }
        vm.onResume()
        vm.await { it.truncated }

        vm.state.value.days
            .sumOf { it.entries.size } shouldBe max
    }

    // --- Resume and Undo

    @Test
    fun `resuming reads the same query again, so a change made on another screen shows`() {
        blocking { world.start() }
        swiggy("s1", ist(2026, 11, 10))
        val vm = viewModel()
        vm.onQueryChange("swiggy")
        advance(300)
        vm.await { it.searched }
        swiggy("s2", ist(2026, 11, 11))

        vm.onResume()
        vm.await { it.days.sumOf { day -> day.entries.size } == 2 }

        queries.texts shouldBe listOf("swiggy", "swiggy")
    }

    @Test
    fun `resuming while a search is still waiting reads once, now, and the wait does not read again`() {
        blocking { world.start() }
        swiggy("s1", ist(2026, 11, 10))
        val vm = viewModel()
        vm.onQueryChange("swiggy")
        advance(100)

        vm.onResume()
        vm.await { it.searched }
        advance(1_000)

        queries.texts shouldBe listOf("swiggy")
    }

    @Test
    fun `resuming with an empty query reads nothing`() {
        blocking { world.start() }
        val vm = viewModel()

        vm.onResume()
        advance(1_000)

        queries.texts shouldBe emptyList()
        vm.state.value.searched shouldBe false
    }

    @Test
    fun `restoring a deleted result brings its row back into the results`() {
        blocking { world.start() }
        val saved = blocking { world.spend(ist(2026, 11, 5), world.item(rs(100)).copy(note = "notebook")) }
        blocking { kit.transactions.delete(saved.transaction.meta.id) }
        val vm = viewModel()
        vm.onQueryChange("notebook")
        advance(300)
        vm.await { it.searched }
        vm.state.value.days shouldBe emptyList()

        vm.restore(saved.transaction.meta.id.value)
        vm.await { it.days.isNotEmpty() }

        vm.state.value.days
            .flatMap { it.entries }
            .size shouldBe 1
        vm.state.value.notice shouldBe null
    }

    @Test
    fun `an Undo that core refuses leaves the row deleted and shows its notice until it is cleared`() {
        blocking { world.start() }
        val saved =
            blocking { world.spend(ist(2026, 11, 5), world.item(rs(100), world.groceries).copy(note = "notebook")) }
        blocking {
            kit.transactions.delete(saved.transaction.meta.id)
            kit.categories.delete(world.groceries.meta.id)
        }
        val vm = viewModel()
        vm.onQueryChange("notebook")
        advance(300)
        vm.await { it.searched }

        vm.restore(saved.transaction.meta.id.value)
        vm.await { it.notice != null }

        vm.state.value.notice shouldBe UndoNotice.REFUSED
        vm.state.value.days shouldBe emptyList()
        vm.noticeShown()
        vm.state.value.notice shouldBe null
    }

    // --- Privacy

    @Test
    fun `what was typed is not logged, by a search or by a failed Undo`() {
        blocking { world.start() }
        val saved =
            blocking { world.spend(ist(2026, 11, 5), world.item(rs(100), world.groceries).copy(note = "secretword")) }
        blocking {
            kit.transactions.delete(saved.transaction.meta.id)
            kit.categories.delete(world.groceries.meta.id)
        }
        ShadowLog.clear()
        val vm = viewModel()

        vm.onQueryChange("secretword")
        advance(300)
        vm.await { it.searched }
        vm.restore(saved.transaction.meta.id.value)
        vm.await { it.notice != null }

        ShadowLog
            .getLogs()
            .filter { it.tag == SafeLog.TAG }
            .none { it.msg.contains("secretword") } shouldBe true
    }

    /** The real reads, recording the text of every search (what core was asked for, not how it answered). */
    private class CountingQueries(
        private val real: TransactionQueries,
    ) : TransactionQueries by real {
        val texts = mutableListOf<String?>()

        override suspend fun search(
            filter: TransactionFilter,
            zone: ZoneId,
            sort: TransactionSort,
        ): SearchPage {
            texts += filter.text
            return real.search(filter, zone, sort)
        }
    }
}
