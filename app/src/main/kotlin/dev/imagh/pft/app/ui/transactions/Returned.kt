package dev.imagh.pft.app.ui.transactions

/**
 * What the detail or the edit form left for the screen underneath (the Transactions tab or Home) in that entry's
 * saved state, and how the screen says it is done with it. One value so the routes stay within the parameter limit.
 *
 * @property notFound true while a "That transaction no longer exists" message is waiting to be shown.
 * @property onNotFoundShown the message was shown; the caller clears [notFound].
 * @property deleted the id of the transaction just deleted (untrusted text), or null; the screen offers Undo.
 * @property onDeletedHandled the Undo offer ended (any way); the caller clears [deleted].
 */
internal class Returned(
    val notFound: Boolean,
    val onNotFoundShown: () -> Unit,
    val deleted: String?,
    val onDeletedHandled: () -> Unit,
)
