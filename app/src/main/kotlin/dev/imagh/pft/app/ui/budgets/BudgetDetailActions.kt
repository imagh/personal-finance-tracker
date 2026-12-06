package dev.imagh.pft.app.ui.budgets

/**
 * What the budget detail can do; the route wires these to the ViewModel and to navigation.
 *
 * @property onBack goes back to the list.
 * @property onStep moves the stepper (a chevron, a swipe or a past period's row).
 * @property onArchive archives the budget (an active budget's bottom bar).
 * @property onUnarchive makes an archived budget active again.
 * @property onShowOnHome pins (true) or unpins (false) the budget on Home (the overflow menu).
 * @property onEdit opens the budget's form, or null to draw no Edit (a screen that cannot navigate: a control that
 *   does nothing is never drawn).
 * @property onOpenTransaction opens a transaction's detail by its route id, or null to draw untappable rows.
 */
internal class BudgetDetailActions(
    val onBack: () -> Unit,
    val onStep: (PeriodStep) -> Unit,
    val onArchive: () -> Unit,
    val onUnarchive: () -> Unit,
    val onShowOnHome: (Boolean) -> Unit,
    val onEdit: (() -> Unit)? = null,
    val onOpenTransaction: ((String) -> Unit)? = null,
)
