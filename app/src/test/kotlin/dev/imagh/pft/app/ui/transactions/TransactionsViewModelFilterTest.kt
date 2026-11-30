package dev.imagh.pft.app.ui.transactions

import androidx.core.os.bundleOf
import androidx.lifecycle.SavedStateHandle
import dev.imagh.pft.app.data.QueryWorld
import dev.imagh.pft.app.data.QueryWorld.Companion.ist
import dev.imagh.pft.app.data.QueryWorld.Companion.rs
import dev.imagh.pft.app.log.SafeLog
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.ledger.account.Account
import dev.imagh.pft.ledger.identity.UserProfile
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.ledger.query.LedgerEntry
import dev.imagh.pft.ledger.query.Totals
import dev.imagh.pft.ledger.transaction.LineDraft
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.money.Paise
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.time.Clock
import java.time.YearMonth

/**
 * The Transactions tab's filter (slice C C5c) through [TransactionsViewModel] over real in-memory Room: what a filter
 * does to the list, the banner and the day totals, that it survives a recreated ViewModel and a month change, that
 * untrusted saved state and typed text cannot crash it or show everything by mistake, and what the sheet is offered.
 * "Now" is 2026-11-15 10:00 in `Asia/Kolkata`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TransactionsViewModelFilterTest {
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

    private fun TransactionsViewModel.await(condition: (TransactionsUiState) -> Boolean) =
        awaitMain {
            condition(state.value)
        }

    private fun TransactionsViewModel.apply(filter: FilterState) {
        applyFilter(filter)
        await { it.loaded && it.filter == filter.normalised() }
    }

    private fun TransactionsViewModel.titles() =
        state.value.days
            .flatMap { it.entries }
            .map { (it as LedgerEntry.Single).transaction.title }

    /**
     * November: a ₹2,000 itemised "Shopping" (₹1,200 Groceries, ₹800 Dining), a ₹300 "Metro" (Travel, newest), a
     * ₹5,000 income "Pay" (Salary) and a ₹40 "Snack" on the card (Dining); October: a ₹9,000 "Rent".
     */
    private suspend fun spend(
        at: java.time.Instant,
        title: String,
        vararg lines: LineDraft,
        account: Account = world.bank,
    ) = kit.transactions.create(
        TransactionDraft(
            TransactionType.EXPENSE,
            Paise(lines.sumOf { it.amount.value }),
            at,
            account.meta.id,
            title = title,
            lines = lines.toList(),
        ),
    )

    private fun seed() =
        blocking {
            world.start()
            spend(
                ist(2026, 11, 14, 9),
                "Shopping",
                world.item(rs(1_200), world.groceries),
                world.item(rs(800), world.dining),
            )
            spend(ist(2026, 11, 14, 12), "Metro", world.item(rs(300), world.travel))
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
            spend(ist(2026, 11, 12, 8), "Snack", world.item(rs(40), world.dining), account = world.card)
            spend(ist(2026, 10, 20, 8), "Rent", world.item(rs(9_000), world.travel))
        }

    // --- What a filter does

    @Test
    fun `no filter shows the whole month as before`() {
        seed()

        val vm = viewModel()

        vm.state.value.filter shouldBe FilterState()
        vm.titles() shouldContainExactly listOf("Metro", "Shopping", "Pay", "Snack")
        vm.state.value.totals shouldBe Totals(Paise(rs(2_340)), Paise(rs(5_000)))
    }

    @Test
    fun `a category filter shows the matching rows and the banner counts only the matching lines`() {
        seed()
        val vm = viewModel()

        vm.apply(FilterState(categoryIds = setOf(world.groceries.meta.id)))

        vm.titles() shouldContainExactly listOf("Shopping")
        vm.state.value.totals shouldBe Totals(Paise(rs(1_200)), Paise.ZERO)
    }

    @Test
    fun `a parent category stands for its children`() {
        seed()
        val vm = viewModel()

        vm.apply(FilterState(categoryIds = setOf(world.food.meta.id)))

        vm.titles() shouldContainExactly listOf("Shopping", "Snack")
        vm.state.value.totals.expense shouldBe Paise(rs(1_200 + 800 + 40))
    }

    @Test
    fun `the day total follows the filter like the banner does`() {
        seed()
        val vm = viewModel()

        vm.apply(FilterState(categoryIds = setOf(world.groceries.meta.id)))

        vm.state.value.days
            .single()
            .net shouldBe Paise(-rs(1_200))
    }

    @Test
    fun `type, account and amount filters narrow the list and the totals`() {
        seed()
        val vm = viewModel()

        vm.apply(FilterState(types = setOf(TransactionType.INCOME)))
        vm.titles() shouldContainExactly listOf("Pay")
        vm.state.value.totals shouldBe Totals(Paise.ZERO, Paise(rs(5_000)))

        vm.apply(FilterState(accountIds = setOf(world.card.meta.id)))
        vm.titles() shouldContainExactly listOf("Snack")

        vm.apply(FilterState().withAmountRange(low = 250, high = 2_000, ceiling = 5_000))
        vm.titles() shouldContainExactly listOf("Metro", "Shopping")
    }

    @Test
    fun `the person filter narrows by who recorded the entry`() {
        seed()
        blocking { kit.identityRepository.insertUser(UserProfile(UserId("u-asha"), "Asha")) }
        blocking { world.row("by-asha", ist(2026, 11, 10, 8), title = "Asha's", by = "u-asha") }
        val vm = viewModel()

        vm.apply(FilterState(people = setOf(UserId("u-asha"))))

        vm.titles() shouldContainExactly listOf("Asha's")
    }

    // --- Text

    @Test
    fun `title text finds the title and notes text finds an item's note`() {
        seed()
        blocking {
            spend(ist(2026, 11, 11, 8), "Party", world.item(rs(10), world.dining).copy(note = "birthday cake"))
        }
        val vm = viewModel()

        vm.apply(FilterState(title = "shop"))
        vm.titles() shouldContainExactly listOf("Shopping")

        vm.apply(FilterState(notes = "cake"))
        vm.state.value.days
            .flatMap { it.entries }
            .size shouldBe 1
    }

    @Test
    fun `text with no word in it shows nothing, never everything`() {
        seed()
        val vm = viewModel()

        vm.apply(FilterState(title = "!!! ???"))

        vm.state.value.days shouldBe emptyList()
        vm.state.value.totals shouldBe Totals(Paise.ZERO, Paise.ZERO)
    }

    @Test
    fun `a very long text is cut and searched, not refused`() {
        seed()
        val vm = viewModel()

        vm.apply(FilterState(title = "shopping " + "x".repeat(5_000)))

        vm.state.value.filter.title.length shouldBe 256
        vm.state.value.loaded shouldBe true
    }

    @Test
    fun `typed filter text is never logged`() {
        seed()
        ShadowLog.clear()
        val vm = viewModel()

        vm.apply(FilterState(title = "zzsecretpayee", notes = "qqprivatenote"))
        vm.apply(
            vm.state.value.filter
                .without(FilterKey.Title),
        )

        ShadowLog
            .getLogs()
            .filter { it.tag == SafeLog.TAG }
            .none { it.msg.contains("zzsecretpayee") || it.msg.contains("qqprivatenote") } shouldBe true
    }

    // --- Keeping and clearing

    @Test
    fun `a recreated ViewModel on the same saved state keeps the filter`() {
        seed()
        viewModel().apply(FilterState(categoryIds = setOf(world.groceries.meta.id), title = "shop"))

        val again = viewModel()

        again.state.value.filter shouldBe FilterState(categoryIds = setOf(world.groceries.meta.id), title = "shop")
        again.titles() shouldContainExactly listOf("Shopping")
    }

    @Test
    fun `changing month keeps the filter and filters the new month`() {
        seed()
        val vm = viewModel()
        vm.apply(FilterState(categoryIds = setOf(world.travel.meta.id)))
        vm.titles() shouldContainExactly listOf("Metro")

        vm.selectMonth(YearMonth.of(2026, 10))
        vm.await { it.loaded && it.month == YearMonth.of(2026, 10) }

        vm.state.value.filter.categoryIds shouldBe setOf(world.travel.meta.id)
        vm.titles() shouldContainExactly listOf("Rent")
    }

    @Test
    fun `a chip's removal leaves the other filters, and clearing removes all`() {
        seed()
        val vm = viewModel()
        vm.apply(FilterState(categoryIds = setOf(world.travel.meta.id), types = setOf(TransactionType.EXPENSE)))

        vm.apply(
            vm.state.value.filter
                .without(FilterKey.Category(world.travel.meta.id)),
        )
        vm.state.value.filter shouldBe FilterState(types = setOf(TransactionType.EXPENSE))
        vm.titles() shouldContainExactly listOf("Metro", "Shopping", "Snack")

        vm.apply(FilterState())
        vm.titles() shouldContainExactly listOf("Metro", "Shopping", "Pay", "Snack")
    }

    @Test
    fun `applying hides the old rows until the new ones are read`() {
        seed()
        val vm = viewModel()

        vm.applyFilter(FilterState(types = setOf(TransactionType.INCOME)))

        vm.state.value.loaded shouldBe false
        vm.await { it.loaded }
        vm.titles() shouldContainExactly listOf("Pay")
    }

    // --- Untrusted saved state

    @Test
    fun `hostile saved state opens an unfiltered tab`() {
        seed()
        handle["filter"] = bundleOf("categories" to "x", "types" to arrayListOf("DROP TABLE"), "min" to "1")

        val vm = viewModel()

        vm.state.value.filter shouldBe FilterState()
        vm.titles() shouldContainExactly listOf("Metro", "Shopping", "Pay", "Snack")
    }

    @Test
    fun `a filter on a category that no longer exists is dropped, so nothing stays filtered out of sight`() {
        seed()
        val vm = viewModel()

        vm.applyFilter(FilterState(categoryIds = setOf(CategoryId("long-gone"), world.travel.meta.id)))
        vm.await { it.loaded && it.filter.categoryIds.size == 1 }

        vm.state.value.filter.categoryIds shouldBe setOf(world.travel.meta.id)
        vm.titles() shouldContainExactly listOf("Metro")
    }

    // --- What the sheet offers

    @Test
    fun `the sheet offers top-level categories, active accounts and the people, in a fixed order`() {
        seed()
        blocking {
            kit.accounts.archive(world.savings.meta.id)
            kit.identityRepository.insertUser(UserProfile(UserId("u-b"), "Bina"))
            kit.identityRepository.insertUser(UserProfile(UserId("u-a"), "asha"))
        }

        val options = viewModel().state.value.options

        options.categories.map { it.name } shouldContainExactly listOf("Food", "Travel", "Salary")
        options.accounts.map { it.name } shouldContainExactly listOf("HDFC", "HDFC Card")
        options.people.map { it.displayName } shouldContainExactly listOf("Akash", "asha", "Bina")
    }

    // --- The slider's range

    @Test
    fun `the amount range runs to the month's largest amount rounded up to 100 rupees`() {
        blocking {
            world.start()
            spend(ist(2026, 11, 14, 9), "Big", world.item(rs(1_201)))
            spend(ist(2026, 11, 13, 9), "Small", world.item(rs(300)))
        }

        viewModel().state.value.amountCeilingRupees shouldBe 1_300L
    }

    @Test
    fun `an amount with paise rounds the range up, not down`() {
        blocking {
            world.start()
            spend(ist(2026, 11, 14, 9), "Odd", world.item(120_050))
        }

        viewModel().state.value.amountCeilingRupees shouldBe 1_300L
    }

    @Test
    fun `an empty month still has a range to show`() {
        blocking { world.start() }

        viewModel().state.value.amountCeilingRupees shouldBe 100L
    }

    @Test
    fun `a filter does not shrink the range`() {
        seed()
        val vm = viewModel()

        vm.apply(FilterState(types = setOf(TransactionType.EXPENSE), accountIds = setOf(world.card.meta.id)))

        vm.state.value.amountCeilingRupees shouldBe 5_000L
    }
}
