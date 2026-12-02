package dev.imagh.pft.budget

import dev.imagh.pft.budget.period.BudgetPeriod
import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.ledger.account.Account
import dev.imagh.pft.ledger.account.AccountDraft
import dev.imagh.pft.ledger.account.AccountType
import dev.imagh.pft.ledger.category.Category
import dev.imagh.pft.ledger.fakes.InMemorySpendingQueries
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.query.LedgerEntry
import dev.imagh.pft.ledger.query.SpendingQueries
import dev.imagh.pft.ledger.query.TimeWindow
import dev.imagh.pft.ledger.transaction.LedgerTransaction
import dev.imagh.pft.ledger.transaction.LineDraft
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.transaction.TransactionLines
import dev.imagh.pft.ledger.transaction.TransactionService
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TransferDraft
import dev.imagh.pft.money.Paise
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** A spending read that remembers every window it was asked for, so a test can count and inspect the reads. */
internal class RecordingSpending(
    private val inner: SpendingQueries,
) : SpendingQueries {
    val windows = mutableListOf<TimeWindow>()

    override suspend fun spendingBetween(window: TimeWindow): List<LedgerEntry.Single> {
        windows += window
        return inner.spendingBetween(window)
    }
}

/**
 * The wiring of the read service's tests: the budget fixture, a real [TransactionService] whose budget check is
 * the real [BudgetAssignmentCheck] (so a MANUAL assignment is made the way the app makes it), the in-memory
 * spending read behind a [RecordingSpending], and one cash account. Time is UTC unless a test says otherwise.
 */
internal class ProgressFixture {
    val f = BudgetFixture()
    val kit = f.kit
    val reads = RecordingSpending(InMemorySpendingQueries(kit.transactionRepository, kit.transactionLineRepository))
    val service =
        BudgetProgressService(kit.store, f.budgetRepository, f.revisionRepository, reads, kit.categoryRepository)
    private val lines =
        TransactionLines(
            kit.writer,
            kit.transactionLineRepository,
            kit.categoryRepository,
            kit.tagRepository,
            kit.ids,
            BudgetAssignmentCheck(f.budgetRepository),
        )
    val transactions =
        TransactionService(kit.store, kit.writer, kit.transactionRepository, lines, kit.accountRepository, kit.ids)
    lateinit var account: Account
        private set

    /** First-run setup and one cash account; call once at the start of a test. */
    suspend fun start(): ProgressFixture {
        kit.initialise()
        account = kit.accounts.create(AccountDraft("Cash", AccountType.CASH, Paise(0)))
        return this
    }

    /** A noon-UTC instant on [date]. */
    fun noon(date: LocalDate): Instant = date.atTime(12, 0).toInstant(ZoneOffset.UTC)

    /**
     * An expense of [amount] paise on [date], one line in [category] (none by default). [budgets] null leaves
     * assignments out; a set assigns them (MANUAL budgets only).
     */
    suspend fun expense(
        date: LocalDate,
        amount: Long,
        category: Category? = null,
        budgets: Set<BudgetId>? = null,
        at: Instant = noon(date),
    ): LedgerTransaction =
        transactions
            .create(
                TransactionDraft(
                    type = TransactionType.EXPENSE,
                    amount = Paise(amount),
                    occurredAt = at,
                    accountId = account.meta.id,
                    lines = listOf(LineDraft(amount = Paise(amount), categoryId = category?.meta?.id)),
                    budgetIds = budgets,
                ),
            ).transaction

    /** An income of [amount] paise on [date]. */
    suspend fun income(
        date: LocalDate,
        amount: Long,
    ): LedgerTransaction =
        transactions
            .create(
                TransactionDraft(
                    type = TransactionType.INCOME,
                    amount = Paise(amount),
                    occurredAt = noon(date),
                    accountId = account.meta.id,
                    lines = listOf(LineDraft(amount = Paise(amount), categoryId = null)),
                ),
            ).transaction

    /** A transfer of [amount] paise on [date] from the cash account to a second one. */
    suspend fun transfer(
        date: LocalDate,
        amount: Long,
    ) {
        val other = kit.accounts.create(AccountDraft("Bank", AccountType.BANK, Paise(0)))
        kit.transfers.create(TransferDraft(account.meta.id, other.meta.id, Paise(amount), noon(date)))
    }

    /** A MANUAL budget (monthly from 1 Nov 2026 unless a schedule is given), limit Rs 8,000. */
    suspend fun manual(
        name: String = "Goa trip",
        schedule: BudgetSchedule = f.monthly(),
    ): Budget = f.service.create(f.draft(name = name, schedule = schedule, counting = BudgetCounting.Manual))

    /** Today for most tests: 20 Nov 2026. */
    val today: LocalDate = LocalDate.of(2026, 11, 20)

    /** The 1 to 30 Nov 2026 period. */
    val november = BudgetPeriod(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30))
}
