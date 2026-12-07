package dev.imagh.pft.app.ui.budgets

/**
 * Where the budget detail can go; the route wires these to the navigation host.
 *
 * @property onBack returns to the list.
 * @property onEdit opens the budget's form (the argument is the budget's id).
 * @property onOpenTransaction opens a transaction's detail (the argument is its route id).
 * @property onNotFound the budget does not exist (unknown, deleted or malformed id): returns to the list, which says
 *   so.
 * @property onArchived the budget was archived from here: returns to the list, where it now sits under Archived.
 */
internal class BudgetDetailNavigation(
    val onBack: () -> Unit,
    val onEdit: (String) -> Unit,
    val onOpenTransaction: (String) -> Unit,
    val onNotFound: () -> Unit,
    val onArchived: () -> Unit,
)
