package dev.imagh.pft.budget

import dev.imagh.pft.budget.period.BudgetPeriod
import dev.imagh.pft.budget.period.PeriodCalculator
import dev.imagh.pft.ledger.category.CategoryRepository
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.query.SpendingQueries
import dev.imagh.pft.ledger.tx.TransactionRunner
import dev.imagh.pft.ledger.validation.LedgerError
import java.time.LocalDate
import java.time.ZoneId

/** The kind of record, for errors (never a name). */
private const val BUDGET = "budget"

/**
 * The read side of budgets (plan BD4): how each budget stands in a period, for the Budgets tab, a budget's detail,
 * its past periods and Home's cards. Concrete, with no interface (one implementation); [BudgetService] keeps the
 * writes.
 *
 * **One read per call.** Each function runs in one [TransactionRunner.inTransaction] and makes at most **one**
 * [SpendingQueries.spendingBetween] over the union of the periods it needs (open-ended when any is a NONE
 * budget's), then splits the result into periods and counts each in core ([BudgetCalculator]). A call that has
 * nothing to measure (no budgets, no pins, a NONE budget's empty history) reads nothing.
 *
 * **What it refuses.** A budget whose period has no limit revision is an `IllegalStateException`
 * ([Revisions.limitFor]): the read fails closed, it never shows a zero or a guessed limit. A period that is not
 * one of the budget's own is `LedgerError.InvalidRange`, and an unknown or deleted budget is
 * `LedgerError.NotFound`; the messages carry no content.
 *
 * Nothing here logs or puts user text in an error (CLAUDE.md §3.7).
 *
 * @param runner the transaction each read runs in, so the budgets, revisions and spending agree.
 * @param budgets the budget store.
 * @param revisions the limit-revision store.
 * @param spending the uncapped read of live expenses.
 * @param categories the category tree, to expand a scoped parent category.
 */
class BudgetProgressService(
    private val runner: TransactionRunner,
    private val budgets: BudgetRepository,
    private val revisions: BudgetRevisionRepository,
    private val spending: SpendingQueries,
    private val categories: CategoryRepository,
) {
    /**
     * Every **active** budget (neither archived nor deleted) in the period shown on [today] (the one containing
     * it, else the first), in the order of [BudgetService.lists]. For the Budgets tab.
     *
     * @param zone the zone the periods' dates are read in.
     * @param includeArchived also lists the archived budgets (deleted ones never), each with its own figures, in
     *   the same order and from the same single read: the Budgets tab shows them in its Archived section. The
     *   caller tells them apart by [dev.imagh.pft.ledger.entity.EntityMeta.isArchived]. False by default.
     * @throws IllegalStateException if a budget has no limit revision for its shown period.
     */
    suspend fun overview(
        today: LocalDate,
        zone: ZoneId,
        includeArchived: Boolean = false,
    ): List<BudgetSummary> =
        runner.inTransaction {
            val listed = budgets.allLive().filter { includeArchived || it.meta.isActive }
            summaries(listed.sortedWith(BUDGET_ORDER), today, zone)
        }

    /**
     * Budget [id] in [period]: its figures, the entries that count (newest first) and whether the stepper can
     * go to a previous or a next period. An archived budget is shown; a deleted one is not.
     *
     * @param period one of the budget's own periods (as the caller got it from `PeriodCalculator`).
     * @throws LedgerError.NotFound if there is no such live budget.
     * @throws LedgerError.InvalidRange if [period] is not a period of the budget's schedule.
     * @throws IllegalStateException if the budget has no limit revision for [period].
     */
    suspend fun detail(
        id: BudgetId,
        period: BudgetPeriod,
        today: LocalDate,
        zone: ZoneId,
    ): BudgetDetail =
        runner.inTransaction {
            val budget = ownPeriod(id, period)
            val schedule = budget.schedule
            val measured = measure(listOf(Target(budget, period)), today, zone).first()
            BudgetDetail(
                budget = budget,
                progress = measured.progress,
                entries = measured.entries,
                canPrevious = PeriodCalculator.previous(schedule, period) != null,
                // The stepper never goes past the current period: a later one counts only once it has started.
                canNext = PeriodCalculator.next(schedule, period)?.let { it.start <= today } == true,
            )
        }

    /**
     * Up to [count] periods of budget [id] before [before], newest first, each with the limit that period had.
     * Fewer when the first period comes sooner; none for a CUSTOM or NONE budget (which reads nothing). A
     * past period has no daily pace.
     *
     * @throws LedgerError.NotFound if there is no such live budget.
     * @throws LedgerError.InvalidRange if [before] is not one of the budget's periods or [count] is negative.
     * @throws IllegalStateException if a listed period has no limit revision.
     */
    suspend fun history(
        id: BudgetId,
        before: BudgetPeriod,
        count: Int,
        zone: ZoneId,
    ): List<PeriodProgress> =
        runner.inTransaction {
            val budget = ownPeriod(id, before)
            val periods = PeriodCalculator.previousPeriods(budget.schedule, before, count)
            measure(periods.map { Target(budget, it) }, today = null, zone).map { PeriodProgress(it.progress) }
        }

    /**
     * The budgets in [pinned], in that order, each in the period shown on [today] (Home's cards, plan BD17). An
     * id that is unknown, deleted or archived is skipped, a repeated id gives one card, and a budget that was
     * not pinned is never added. Whatever the budget's period type or counting mode.
     *
     * @throws IllegalStateException if a pinned budget has no limit revision for its shown period.
     */
    suspend fun homeCards(
        pinned: List<BudgetId>,
        today: LocalDate,
        zone: ZoneId,
    ): List<BudgetSummary> =
        runner.inTransaction {
            val byId = budgets.allLive().associateBy { it.meta.id }
            summaries(pinned.distinct().mapNotNull { byId[it] }.filter { it.meta.isActive }, today, zone)
        }

    /** The live budget [id], once [period] is checked to be one of its own periods. */
    private suspend fun ownPeriod(
        id: BudgetId,
        period: BudgetPeriod,
    ): Budget {
        val budget = budgets.getLive(id) ?: throw LedgerError.NotFound(BUDGET)
        if (PeriodCalculator.containing(budget.schedule, period.start) != period) throw LedgerError.InvalidRange()
        return budget
    }

    private suspend fun summaries(
        list: List<Budget>,
        today: LocalDate,
        zone: ZoneId,
    ): List<BudgetSummary> =
        measure(list.map { Target(it, PeriodCalculator.shown(it.schedule, today)) }, today, zone)
            .map { BudgetSummary(it.target.budget, it.progress) }

    /**
     * Measures every target from **one** spending read over the union of their periods. [today] is for the
     * daily pace; null means no pace (a past period).
     */
    private suspend fun measure(
        targets: List<Target>,
        today: LocalDate?,
        zone: ZoneId,
    ): List<Measured> {
        if (targets.isEmpty()) return emptyList()
        val read = spending.spendingBetween(unionWindow(targets.map { it.period }, zone))
        val tree = categories.allLive()
        val revisionsOf = targets.map { it.budget.meta.id }.distinct().associateWith { revisions.forBudget(it) }
        return targets.map { target ->
            val counted = BudgetCalculator.count(target.budget, tree, read.within(target.period, zone))
            val limit = Revisions.limitFor(revisionsOf.getValue(target.budget.meta.id), target.period.start)
            Measured(target, BudgetCalculator.progress(target.budget, target.period, limit, counted, today), counted)
        }
    }
}
