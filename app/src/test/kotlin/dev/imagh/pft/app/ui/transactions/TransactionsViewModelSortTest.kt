package dev.imagh.pft.app.ui.transactions

import android.os.Bundle
import androidx.core.os.bundleOf
import androidx.lifecycle.SavedStateHandle
import dev.imagh.pft.app.data.QueryWorld
import dev.imagh.pft.app.data.QueryWorld.Companion.ist
import dev.imagh.pft.app.data.QueryWorld.Companion.rs
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.ledger.account.Account
import dev.imagh.pft.ledger.query.LedgerEntry
import dev.imagh.pft.ledger.query.Totals
import dev.imagh.pft.ledger.query.TransactionSort
import dev.imagh.pft.ledger.query.TransactionSort.Key
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.money.Paise
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.LocalDate
import java.time.YearMonth

/**
 * The Transactions tab's sort (slice C C5d) through [TransactionsViewModel] over real in-memory Room: the order of the
 * month's rows, which sorts keep the day groups (only the payment date does; every other order is a flat list), that
 * the totals never change with the order, and that the choice survives a recreated ViewModel, a month change and
 * hostile saved state. "Now" is 2026-11-15 10:00 in `Asia/Kolkata`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TransactionsViewModelSortTest {
    private val database = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val world = QueryWorld(kit)
    private val handle = SavedStateHandle()
    private val now = Clock.fixed(ist(2026, 11, 15, 10), RoomTestKit.ZONE)

    @After
    fun closeDatabase() = database.close()

    private fun <T> blocking(block: suspend () -> T): T = runBlocking { block() }

    private fun viewModel(saved: SavedStateHandle = handle): TransactionsViewModel {
        val vm =
            TransactionsViewModel(
                saved,
                kit.transactionQueries,
                { NameLookups.read(kit.accounts, kit.categories, kit.tags) },
                { FilterOptions.read(kit.accounts, kit.categories, kit.identity) },
                TransactionUndo(kit.transactions),
            ) { now }
        awaitMain { vm.state.value.loaded }
        return vm
    }

    private fun TransactionsViewModel.sort(sort: TransactionSort) {
        applySort(sort)
        awaitMain { state.value.loaded && state.value.sort == sort }
    }

    private fun TransactionsViewModel.titles() =
        (state.value.days.flatMap { it.entries } + state.value.flat)
            .map { (it as LedgerEntry.Single).transaction.title }

    private suspend fun spend(
        at: java.time.Instant,
        title: String,
        rupees: Long,
        account: Account = world.bank,
    ) = kit.transactions.create(
        TransactionDraft(
            TransactionType.EXPENSE,
            Paise(rs(rupees)),
            at,
            account.meta.id,
            title = title,
            lines = listOf(world.item(rs(rupees), world.groceries)),
        ),
    )

    /**
     * November: "Snack" Rs 40 (the 12th), "Pay" Rs 5,000 income (the 13th), "Shopping" Rs 2,000 (the 14th, 09:00) and
     * "Metro" Rs 300 (the 14th, 12:00); October: "Rent" Rs 9,000. Expense Rs 2,340, income Rs 5,000.
     */
    private fun seed() =
        blocking {
            world.start()
            spend(ist(2026, 11, 14, 9), "Shopping", 2_000)
            spend(ist(2026, 11, 14, 12), "Metro", 300)
            kit.transactions.create(
                TransactionDraft(
                    TransactionType.INCOME,
                    Paise(rs(5_000)),
                    ist(2026, 11, 13, 8),
                    world.bank.meta.id,
                    title = "Pay",
                    lines = listOf(world.item(rs(5_000), world.salary)),
                ),
            )
            spend(ist(2026, 11, 12, 8), "Snack", 40, account = world.card)
            spend(ist(2026, 10, 20, 8), "Rent", 9_000)
        }

    private val monthTotals = Totals(Paise(rs(2_340)), Paise(rs(5_000)))
    private val everything = listOf("Metro", "Shopping", "Pay", "Snack")

    @Test
    fun `no sort is Date newest first in day groups, as before`() {
        seed()

        val vm = viewModel()

        vm.state.value.sort shouldBe TransactionSort.DEFAULT
        vm.state.value.flat shouldBe emptyList()
        vm.state.value.days
            .map { it.day } shouldContainExactly
            listOf(LocalDate.of(2026, 11, 14), LocalDate.of(2026, 11, 13), LocalDate.of(2026, 11, 12))
        vm.titles() shouldContainExactly everything
    }

    @Test
    fun `Amount largest first is a flat list`() {
        seed()
        val vm = viewModel()

        vm.sort(TransactionSort(Key.AMOUNT, descending = true))

        vm.titles() shouldContainExactly listOf("Pay", "Shopping", "Metro", "Snack")
        vm.state.value.days shouldBe emptyList()
        vm.state.value.flat.size shouldBe 4
    }

    @Test
    fun `Amount smallest first reverses it`() {
        seed()
        val vm = viewModel()

        vm.sort(TransactionSort(Key.AMOUNT, descending = false))

        vm.titles() shouldContainExactly listOf("Snack", "Metro", "Shopping", "Pay")
    }

    @Test
    fun `Title orders A to Z and Z to A`() {
        seed()
        val vm = viewModel()

        vm.sort(TransactionSort(Key.TITLE, descending = false))
        vm.titles() shouldContainExactly listOf("Metro", "Pay", "Shopping", "Snack")

        vm.sort(TransactionSort(Key.TITLE, descending = true))
        vm.titles() shouldContainExactly listOf("Snack", "Shopping", "Pay", "Metro")
    }

    @Test
    fun `Date oldest first keeps the day groups, oldest day first`() {
        seed()
        val vm = viewModel()

        vm.sort(TransactionSort(Key.OCCURRED, descending = false))

        vm.state.value.flat shouldBe emptyList()
        vm.state.value.days
            .map { it.day } shouldContainExactly
            listOf(LocalDate.of(2026, 11, 12), LocalDate.of(2026, 11, 13), LocalDate.of(2026, 11, 14))
        vm.titles() shouldContainExactly listOf("Snack", "Pay", "Shopping", "Metro")
    }

    @Test
    fun `only the payment date groups by day, and every other key is flat with the same entries`() {
        seed()
        val vm = viewModel()
        val grouped = mutableMapOf<Key, Boolean>()

        for (key in Key.entries) {
            vm.sort(TransactionSort(key))
            grouped[key] =
                vm.state.value.days
                    .isNotEmpty()
            vm.titles() shouldContainExactlyInAnyOrder everything
            (
                vm.state.value.days
                    .isEmpty() ||
                    vm.state.value.flat
                        .isEmpty()
            ) shouldBe true
        }

        grouped shouldBe
            mapOf(
                Key.OCCURRED to true,
                Key.CREATED to false,
                Key.UPDATED to false,
                Key.AMOUNT to false,
                Key.TITLE to false,
            )
    }

    @Test
    fun `the banner totals are the same under every sort`() {
        seed()
        val vm = viewModel()

        for (key in Key.entries) {
            for (descending in listOf(true, false)) {
                vm.sort(TransactionSort(key, descending))
                vm.state.value.totals shouldBe monthTotals
            }
        }
    }

    @Test
    fun `a sort and a filter work together, and the totals follow the filter only`() {
        seed()
        val vm = viewModel()
        vm.applyFilter(FilterState(types = setOf(TransactionType.EXPENSE)))
        awaitMain { vm.state.value.loaded && vm.state.value.filter.isActive }

        vm.sort(TransactionSort(Key.AMOUNT, descending = false))

        vm.titles() shouldContainExactly listOf("Snack", "Metro", "Shopping")
        vm.state.value.totals shouldBe Totals(Paise(rs(2_340)), Paise.ZERO)
    }

    @Test
    fun `a recreated ViewModel on the same saved state keeps the sort`() {
        seed()
        viewModel().sort(TransactionSort(Key.AMOUNT, descending = false))

        val again = viewModel()

        again.state.value.sort shouldBe TransactionSort(Key.AMOUNT, descending = false)
        again.titles() shouldContainExactly listOf("Snack", "Metro", "Shopping", "Pay")
    }

    @Test
    fun `changing month keeps the sort and sorts the new month`() {
        seed()
        val vm = viewModel()
        vm.sort(TransactionSort(Key.TITLE, descending = false))

        vm.selectMonth(YearMonth.of(2026, 10))
        awaitMain { vm.state.value.loaded && vm.state.value.month == YearMonth.of(2026, 10) }

        vm.state.value.sort shouldBe TransactionSort(Key.TITLE, descending = false)
        vm.titles() shouldContainExactly listOf("Rent")
    }

    @Test
    fun `choosing the default order again restores the day groups`() {
        seed()
        val vm = viewModel()
        vm.sort(TransactionSort(Key.AMOUNT))

        vm.sort(TransactionSort.DEFAULT)

        vm.state.value.flat shouldBe emptyList()
        vm.titles() shouldContainExactly everything
    }

    @Test
    fun `the choice is kept in the saved state as a bundle that reads back`() {
        seed()
        val vm = viewModel()

        vm.sort(TransactionSort(Key.UPDATED, descending = false))

        sortOf(handle.get<Bundle>("sort")) shouldBe TransactionSort(Key.UPDATED, descending = false)
    }

    @Test
    fun `an unknown saved key falls back to the default order and never crashes`() {
        seed()
        handle["sort"] = bundleOf("key" to "DROP TABLE", "descending" to false)

        val vm = viewModel()

        vm.state.value.sort shouldBe TransactionSort.DEFAULT
        vm.titles() shouldContainExactly everything
        vm.state.value.days
            .isNotEmpty() shouldBe true
    }

    @Test
    fun `a saved sort that is not a bundle is ignored`() {
        seed()
        handle["sort"] = "AMOUNT"

        val vm = viewModel()

        vm.state.value.sort shouldBe TransactionSort.DEFAULT
        vm.titles() shouldContainExactly everything
    }
}
