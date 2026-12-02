package dev.imagh.pft.budget

/**
 * A budget with its progress in one period: a row of the Budgets tab and a card on Home (plan BD4).
 *
 * @param budget the budget.
 * @param progress its figures for the period it is shown for.
 */
data class BudgetSummary(
    val budget: Budget,
    val progress: BudgetProgress,
)
