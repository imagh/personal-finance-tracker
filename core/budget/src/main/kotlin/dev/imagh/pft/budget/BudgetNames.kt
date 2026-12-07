package dev.imagh.pft.budget

import dev.imagh.pft.ledger.ids.BudgetId

/**
 * The name of a budget by id, **whatever its state**: live, archived or deleted (slice D D4g). It exists for the
 * audit history and the detail of a transaction, which name the budgets a transaction was assigned to; a budget
 * deleted since must still read as its name, not as an id. It is the budget twin of the ledger's `RecordNames`
 * (which `:core:ledger` cannot extend, because a budget is not its concept). The lists and pickers do not use it
 * (they show only what can be chosen now).
 *
 * Reads only: nothing is written, logged or put in an error. An id that was never stored has no name (null).
 *
 * @param budgets the budget store.
 */
class BudgetNames(
    private val budgets: BudgetRepository,
) {
    /** The name of budget [id], or null if no such budget was ever stored. */
    suspend fun name(id: BudgetId): String? = budgets.get(id)?.name
}
