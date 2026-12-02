package dev.imagh.pft.app.ui.budgets

import dev.imagh.pft.ledger.ids.BudgetId

/**
 * What the Budgets list can do; the route wires these to the ViewModel and to navigation.
 *
 * @property archive archives an active budget.
 * @property unarchive makes an archived budget active again.
 * @property delete deletes an archived budget (with an Undo): an active budget is archived first.
 */
class BudgetsActions(
    val archive: (BudgetId) -> Unit,
    val unarchive: (BudgetId) -> Unit,
    val delete: (BudgetId) -> Unit,
)
