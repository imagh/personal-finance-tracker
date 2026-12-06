package dev.imagh.pft.app.ui.budgets

/**
 * What the budget form can do; the route wires these to the ViewModel.
 *
 * @property onChange applies one edit of a field (see [BudgetEditChange]).
 * @property save Save was tapped.
 */
class BudgetEditActions(
    val onChange: (BudgetEditChange) -> Unit,
    val save: () -> Unit,
)

/**
 * Where the budget form can go; the route wires these to the navigation host.
 *
 * @property done called once when the budget is saved.
 * @property notFound called once when the budget asked for does not exist (or vanished); the caller leaves a flag
 *   for the list and pops.
 * @property back called when Back is tapped.
 */
class BudgetEditNavigation(
    val done: () -> Unit,
    val notFound: () -> Unit,
    val back: () -> Unit,
)
