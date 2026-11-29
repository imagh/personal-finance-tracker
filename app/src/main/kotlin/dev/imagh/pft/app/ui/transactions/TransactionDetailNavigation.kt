package dev.imagh.pft.app.ui.transactions

/**
 * Where the detail can go.
 *
 * @property onBack leaves the screen.
 * @property onEdit opens the edit form for a transaction id.
 * @property onSplit opens the edit form with its items section for a transaction id.
 * @property onNotFound leaves because the transaction no longer exists; the screen underneath says so.
 * @property onDeleted leaves after a delete, handing the deleted id to the screen underneath, which offers Undo.
 */
internal class TransactionDetailNavigation(
    val onBack: () -> Unit,
    val onEdit: (String) -> Unit,
    val onSplit: (String) -> Unit,
    val onNotFound: () -> Unit,
    val onDeleted: (String) -> Unit,
)
