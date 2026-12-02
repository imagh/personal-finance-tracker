package dev.imagh.pft.budget

import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.category.Category
import dev.imagh.pft.ledger.category.CategoryColour
import dev.imagh.pft.ledger.category.CategoryKind
import dev.imagh.pft.ledger.entity.EntityMeta
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.DeviceId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.ids.TransactionLineId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.ledger.query.LedgerEntry
import dev.imagh.pft.ledger.transaction.Direction
import dev.imagh.pft.ledger.transaction.LedgerTransaction
import dev.imagh.pft.ledger.transaction.TransactionLine
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TxnSource
import dev.imagh.pft.ledger.transaction.TxnState
import dev.imagh.pft.money.Paise
import java.time.Instant
import java.time.LocalDate

/*
 * Hand-built values for the pure calculator tests: no repositories, no services, so each test shows exactly
 * the entries and the scope it is about. Ids are plain strings the test chooses.
 */

private val created = Instant.parse("2026-11-01T00:00:00Z")

/** A budget with the given counting; monthly from 1 Nov 2026 unless told otherwise. */
internal fun budgetOf(
    counting: BudgetCounting = BudgetCounting.Auto(),
    id: String = "b-1",
    schedule: BudgetSchedule = BudgetSchedule(PeriodType.MONTHLY, LocalDate.of(2026, 11, 1)),
    thresholdBps: Int = BudgetLimits.DEFAULT_ALERT_THRESHOLD_BPS,
) = Budget(
    EntityMeta(BudgetId(id), created, created, UserId("u"), DeviceId("d")),
    "Test",
    schedule,
    counting,
    thresholdBps,
)

/** An AUTO budget over the given categories and tags (both empty is overall). */
internal fun scoped(
    categories: Set<String> = emptySet(),
    tags: Set<String> = emptySet(),
) = budgetOf(BudgetCounting.Auto(BudgetScope(categories.map(::CategoryId).toSet(), tags.map(::TagId).toSet())))

/** A category; a [parent] makes it a sub-category. Only its id and parent matter to counting. */
internal fun category(
    id: String,
    parent: String? = null,
) = Category(
    meta = EntityMeta(CategoryId(id), created, created, UserId("u"), DeviceId("d")),
    parentId = parent?.let(::CategoryId),
    kind = CategoryKind.EXPENSE,
    name = id,
    colour = CategoryColour.CORAL,
    iconKey = null,
    sortOrder = 0,
    systemKey = null,
)

/** One line spec for [entry]: its amount in paise, category and tags. */
internal data class L(
    val amount: Long,
    val category: String? = null,
    val tags: Set<String> = emptySet(),
)

/**
 * An expense entry. Without [lines] it has one uncategorised line for the whole [amount]; with them the
 * lines must add up to [amount] (the test says what it means).
 */
internal fun entry(
    id: String,
    amount: Long,
    at: Instant = Instant.parse("2026-11-10T06:00:00Z"),
    state: TxnState = TxnState.VERIFIED,
    budgets: Set<String> = emptySet(),
    lines: List<L> = listOf(L(amount)),
): LedgerEntry.Single {
    val transaction =
        LedgerTransaction(
            meta = EntityMeta(TransactionId(id), created, created, UserId("u"), DeviceId("d")),
            type = TransactionType.EXPENSE,
            direction = Direction.OUT,
            amount = Paise(amount),
            occurredAt = at,
            accountId = AccountId("a-1"),
            title = null,
            description = null,
            state = state,
            source = TxnSource.MANUAL,
            bankRef = null,
            sourceMessageId = null,
            accountFragment = null,
            transferGroupId = null,
            budgetIds = budgets.map(::BudgetId).toSet(),
        )
    val rows =
        lines.mapIndexed { index, l ->
            TransactionLine(
                meta = EntityMeta(TransactionLineId("$id-l$index"), created, created, UserId("u"), DeviceId("d")),
                transactionId = transaction.meta.id,
                position = index + 1,
                amount = Paise(l.amount),
                categoryId = l.category?.let(::CategoryId),
                note = null,
                tagIds = l.tags.map(::TagId).toSet(),
            )
        }
    return LedgerEntry.Single(transaction, rows)
}

/** What a list of counted entries counts in total. */
internal fun List<BudgetEntry>.total(): Long = sumOf { it.counted.value }
