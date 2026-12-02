package dev.imagh.pft.app.ui.budgets

import dev.imagh.pft.app.data.audit.RoomAuditLog
import dev.imagh.pft.app.log.EntityAction
import dev.imagh.pft.app.log.EntityKind
import dev.imagh.pft.app.log.LogEvent
import dev.imagh.pft.app.log.SafeLog
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.budget.Budget
import dev.imagh.pft.budget.BudgetCounting
import dev.imagh.pft.budget.BudgetDraft
import dev.imagh.pft.budget.BudgetProgressService
import dev.imagh.pft.budget.BudgetScope
import dev.imagh.pft.budget.BudgetStatus
import dev.imagh.pft.budget.BudgetSummary
import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.account.AccountDraft
import dev.imagh.pft.ledger.account.AccountType
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.audit.AuditLog
import dev.imagh.pft.ledger.category.CategoryColour
import dev.imagh.pft.ledger.category.CategoryDraft
import dev.imagh.pft.ledger.category.CategoryKind
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.query.LedgerEntry
import dev.imagh.pft.ledger.query.SpendingQueries
import dev.imagh.pft.ledger.query.TimeWindow
import dev.imagh.pft.ledger.transaction.LineDraft
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TxnState
import dev.imagh.pft.money.Paise
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.time.Clock
import java.time.Instant
import java.time.LocalDate

