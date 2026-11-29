package dev.imagh.pft.app.ui.transactions

import androidx.annotation.StringRes
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.res.stringResource
import dev.imagh.pft.R
import dev.imagh.pft.app.log.EntityAction
import dev.imagh.pft.app.ui.common.UndoDeleteSnackbar
import dev.imagh.pft.app.ui.common.failureRes

/**
 * The Undo a screen offers after the detail deleted a transaction (slice C D7), shared by the Transactions tab and
 * Home so both behave the same way. It draws nothing itself: it queues the snackbars on [host].
 *
 * - **Offer.** While [Returned.deleted] holds an id the snackbar "Transaction deleted" with **Undo** is on screen for
 *   `UndoDeleteSnackbar`'s ten seconds. Undo calls [onUndo] with the id; the timeout, a swipe, or leaving the screen
 *   ends the offer and the delete stands. Every end calls [Returned.onDeletedHandled], so the id is cleared and the
 *   offer is never shown again (coming back to the screen later does not offer an Undo that has expired).
 * - **Notice.** When an Undo did not bring the transaction back ([notice]), its fixed message is shown once, then
 *   [onNoticeShown] is called.
 *
 * @param returned carries the id of the transaction just deleted (untrusted text; it is only handed back) and the
 *   callback that ends the offer.
 * @param notice why the last Undo failed, or null.
 * @param host the snackbar host state the screen's host renders.
 * @param onUndo the user tapped Undo for this id.
 * @param onNoticeShown the notice was shown.
 */
@Composable
internal fun DeletedTransactionUndo(
    returned: Returned,
    notice: UndoNotice?,
    host: SnackbarHostState,
    onUndo: (String) -> Unit,
    onNoticeShown: () -> Unit,
) {
    val deleted = returned.deleted
    val handled by rememberUpdatedState(returned.onDeletedHandled)
    UndoDeleteSnackbar(
        offer = deleted,
        message = stringResource(R.string.transaction_deleted),
        host = host,
        onUndo = {
            deleted?.let(onUndo)
            handled()
        },
        onDismissed = { handled() },
    )
    // Leaving the screen cancels the snackbar without a result: the delete stands, and the offer ends for good.
    DisposableEffect(Unit) { onDispose { handled() } }
    val message = notice?.let { stringResource(it.messageRes()) }
    LaunchedEffect(notice) {
        if (message != null) {
            host.showSnackbar(message)
            onNoticeShown()
        }
    }
}

/** The fixed message for an Undo that did not bring the transaction back. */
@StringRes
private fun UndoNotice.messageRes(): Int =
    when (this) {
        UndoNotice.REFUSED -> R.string.transaction_undo_refused
        UndoNotice.FAILED -> EntityAction.RESTORE.failureRes()
    }
