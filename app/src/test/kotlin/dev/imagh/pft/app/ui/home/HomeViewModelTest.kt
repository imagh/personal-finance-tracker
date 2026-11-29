package dev.imagh.pft.app.ui.home

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import dev.imagh.pft.app.data.PftDatabase
import dev.imagh.pft.app.data.QueryWorld
import dev.imagh.pft.app.data.QueryWorld.Companion.ist
import dev.imagh.pft.app.data.QueryWorld.Companion.rs
import dev.imagh.pft.app.data.common.EpochMillis
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.ui.transactions.DayEntries
import dev.imagh.pft.app.ui.transactions.UndoNotice
import dev.imagh.pft.ledger.query.LedgerEntry
import dev.imagh.pft.ledger.query.Totals
import dev.imagh.pft.ledger.transaction.LineDraft
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TransferDraft
import dev.imagh.pft.money.Paise
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

/**
 * [HomeViewModel] against a real Room database through the production wiring: the stored user's name, this
 * month's totals read in the clock's zone, the five newest entries grouped by day, a read on every resume after
 * the first, and a clock asked for on every read. "Now" is 2026-11-15 10:00 in `Asia/Kolkata` unless a test
 * moves it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HomeViewModelTest {
    private val database: PftDatabase = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val world = QueryWorld(kit)
    private val services = AppServices(database, EpochMillis.clock())
    private val store = ViewModelStore()

    /** What the next read sees as "now"; a test changes it to move the calendar between reads. */
    private var current: Clock = Clock.fixed(ist(2026, 11, 15, 10), RoomTestKit.ZONE)

    /** How many times the ViewModel asked for the clock: once per read, as the first thing a read does. */
    private var clockAsked = 0
    private val clock: () -> Clock = {
        clockAsked++
        current
    }

    @After
    fun tearDown() {
        store.clear()
        database.close()
    }

    private fun viewModel(): HomeViewModel =
        ViewModelProvider(store, HomeViewModel.factory(services, clock))[HomeViewModel::class.java]

    private fun loadedViewModel(): HomeViewModel = viewModel().also { vm -> awaitMain { vm.state.value.loaded } }

    private fun spend(
        at: Instant,
        rupees: Long,
        title: String,
    ) = runBlocking {
        kit.transactions.create(
            TransactionDraft(
                TransactionType.EXPENSE,
                Paise(rs(rupees)),
                at,
                world.bank.meta.id,
                title = title,
                lines = listOf(LineDraft(amount = Paise(rs(rupees)), categoryId = world.travel.meta.id)),
            ),
        )
    }

    private fun earn(
        at: Instant,
        rupees: Long,
    ) = runBlocking { world.earn(rs(rupees), at) }

    private fun transfer(
        rupees: Long,
        at: Instant,
    ) = runBlocking {
        kit.transfers.create(TransferDraft(world.bank.meta.id, world.savings.meta.id, Paise(rs(rupees)), at))
    }

    private fun DayEntries.titles(): List<String?> = entries.map { (it as LedgerEntry.Single).transaction.title }

    @Test
    fun `it starts not loaded, with no name and nothing to draw`() {
        runBlocking { kit.identity.initialise("Akash", "Pixel 8") }

        val before = viewModel().state.value

        before.loaded shouldBe false
        before.userName shouldBe ""
        before.recent shouldBe emptyList()
        before.totals shouldBe Totals(Paise.ZERO, Paise.ZERO)
    }

    @Test
    fun `the state carries the stored, trimmed user name once loaded`() {
        runBlocking { kit.identity.initialise("  Akash ", "Pixel 8") }
        val vm = viewModel()

        awaitMain { vm.state.value.loaded }

        vm.state.value.userName shouldBe "Akash"
    }

    @Test
    fun `with nothing recorded the month is zero and the recent list is empty, once loaded`() {
        runBlocking { world.start() }

        val state = loadedViewModel().state.value

        state.month shouldBe YearMonth.of(2026, 11)
        state.today.toString() shouldBe "2026-11-15"
        state.totals shouldBe Totals(Paise.ZERO, Paise.ZERO)
        state.recent shouldBe emptyList()
    }

    @Test
    fun `the totals are this month's expense and income, with transfers in neither`() {
        runBlocking { world.start() }
        spend(ist(2026, 11, 15, 9), 100, "Lunch")
        spend(ist(2026, 11, 3, 9), 50, "Metro")
        // 00:30 on 1 November in Kolkata, but still 31 October in UTC: it belongs to November here.
        spend(ist(2026, 11, 1, 0, 30), 70, "Midnight")
        spend(ist(2026, 10, 20, 9), 300, "Old Cinema")
        spend(ist(2026, 12, 1, 9), 900, "Future")
        earn(ist(2026, 11, 10, 9), 400)
        transfer(7_000, ist(2026, 11, 12, 11))

        val totals = loadedViewModel().state.value.totals

        totals shouldBe Totals(expense = Paise(rs(220)), income = Paise(rs(400)))
    }

    @Test
    fun `the month follows the clock's zone`() {
        runBlocking { world.start() }
        // 31 October 19:00 UTC is 1 November 00:30 in Kolkata and still 31 October in UTC.
        spend(Instant.parse("2026-10-31T19:00:00Z"), 70, "Midnight")
        val noon = Instant.parse("2026-11-15T10:00:00Z")

        current = Clock.fixed(noon, ZoneId.of("Asia/Kolkata"))
        val kolkata =
            loadedViewModel()
                .state.value.totals.expense
        current = Clock.fixed(noon, ZoneId.of("UTC"))
        val utcStore = ViewModelStore()
        val utc = ViewModelProvider(utcStore, HomeViewModel.factory(services, clock))[HomeViewModel::class.java]
        awaitMain { utc.state.value.loaded }
        val utcExpense = utc.state.value.totals.expense
        utcStore.clear()

        kolkata shouldBe Paise(rs(70))
        utcExpense shouldBe Paise.ZERO
    }

    @Test
    fun `recent is the newest five entries of any month, transfers folded, grouped by day newest first`() {
        runBlocking { world.start() }
        spend(ist(2026, 11, 15, 9), 10, "A")
        spend(ist(2026, 11, 14, 18), 20, "B")
        spend(ist(2026, 11, 14, 8), 30, "C")
        transfer(500, ist(2026, 11, 12, 11))
        spend(ist(2026, 11, 3, 9), 40, "E")
        spend(ist(2026, 11, 1, 9), 50, "Sixth")
        spend(ist(2026, 10, 20, 9), 60, "Seventh, an older month")

        val recent = loadedViewModel().state.value.recent

        recent.map { it.day.toString() } shouldBe listOf("2026-11-15", "2026-11-14", "2026-11-12", "2026-11-03")
        recent[0].titles() shouldBe listOf("A")
        recent[1].titles() shouldBe listOf("B", "C")
        (recent[2].entries.single() is LedgerEntry.Transfer) shouldBe true
        recent[3].titles() shouldBe listOf("E")
    }

    @Test
    fun `recent reaches into an older month when this one has fewer than five entries`() {
        runBlocking { world.start() }
        spend(ist(2026, 11, 15, 9), 10, "This month")
        spend(ist(2026, 10, 20, 9), 60, "Last month")

        val recent = loadedViewModel().state.value.recent

        recent.flatMap { it.titles() } shouldBe listOf("This month", "Last month")
    }

    @Test
    fun `the greeting, the name and the lookups come with the same read`() {
        runBlocking { world.start() }
        spend(ist(2026, 11, 15, 9), 10, "A")

        val state = loadedViewModel().state.value

        state.greeting shouldBe Greeting.MORNING
        state.userName shouldBe "Akash"
        state.names.accounts.values
            .toSet() shouldBe setOf("HDFC", "HDFC Card", "SBI")
    }

    @Test
    fun `every read asks for the clock again, so the calendar and the greeting roll over`() {
        runBlocking { world.start() }
        spend(ist(2026, 11, 15, 9), 10, "A")
        val vm = loadedViewModel()
        vm.state.value.month shouldBe YearMonth.of(2026, 11)

        current = Clock.fixed(ist(2026, 12, 2, 20), RoomTestKit.ZONE)
        vm.reload()
        awaitMain { vm.state.value.month == YearMonth.of(2026, 12) }

        vm.state.value.totals shouldBe Totals(Paise.ZERO, Paise.ZERO)
        vm.state.value.greeting shouldBe Greeting.EVENING
        // The entry is still the newest of any month.
        vm.state.value.recent
            .single()
            .titles() shouldBe listOf("A")
    }

    @Test
    fun `the first resume after creation does not read again, and every later one does`() {
        runBlocking { world.start() }
        val vm = loadedViewModel()
        clockAsked shouldBe 1

        vm.onResume()
        clockAsked shouldBe 1

        spend(ist(2026, 11, 15, 9), 10, "After")
        vm.onResume()
        clockAsked shouldBe 2
        awaitMain {
            vm.state.value.recent
                .isNotEmpty()
        }

        vm.state.value.totals.expense shouldBe Paise(rs(10))
    }

    // --- Undo of a delete (C5a)

    @Test
    fun `restoring a deleted entry brings it back into the recent list`() {
        runBlocking { world.start() }
        val saved = spend(ist(2026, 11, 15, 9), 40, "Lunch")
        runBlocking { kit.transactions.delete(saved.transaction.meta.id) }
        val vm = loadedViewModel()
        vm.state.value.recent shouldBe emptyList()

        vm.restore(saved.transaction.meta.id.value)
        awaitMain {
            vm.state.value.recent
                .isNotEmpty()
        }

        vm.state.value.recent
            .single()
            .titles() shouldBe listOf("Lunch")
        vm.state.value.totals.expense shouldBe Paise(rs(40))
        vm.state.value.notice shouldBe null
    }

    @Test
    fun `an Undo that core refuses shows its notice, keeps it across the next read, and clears when shown`() {
        runBlocking { world.start() }
        val saved = spend(ist(2026, 11, 15, 9), 40, "Lunch")
        runBlocking {
            kit.transactions.delete(saved.transaction.meta.id)
            kit.accounts.delete(world.bank.meta.id)
        }
        val vm = loadedViewModel()

        vm.restore(saved.transaction.meta.id.value)
        awaitMain { vm.state.value.notice != null }
        vm.state.value.notice shouldBe UndoNotice.REFUSED
        vm.state.value.recent shouldBe emptyList()

        vm.reload()
        awaitMain { clockAsked == 3 && vm.state.value.loaded }
        vm.state.value.notice shouldBe UndoNotice.REFUSED

        vm.noticeShown()
        vm.state.value.notice shouldBe null
    }
}
