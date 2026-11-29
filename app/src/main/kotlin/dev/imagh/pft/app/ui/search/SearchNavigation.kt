package dev.imagh.pft.app.ui.search

import dev.imagh.pft.ledger.query.LedgerEntry

/**
 * Where the search screen can go.
 *
 * @property onBack leaves the search (back to the Transactions tab).
 * @property onOpen opens the detail of a tapped result.
 */
internal class SearchNavigation(
    val onBack: () -> Unit,
    val onOpen: (LedgerEntry) -> Unit,
)
