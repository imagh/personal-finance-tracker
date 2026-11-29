package dev.imagh.pft.app.ui.transactions

/**
 * What the detail screen can do; the route wires these to the ViewModel and to navigation.
 *
 * @property onBack leaves the screen.
 * @property onEdit opens the edit form.
 * @property onSplit opens the edit form with its items section (only offered for a single-item transaction).
 * @property onVerify marks the transaction verified (only offered when it is unverified).
 * @property onDelete deletes the transaction.
 */
internal class DetailActions(
    val onBack: () -> Unit,
    val onEdit: () -> Unit,
    val onSplit: () -> Unit,
    val onVerify: () -> Unit,
    val onDelete: () -> Unit,
)
