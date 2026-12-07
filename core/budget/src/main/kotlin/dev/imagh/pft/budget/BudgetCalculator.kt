package dev.imagh.pft.budget

import dev.imagh.pft.budget.period.BudgetPeriod
import dev.imagh.pft.ledger.category.Category
import dev.imagh.pft.ledger.category.CategoryTree
import dev.imagh.pft.ledger.query.LedgerEntry
import dev.imagh.pft.ledger.transaction.TxnState
import dev.imagh.pft.money.Paise
import java.time.LocalDate

private const val BPS_PER_WHOLE = 10_000L

/** The most spent can be, in multiples of the limit, before [BudgetCalculator.usedBps] reads its cap. */
private const val CAP_MULTIPLE = BudgetLimits.MAX_USED_BPS / BPS_PER_WHOLE

/**
 * What a budget counts and how it stands (plan BD7, BD8, BD15): pure functions over values, no I/O, no zone
 * and no floating point. Money is paise, percentages are basis points, every sum is exact (`Paise.plus`
 * throws rather than wraps).
 *
 * **Counting** is one exhaustive rule per mode (see [count]); **progress** is the arithmetic over what was
 * counted (see [progress]). The service decides *which* entries are given (those inside the period); this
 * object never looks at a date.
 */
object BudgetCalculator {
    /**
     * What [budget] counts of [entries], newest first.
     *
     * - **AUTO, overall:** each entry's whole amount, once.
     * - **AUTO, selected:** the sum of the entry's lines whose category is in the scope (a scoped parent covers
     *   its sub-categories, archived ones too) **or** that carry a scoped tag; a line counts at most once.
     * - **MANUAL:** the entry's whole amount if it was assigned to this budget, else nothing. It never reads a
     *   scope (it has none), so a MANUAL budget with no assignments counts nothing, never everything.
     *
     * An entry with nothing counted is left out. The order is by `occurredAt` descending, then transaction id
     * ascending, whatever order [entries] came in.
     *
     * @param categories the live categories (archived included), to find a scoped parent's sub-categories.
     * @param entries live expenses only, as the spending read returns them.
     */
    fun count(
        budget: Budget,
        categories: List<Category>,
        entries: List<LedgerEntry.Single>,
    ): List<BudgetEntry> {
        val counter: (LedgerEntry.Single) -> Paise =
            when (val counting = budget.counting) {
                is BudgetCounting.Auto -> autoCounter(counting.scope, categories)
                BudgetCounting.Manual -> manualCounter(budget)
            }
        return entries
            .mapNotNull { e -> counter(e).takeIf { it.value > 0 }?.let { BudgetEntry(e, it) } }
            .sortedWith(NEWEST_FIRST)
    }

    /**
     * The figures of [budget] for [period], given what it [counted] there and the [limit] that applied.
     * [today] is used for the daily pace only: null means "no pace" (a past period read without a date).
     *
     * @throws IllegalStateException if [limit] is not above zero: a revision can never be, so stored data is
     *   damaged and the read fails closed.
     * @throws ArithmeticException if a sum does not fit in a `Long` (never wraps).
     */
    fun progress(
        budget: Budget,
        period: BudgetPeriod,
        limit: Paise,
        counted: List<BudgetEntry>,
        today: LocalDate?,
    ): BudgetProgress {
        check(limit.value > 0) { "A budget limit must be above zero" }
        val verified = counted.sumOf(TxnState.VERIFIED)
        val unverified = counted.sumOf(TxnState.UNVERIFIED)
        val spent = verified + unverified
        val remaining = limit - spent
        val threshold = thresholdAmount(limit, budget.alertThresholdBps)
        return BudgetProgress(
            period = period,
            limit = limit,
            spent = spent,
            verified = verified,
            unverified = unverified,
            remaining = remaining,
            usedBps = usedBps(spent, limit),
            thresholdAmount = threshold,
            status = statusOf(spent, limit, threshold),
            dailyPace = today?.let { DailyPace.of(period, remaining, it) },
        )
    }

    /**
     * [spent] as basis points of [limit], floored and capped at [BudgetLimits.MAX_USED_BPS]. For display only.
     * The cap is taken **before** multiplying, from ten times the limit on, so a huge spend cannot overflow.
     * [limit] must be above zero.
     */
    fun usedBps(
        spent: Paise,
        limit: Paise,
    ): Int {
        if (spent.value / limit.value >= CAP_MULTIPLE) return BudgetLimits.MAX_USED_BPS
        return (Math.multiplyExact(spent.value, BPS_PER_WHOLE) / limit.value).toInt()
    }

    /** The alert threshold as an amount: `limit × alertThresholdBps / 10,000`, **rounded up** to a whole paisa. */
    fun thresholdAmount(
        limit: Paise,
        alertThresholdBps: Int,
    ): Paise = Paise(-Math.floorDiv(-Math.multiplyExact(limit.value, alertThresholdBps.toLong()), BPS_PER_WHOLE))

    private fun statusOf(
        spent: Paise,
        limit: Paise,
        threshold: Paise,
    ): BudgetStatus =
        when {
            spent > limit -> BudgetStatus.OVER
            spent >= threshold -> BudgetStatus.AT_THRESHOLD
            else -> BudgetStatus.UNDER
        }

    private val NEWEST_FIRST: Comparator<BudgetEntry> =
        compareByDescending<BudgetEntry> { it.entry.transaction.occurredAt }
            .thenBy { it.entry.transaction.meta.id.value }
}

/** The counted amounts of the entries whose transaction is in [state], added exactly. */
private fun List<BudgetEntry>.sumOf(state: TxnState): Paise =
    filter { it.entry.transaction.state == state }.fold(Paise.ZERO) { sum, e -> sum + e.counted }

/** Counts a scope: the whole amount if it is overall, else the matching lines. */
private fun autoCounter(
    scope: BudgetScope,
    categories: List<Category>,
): (LedgerEntry.Single) -> Paise {
    if (scope.isOverall) return { it.transaction.amount }
    val wanted = CategoryTree.withChildren(categories, scope.categoryIds)
    return { entry ->
        entry.lines
            .filter { line -> line.categoryId in wanted || line.tagIds.any { it in scope.tagIds } }
            .fold(Paise.ZERO) { sum, line -> sum + line.amount }
    }
}

/** Counts the whole amount of an entry assigned to [budget], and nothing of any other. */
private fun manualCounter(budget: Budget): (LedgerEntry.Single) -> Paise =
    { entry -> if (budget.meta.id in entry.transaction.budgetIds) entry.transaction.amount else Paise.ZERO }
