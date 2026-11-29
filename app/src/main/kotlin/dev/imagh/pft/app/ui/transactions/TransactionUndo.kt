package dev.imagh.pft.app.ui.transactions

import dev.imagh.pft.app.log.EntityAction
import dev.imagh.pft.app.log.EntityKind
import dev.imagh.pft.app.log.LogEvent
import dev.imagh.pft.app.log.SafeLog
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.transaction.TransactionService
import dev.imagh.pft.ledger.validation.LedgerError
import kotlinx.coroutines.CancellationException

/** Why an Undo did not bring a transaction back; each has its own fixed message. */
internal enum class UndoNotice {
    /** An account, category or tag it uses was deleted meanwhile: core refused the restore, nothing was written. */
    REFUSED,

    /** Something unexpected failed; nothing was written and the user may try again. */
    FAILED,
}

/**
 * Undo of a transaction delete (slice C D7, D10), shared by the two screens the detail returns to (the
 * Transactions tab and Home): the delete happens on the detail, the Undo on the screen it pops to.
 *
 * - **Restore** goes through [TransactionService.restore] (an audited RESTORE; a transfer restores both legs).
 * - **A refused restore** ([LedgerError.Deleted]: an account, category or tag it uses was deleted meanwhile) is an
 *   answer, not an error: [UndoNotice.REFUSED], nothing logged.
 * - **Anything else** unexpected is [UndoNotice.FAILED] and logs one enum-only
 *   `entity_action_failed kind=TRANSACTION action=RESTORE` line; a cancellation is rethrown. Never an id, title,
 *   note or amount, and never the exception.
 * - **The id is untrusted text** (it crossed navigation): a blank one has nothing to restore.
 *
 * @param transactions the transaction service.
 */
internal class TransactionUndo(
    private val transactions: TransactionService,
) {
    /** Restores the transaction [raw]; returns why it could not be, or null when it is back (or nothing to restore). */
    suspend fun restore(raw: String): UndoNotice? {
        if (raw.isBlank()) return null
        return try {
            transactions.restore(TransactionId(raw))
            null
        } catch (_: LedgerError.Deleted) {
            UndoNotice.REFUSED
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Deliberately broad: whatever went wrong, the user can retry, and the restore is one audited
            // transaction so nothing partial exists. The exception is dropped on purpose (SEC-5).
            SafeLog.event(LogEvent.EntityActionFailed(EntityKind.TRANSACTION, EntityAction.RESTORE))
            UndoNotice.FAILED
        }
    }
}
