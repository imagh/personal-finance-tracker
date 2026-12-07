package dev.imagh.pft.app.ui.budgets

import dev.imagh.pft.ledger.ids.BudgetId

/**
 * What the Budgets list can do; the route wires these to the ViewModel and to navigation.
 *
 * @property archive archives an active budget.
 * @property unarchive makes an archived budget active again.
 * @property delete deletes an archived budget (with an Undo): an active budget is archived first.
 * @property add opens the create form: the add button (and the empty state's), or null to draw neither (a screen
 *   that does not navigate, so a control that would do nothing is never drawn).
 * @property edit opens a budget's edit form from its row's menu ("Edit"), or null to offer none.
 * @property open opens a budget's detail when its row is tapped, or null for rows that are not tappable (a screen that
 *   does not navigate: a control that would do nothing is never drawn).
 */
class BudgetsActions(
    val archive: (BudgetId) -> Unit,
    val unarchive: (BudgetId) -> Unit,
    val delete: (BudgetId) -> Unit,
    val add: (() -> Unit)? = null,
    val edit: ((BudgetId) -> Unit)? = null,
    val open: ((BudgetId) -> Unit)? = null,
)

/**
 * Where the Budgets list can go; the route wires these to the navigation host. There is no "back": the list is the
 * Budgets tab's root, reached from the tab bar.
 *
 * @property add opens the create form.
 * @property edit opens a budget's edit form.
 * @property open opens a budget's detail.
 */
class BudgetsNavigation(
    val add: () -> Unit,
    val edit: (BudgetId) -> Unit,
    val open: (BudgetId) -> Unit,
)
