package dev.imagh.pft.budget

import dev.imagh.pft.budget.period.BudgetPeriod

/**
 * One past period of a budget with its figures, a row of the detail screen's "Past periods" (plan BD4).
 *
 * @param progress the figures; its limit is the one that applied to that period.
 */
data class PeriodProgress(
    val progress: BudgetProgress,
) {
    /** The period the figures are for. */
    val period: BudgetPeriod get() = progress.period
}
