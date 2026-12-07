package dev.imagh.pft.budget

import dev.imagh.pft.money.Paise

/**
 * A budget with the limit that applies in the period it is shown for (plan BD4, BD6).
 *
 * @param budget the budget.
 * @param limit its limit for the shown period: the live revision with the latest `effectiveFrom` on or
 *   before that period's start.
 */
data class BudgetWithLimit(
    val budget: Budget,
    val limit: Paise,
)
