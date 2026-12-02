package dev.imagh.pft.budget

import dev.imagh.pft.ledger.validation.Validation

/**
 * The order budgets are listed in (plan BD9), shared by [BudgetService.lists] and
 * [BudgetProgressService.overview]: overall budgets first (`false` sorts first), then by name ignoring case,
 * then by id (time-ordered). Total, so it never depends on what a repository returned.
 */
internal val BUDGET_ORDER: Comparator<Budget> =
    compareBy<Budget>({ !it.isOverall }, { Validation.nameKey(it.name) }, { it.meta.id.value })
