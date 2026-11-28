package dev.imagh.pft.app.ui.home

import dev.imagh.pft.ledger.query.LedgerEntry
import dev.imagh.pft.ledger.transaction.TransactionType

/**
 * Where Home can go.
 *
 * @property onAdd opens a new transaction of the given type (the quick actions, and the empty state's Add as an
 *   expense).
 * @property onOpen opens the edit form for a tapped recent entry.
 * @property onSeeAll selects the Transactions tab on this month.
 */
internal class HomeNavigation(
    val onAdd: (TransactionType) -> Unit,
    val onOpen: (LedgerEntry) -> Unit,
    val onSeeAll: () -> Unit,
)
