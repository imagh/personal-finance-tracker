package dev.imagh.pft.budget

/**
 * The budgets a list screen shows, split in two: [active] and [archived] (kept for history). Deleted
 * budgets are in neither. Each list puts overall budgets first, then sorts by name ignoring case, then
 * by id, so the order is total and never depends on what the repository returned (plan BD9).
 */
data class BudgetLists(
    val active: List<Budget>,
    val archived: List<Budget>,
)