/**
 * [BudgetsViewModel] over real in-memory Room through the production wiring ([RoomTestKit]): what the list reads
 * (once per read, each budget's figures), what each action changes and audits, the undo offer, and what a failure
 * does and does not log. The ViewModel runs on the main dispatcher, so tests wait with [awaitMain].
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BudgetsViewModelTest {
    private val database = TestDatabase.create()
    private val audit = FailsOnDemand(RoomAuditLog(database.auditDao()))
    private val kit = RoomTestKit(database, auditLog = audit)
    private val spendingReads = CountingSpending(kit.spendingQueries)

    /** The same read service the app wires, over a spending read that counts how often it is asked. */
    private val progress =
        BudgetProgressService(
            kit.runner,
            kit.budgetRepository,
            kit.budgetRevisionRepository,
            spendingReads,
            kit.categoryRepository,
        )

    private val now = Clock.fixed(Instant.parse("2026-11-22T06:30:00Z"), RoomTestKit.ZONE)
    private val today = LocalDate.of(2026, 11, 22)
    private var account: AccountId? = null

    @After
    fun closeDatabase() = database.close()

    private fun <T> blocking(block: suspend () -> T): T = runBlocking { block() }

    /** A spending read that counts its calls, so "read once" is a number the test can see. */
    private class CountingSpending(
        private val real: SpendingQueries,
    ) : SpendingQueries {
        var reads = 0
            private set

        override suspend fun spendingBetween(window: TimeWindow): List<LedgerEntry.Single> {
            reads++
            return real.spendingBetween(window)
        }
    }

    /** The real audit log until a test sets [failure]; then every append throws it and Room rolls the write back. */
    private class FailsOnDemand(
        private val real: AuditLog,
    ) : AuditLog {
        var failure: Throwable? = null

        override suspend fun append(entry: AuditEntry) {
            failure?.let { throw it }
            real.append(entry)
        }
    }

    private fun monthly() = BudgetSchedule(PeriodType.MONTHLY, LocalDate.of(2026, 11, 1))

    private fun draft(
        name: String,
        limit: Long = 800_000,
        counting: BudgetCounting = BudgetCounting.Auto(),
    ) = BudgetDraft(name, monthly(), Paise(limit), counting)

    /** The identity and one account for expenses; call first. */
    private fun start() {
        blocking {
            kit.initialise()
            account =
                kit.accounts
                    .create(AccountDraft("Cash", AccountType.CASH, Paise(0)))
                    .meta.id
        }
    }

    private fun create(
        name: String,
        limit: Long = 800_000,
        counting: BudgetCounting = BudgetCounting.Auto(),
    ): Budget = blocking { kit.budgets.create(draft(name, limit, counting)) }

    private fun expense(
        rupees: Long,
        categoryId: CategoryId? = null,
        state: TxnState = TxnState.VERIFIED,
    ) {
        blocking {
            val created =
                kit.transactions.create(
                    TransactionDraft(
                        TransactionType.EXPENSE,
                        Paise(rupees * 100),
                        Instant.parse("2026-11-10T06:30:00Z"),
                        checkNotNull(account),
                        lines = listOf(LineDraft(amount = Paise(rupees * 100), categoryId = categoryId)),
                    ),
                )
            if (state != TxnState.VERIFIED) {
                kit.runner.inTransaction { kit.transactionRepository.update(created.transaction.copy(state = state)) }
            }
        }
    }

    private fun viewModel(): BudgetsViewModel {
        val vm = BudgetsViewModel(kit.budgets, progress, kit.categories) { now }
        awaitMain { vm.state.value.loaded }
        return vm
    }

    private fun BudgetsUiState.names(list: (BudgetsUiState) -> List<BudgetSummary>) = list(this).map { it.budget.name }

    private fun trail(id: BudgetId) = blocking { kit.trailOf("budget", id.value) }.map { it.action }

    private fun logged() = ShadowLog.getLogs().filter { it.tag == SafeLog.TAG }.map { it.msg }

    // --- reading

    @Test
    fun `it reads each budget with its figures, overall budgets first and then by name, active apart from archived`() {
        start()
        val tag = blocking { kit.tags.create("household") }
        val tagged = BudgetCounting.Auto(BudgetScope(tagIds = setOf(tag.meta.id)))
        // Created in an order that is neither the wanted order nor its reverse.
        create("Beta", counting = tagged)
        create("Zeta")
        val alpha = create("Alpha", counting = tagged)
        blocking { kit.budgets.archive(alpha.meta.id) }
        expense(rupees = 6_500)

        val state = viewModel().state.value

        state.names { it.active } shouldBe listOf("Zeta", "Beta")
        state.names { it.archived } shouldBe listOf("Alpha")
        state.today shouldBe today
        state.active.first().progress.run {
            spent shouldBe Paise(650_000)
            status shouldBe BudgetStatus.AT_THRESHOLD
        }
    }

    @Test
    fun `an archived budget keeps its own figures, and a deleted one is in neither list`() {
        start()
        val old = create("Old")
        expense(rupees = 1_000)
        blocking { kit.budgets.archive(old.meta.id) }
        val gone = create("Gone")
        blocking { kit.budgets.delete(gone.meta.id) }

        val state = viewModel().state.value

        state.active shouldBe emptyList()
        state.archived.map { it.budget.name } shouldBe listOf("Old")
        state.archived
            .single()
            .progress.spent shouldBe Paise(100_000)
    }

    @Test
    fun `with no budgets it is loaded and both lists are empty`() {
        start()

        val state = viewModel().state.value

        state.loaded shouldBe true
        state.active shouldBe emptyList()
        state.archived shouldBe emptyList()
    }

    @Test
    fun `it knows the category of a budget over one category, for its glyph`() {
        start()
        val groceries =
            blocking {
                kit.categories.create(
                    null,
                    CategoryKind.EXPENSE,
                    CategoryDraft("Groceries", CategoryColour.OLIVE, null),
                )
            }
        create("Groceries", counting = BudgetCounting.Auto(BudgetScope(categoryIds = setOf(groceries.meta.id))))

        val state = viewModel().state.value

        state.categories[groceries.meta.id]?.name shouldBe "Groceries"
    }

    @Test
    fun `it reads the spending once at start, and again only when asked to reload`() {
        start()
        create("Groceries")
        create("Dining")
        expense(rupees = 100)

        val vm = viewModel()

        spendingReads.reads shouldBe 1

        vm.reload()
        awaitMain { spendingReads.reads == 2 }
        spendingReads.reads shouldBe 2
    }

    @Test
    fun `an unverified expense shows in the unverified part of its budget`() {
        start()
        create("Groceries")
        expense(rupees = 1_000)
        expense(rupees = 360, state = TxnState.UNVERIFIED)

        val progress =
            viewModel()
                .state.value.active
                .single()
                .progress

        progress.verified shouldBe Paise(100_000)
        progress.unverified shouldBe Paise(36_000)
    }

    @Test
    fun `reload picks up a budget added elsewhere`() {
        start()
        create("Groceries")
        val vm = viewModel()
        create("Zeta")

        vm.reload()
        awaitMain { vm.state.value.active.size == 2 }

        vm.state.value.names { it.active } shouldBe listOf("Groceries", "Zeta")
    }

    // --- actions

    @Test
    fun `archive moves the budget to archived and audits an ARCHIVE, logging nothing`() {
        start()
        val id = create("Groceries").meta.id
        val vm = viewModel()
        ShadowLog.clear()

        vm.archive(id)
        awaitMain {
            vm.state.value.archived
                .isNotEmpty()
        }

        vm.state.value.names { it.active } shouldBe emptyList()
        vm.state.value.names { it.archived } shouldBe listOf("Groceries")
        trail(id) shouldBe listOf(AuditAction.CREATE, AuditAction.ARCHIVE)
        logged() shouldBe emptyList()
    }

    @Test
    fun `unarchive brings the budget back to active and audits an UNARCHIVE`() {
        start()
        val id = create("Groceries").meta.id
        blocking { kit.budgets.archive(id) }
        val vm = viewModel()

        vm.unarchive(id)
        awaitMain {
            vm.state.value.archived
                .isEmpty()
        }

        vm.state.value.names { it.active } shouldBe listOf("Groceries")
        trail(id) shouldBe listOf(AuditAction.CREATE, AuditAction.ARCHIVE, AuditAction.UNARCHIVE)
    }

    @Test
    fun `delete removes the budget, audits a DELETE and offers an undo of that budget`() {
        start()
        val id = create("Groceries").meta.id
        blocking { kit.budgets.archive(id) }
        val vm = viewModel()

        vm.delete(id)
        awaitMain { vm.state.value.undo != null }

        vm.state.value.undo shouldBe id
        vm.state.value.names { it.archived } shouldBe emptyList()
        trail(id) shouldBe listOf(AuditAction.CREATE, AuditAction.ARCHIVE, AuditAction.DELETE)
    }

    @Test
    fun `undo restores the deleted budget, audits a RESTORE and clears the offer`() {
        start()
        val id = create("Groceries").meta.id
        blocking { kit.budgets.archive(id) }
        val vm = viewModel()
        vm.delete(id)
        awaitMain { vm.state.value.undo != null }

        vm.undo()
        awaitMain { vm.state.value.undo == null }

        vm.state.value.names { it.archived } shouldBe listOf("Groceries")
        trail(id) shouldBe
            listOf(AuditAction.CREATE, AuditAction.ARCHIVE, AuditAction.DELETE, AuditAction.RESTORE)
    }

    @Test
    fun `dismissing the offer keeps the budget deleted`() {
        start()
        val id = create("Groceries").meta.id
        val vm = viewModel()
        vm.delete(id)
        awaitMain { vm.state.value.undo != null }

        vm.dismissUndo()

        vm.state.value.undo shouldBe null
        vm.state.value.names { it.active } shouldBe emptyList()
    }

    @Test
    fun `an action on a budget that was deleted meanwhile just refreshes the list, with no error and no log`() {
        start()
        val id = create("Groceries").meta.id
        create("Zeta")
        val vm = viewModel()
        blocking { kit.budgets.delete(id) }
        ShadowLog.clear()

        vm.archive(id)
        awaitMain { vm.state.value.active.size == 1 }

        vm.state.value.failedAction shouldBe null
        logged() shouldBe emptyList()
    }

    @Test
    fun `a failing audit on archive leaves the list as it was, sets the failure and logs only the enums`() {
        start()
        val id = create("Groceries").meta.id
        val vm = viewModel()
        audit.failure = IllegalStateException("secret detail Groceries Akash")
        ShadowLog.clear()

        vm.archive(id)
        awaitMain { vm.state.value.failedAction != null }

        vm.state.value.failedAction shouldBe EntityAction.ARCHIVE
        vm.state.value.names { it.active } shouldBe listOf("Groceries")
        trail(id) shouldBe listOf(AuditAction.CREATE)
        logged() shouldBe listOf(LogEvent.EntityActionFailed(EntityKind.BUDGET, EntityAction.ARCHIVE).line())
        logged().single() shouldBe "entity_action_failed kind=BUDGET action=ARCHIVE"
        ShadowLog.getLogs().none { "Groceries" in it.msg || "secret" in it.msg } shouldBe true

        vm.failureShown()
        vm.state.value.failedAction shouldBe null
    }

    @Test
    fun `a failing delete reports DELETE, keeps the budget and offers no undo`() {
        start()
        val id = create("Groceries").meta.id
        blocking { kit.budgets.archive(id) }
        val vm = viewModel()
        audit.failure = IllegalStateException("boom")
        ShadowLog.clear()

        vm.delete(id)
        awaitMain { vm.state.value.failedAction != null }

        vm.state.value.failedAction shouldBe EntityAction.DELETE
        vm.state.value.undo shouldBe null
        vm.state.value.names { it.archived } shouldBe listOf("Groceries")
        logged().single() shouldBe "entity_action_failed kind=BUDGET action=DELETE"
    }

    @Test
    fun `a failing undo reports RESTORE, leaves the budget deleted and withdraws the offer`() {
        start()
        val id = create("Groceries").meta.id
        blocking { kit.budgets.archive(id) }
        val vm = viewModel()
        vm.delete(id)
        awaitMain { vm.state.value.undo != null }
        audit.failure = IllegalStateException("boom")
        ShadowLog.clear()

        vm.undo()
        awaitMain { vm.state.value.failedAction != null }

        vm.state.value.failedAction shouldBe EntityAction.RESTORE
        vm.state.value.undo shouldBe null
        vm.state.value.names { it.archived } shouldBe emptyList()
        logged().single() shouldBe "entity_action_failed kind=BUDGET action=RESTORE"
    }
}
