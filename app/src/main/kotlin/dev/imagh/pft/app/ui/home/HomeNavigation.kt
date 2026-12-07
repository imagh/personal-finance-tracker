package dev.imagh.pft.app.ui.home

import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.query.LedgerEntry
import dev.imagh.pft.ledger.transaction.TransactionType

/**
 * Where Home can go.
 *
 * @property onAdd opens a new transaction of the given type (the quick actions, and the empty state's Add as an
 *   expense).
 * @property onOpen opens the detail of a tapped recent entry.
 * @property onSeeAll selects the Transactions tab on this month.
 * @property onOpenBudget opens the detail of the budget behind a tapped budget page (plan D4f).
 * @property onOpenBudgets selects the Budgets tab (the Budgets quick action, plan D4h).
 */
internal class HomeNavigation(
    val onAdd: (TransactionType) -> Unit,
    val onOpen: (LedgerEntry) -> Unit,
    val onSeeAll: () -> Unit,
    val onOpenBudget: (BudgetId) -> Unit,
    val onOpenBudgets: () -> Unit,
)
