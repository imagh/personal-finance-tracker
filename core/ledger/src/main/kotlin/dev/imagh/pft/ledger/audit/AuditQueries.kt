package dev.imagh.pft.ledger.audit

import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.ids.TransactionId

/**
 * The read side of the audit trail for one transaction (slice C D5) or one budget (slice D D4e): the persistence
 * boundary behind the detail screens' history. Implemented with Room in `app`.
 */
interface AuditQueries {
    /**
     * Every audit entry about transaction [id] and about each of its lines, **removed lines included**
     * (their entries are history, not live data), oldest first. Ties on time are broken by the entry's
     * own id, so the order is total. Entries of any other transaction or its lines are never returned.
     * An unknown id gives an empty list.
     */
    suspend fun forTransaction(id: TransactionId): List<AuditEntry>

    /**
     * Every audit entry about budget [id] and about each of its limit revisions (plan BD1, D4e): the budget's own
     * (`budget`) and its revisions' (`budget_revision`), found through the revisions' `budget_id`, so a revision
     * is included whatever its state and the entries of a **deleted** budget are still returned. Oldest first;
     * ties on time are broken by the entry's own id, so the order is total. Entries of any other budget, or of
     * another kind of record that happens to share an id, are never returned. An unknown id gives an empty list.
     */
    suspend fun forBudget(id: BudgetId): List<AuditEntry>
}
