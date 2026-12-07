package dev.imagh.pft.app.ui.budgets

import androidx.lifecycle.SavedStateHandle
import dev.imagh.pft.app.data.audit.RoomAuditLog
import dev.imagh.pft.app.log.SafeLog
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.ui.transactions.NameLookups
import dev.imagh.pft.app.ui.transactions.TransactionUndo
import dev.imagh.pft.budget.Budget
import dev.imagh.pft.budget.BudgetCounting
import dev.imagh.pft.budget.BudgetDraft
import dev.imagh.pft.budget.BudgetProgressService
import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.account.AccountDraft
import dev.imagh.pft.ledger.account.AccountType
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.audit.AuditLog
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.query.LedgerEntry
import dev.imagh.pft.ledger.query.SpendingQueries
import dev.imagh.pft.ledger.query.TimeWindow
import dev.imagh.pft.ledger.transaction.LineDraft
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TxnState
import dev.imagh.pft.money.Paise
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.time.Clock
import java.time.Instant
import java.time.LocalDate

/**
 * The shared world of the budget detail's ViewModel tests: real in-memory Room through the production wiring
 * ([RoomTestKit]), a spending read that counts its calls, an audit log that can be made to fail, "today" fixed at
 * 22 Nov 2026 in Kolkata, and the helpers that seed budgets and expenses and open the detail. Not a test itself.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal abstract class BudgetDetailViewModelTestBase {
    protected val database = TestDatabase.create()
    protected val audit = FailsOnDemand(RoomAuditLog(database.auditDao()))
    protected val kit = RoomTestKit(database, auditLog = audit)
    protected val spendingReads = CountingSpending(kit.spendingQueries)
    protected val now: Clock = Clock.fixed(Instant.parse("2026-11-22T06:30:00Z"), RoomTestKit.ZONE)
    protected val today: LocalDate = LocalDate.of(2026, 11, 22)
    protected var account: AccountId? = null

    /** The same read service the app wires, over a spending read that counts how often it is asked. */
    protected val progress =
        BudgetProgressService(
            kit.runner,
            kit.budgetRepository,
            kit.budgetRevisionRepository,
            spendingReads,
            kit.categoryRepository,
        )

    @After
    fun closeDatabase() = database.close()

    protected fun <T> blocking(block: suspend () -> T): T = runBlocking { block() }

    /** A spending read that counts its calls, so "read once" is a number the test can see. */
    protected class CountingSpending(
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
    protected class FailsOnDemand(
        private val real: AuditLog,
    ) : AuditLog {
        var failure: Throwable? = null

        override suspend fun append(entry: AuditEntry) {
            failure?.let { throw it }
            real.append(entry)
        }
    }

    /** The identity and one account for expenses; call first. */
    protected fun start() {
        blocking {
            kit.initialise()
            account =
                kit.accounts
                    .create(AccountDraft("Cash", AccountType.CASH, Paise(0)))
                    .meta.id
        }
    }

    protected fun monthly(anchor: LocalDate = LocalDate.of(2026, 11, 1)) = BudgetSchedule(PeriodType.MONTHLY, anchor)

    protected fun create(
        name: String,
        limit: Long = 800_000,
        schedule: BudgetSchedule = monthly(),
        counting: BudgetCounting = BudgetCounting.Auto(),
    ): Budget = blocking { kit.budgets.create(BudgetDraft(name, schedule, Paise(limit), counting)) }

    protected fun expense(
        rupees: Long,
        at: String = "2026-11-10T06:30:00Z",
        categoryId: CategoryId? = null,
        state: TxnState = TxnState.VERIFIED,
        budgetIds: Set<BudgetId>? = null,
        title: String? = null,
    ): TransactionId =
        blocking {
            val created =
                kit.transactions.create(
                    TransactionDraft(
                        TransactionType.EXPENSE,
                        Paise(rupees * 100),
                        Instant.parse(at),
                        checkNotNull(account),
                        title = title,
                        lines = listOf(LineDraft(amount = Paise(rupees * 100), categoryId = categoryId)),
                        budgetIds = budgetIds,
                    ),
                )
            if (state != TxnState.VERIFIED) {
                kit.runner.inTransaction { kit.transactionRepository.update(created.transaction.copy(state = state)) }
            }
            created.transaction.meta.id
        }

    protected fun reads() =
        BudgetDetailReads(
            progress = progress,
            budgets = kit.budgets,
            settings = kit.settings,
            names = { NameLookups.read(kit.accounts, kit.categories, kit.tags) },
            recordNames = kit.recordNames,
            history = BudgetHistorySource(kit.auditQueries, kit.identity, kit.recordNames),
        )

    /** Opens the detail of budget [id] (a raw, untrusted id) at [period] (a raw saved start); waits until it loaded. */
    protected fun detail(
        id: String?,
        period: String? = null,
    ): BudgetDetailViewModel {
        val saved = SavedStateHandle()
        id?.let { saved["id"] = it }
        period?.let { saved["period"] = it }
        val vm = BudgetDetailViewModel(saved, reads(), TransactionUndo(kit.transactions)) { now }
        awaitMain { vm.state.value.loaded }
        savedStates[vm] = saved
        return vm
    }

    private val savedStates = mutableMapOf<BudgetDetailViewModel, SavedStateHandle>()

    /** What the ViewModel keeps in its saved state under "period": the shown period's start, as ISO text. */
    protected fun BudgetDetailViewModel.savedPeriod(): String? = savedStates.getValue(this).get<String>("period")

    /** Waits until the detail shows the period that starts on [start] (not merely until the saved state says so). */
    protected fun BudgetDetailViewModel.awaitPeriod(start: String) =
        awaitMain {
            state.value.detail
                ?.progress
                ?.period
                ?.start == LocalDate.parse(start)
        }

    protected fun logged() = ShadowLog.getLogs().filter { it.tag == SafeLog.TAG }.map { it.msg }

    protected fun trail(
        type: String,
        id: String,
    ) = blocking { kit.trailOf(type, id) }.map { it.action }

    protected fun pinned(): List<BudgetId> =
        blocking {
            dev.imagh.pft.budget.BudgetSettingKeys
                .parseHomeIds(kit.settings.get("home_budget_ids"))
        }
}
