package dev.imagh.pft.budget

/**
 * One budget in one period, for its detail screen (plan BD4, BD11).
 *
 * @param budget the budget.
 * @param progress its figures for the period.
 * @param entries the expenses that count in the period, newest first; their `counted` amounts add up to
 *   [BudgetProgress.spent].
 * @param canPrevious true if the schedule has an earlier period.
 * @param canNext true if the schedule has a later period that has already started (the stepper never goes
 *   past the current period).
 */
data class BudgetDetail(
    val budget: Budget,
    val progress: BudgetProgress,
    val entries: List<BudgetEntry>,
    val canPrevious: Boolean,
    val canNext: Boolean,
)
