package dev.imagh.pft.app.ui.transactions

import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.transaction.LedgerTransaction
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.transaction.TransactionLine
import dev.imagh.pft.ledger.transaction.TransactionService
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TransferDraft
import dev.imagh.pft.ledger.transaction.TransferService

/**
 * A stored transaction as the form edits it: its items, or a transfer's two legs shown as one.
 *
 * @property transaction the transaction (a transfer's outgoing leg).
 * @property lines its live items, in their stored order (one for a plain transaction and for a transfer); each
 *   keeps its id when the form saves.
 * @property groupId a transfer's group id, or null for an expense or income.
 * @property toAccountId a transfer's destination (the incoming leg's account), or null.
 */
internal class StoredTransaction(
    val transaction: LedgerTransaction,
    val lines: List<TransactionLine>,
    val groupId: String?,
    val toAccountId: AccountId?,
)

/** What the form saves: an expense or income, or a transfer. */
internal sealed interface EditDraft {
    /** An expense or income with one item. */
    class Plain(
        val draft: TransactionDraft,
    ) : EditDraft

    /** A transfer between two accounts. */
    class Move(
        val draft: TransferDraft,
    ) : EditDraft
}

/**
 * The form's way to the transaction and transfer services: it reads the stored transaction to edit and writes
 * what the form made. One class so the ViewModel stays within the constructor-size limit. It adds no rules of
 * its own; core validates every write, and nothing here logs.
 *
 * @param transactions the expense and income service.
 * @param transfers the transfer service.
 */
internal class EditStore(
    private val transactions: TransactionService,
    private val transfers: TransferService,
) {
    /**
     * The transaction [raw] (**untrusted text**) as the form can edit it, or null when there is nothing to edit:
     * a blank, unknown or deleted id, a transfer whose other leg cannot be found, or a transaction with no live
     * item (core never stores one, so that is a corrupt row and fails closed). An itemised transaction opens with
     * all its items. A transfer opens from either leg's id. Reads are not caught: a corrupt row fails loudly.
     */
    suspend fun read(raw: String): StoredTransaction? {
        // A blank id cannot be an id (and `TransactionId` refuses it); anything else is only looked up.
        val found = if (raw.isBlank()) null else transactions.get(TransactionId(raw))
        return when {
            found == null -> null
            found.transaction.type == TransactionType.TRANSFER -> readTransfer(found.transaction)
            found.lines.isEmpty() -> null
            else -> StoredTransaction(found.transaction, found.lines, null, null)
        }
    }

    private suspend fun readTransfer(leg: LedgerTransaction): StoredTransaction? =
        leg.transferGroupId?.let { group ->
            transfers.get(group)?.let {
                val accountId = it.into.transaction.accountId
                StoredTransaction(it.out.transaction, listOf(it.out.lines.single()), group, accountId)
            }
        }

    /** Writes [draft]: a new transaction when [stored] is null, else the edit of [stored]. */
    suspend fun save(
        draft: EditDraft,
        stored: StoredTransaction?,
    ) {
        when (draft) {
            is EditDraft.Plain ->
                if (stored == null) {
                    transactions.create(draft.draft)
                } else {
                    transactions.edit(stored.transaction.meta.id, draft.draft)
                }
            is EditDraft.Move -> {
                val group = stored?.groupId
                if (group == null) transfers.create(draft.draft) else transfers.edit(group, draft.draft)
            }
        }
    }
}
