package dev.imagh.pft.budget

import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.transaction.AssignableBudgets
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.ledger.validation.Validation

/**
 * The budget side of the ledger's [AssignableBudgets] port (plan BD14, BD16): may a transaction be
 * newly assigned to these budgets? A budget can take assignments only when it is live (not deleted, not
 * archived) and counts by assignment ([CountingMode.MANUAL]); an AUTO budget counts by scope and ignores
 * assignments, so assigning to it would silently do nothing.
 *
 * It checks only what it is given: `TransactionLines` passes the **added** ids, so a budget archived or
 * deleted after it was assigned never blocks an edit. Errors name the kind of record, never an id or a
 * name (CLAUDE.md §3.7).
 *
 * @param budgets where budgets are read (tombstones included, so a deleted one is reported as such).
 */
class BudgetAssignmentCheck(
    private val budgets: BudgetRepository,
) : AssignableBudgets {
    /**
     * Checks [ids] in the order given and stops at the first refusal.
     *
     * @throws LedgerError.NotFound for an unknown budget.
     * @throws LedgerError.Deleted for a deleted one (reported before archived).
     * @throws LedgerError.Archived for an archived one (reported before the counting mode).
     * @throws LedgerError.NotAssignable for a live budget that counts by scope.
     */
    override suspend fun requireAssignable(ids: List<BudgetId>) {
        for (id in ids) {
            val budget = Validation.requireLive(budgets.get(id), BUDGET)
            if (budget.countingMode != CountingMode.MANUAL) throw LedgerError.NotAssignable()
        }
    }

    private companion object {
        /** The kind of record, for errors (never a name). */
        const val BUDGET = "budget"
    }
}
