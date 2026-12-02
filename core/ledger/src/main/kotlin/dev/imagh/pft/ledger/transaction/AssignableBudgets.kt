package dev.imagh.pft.ledger.transaction

import dev.imagh.pft.ledger.ids.BudgetId

/**
 * The one question the transaction save asks about budgets (plan BD14, BD16): may a transaction be newly
 * assigned to these budgets?
 *
 * A port that inverts a module dependency: `:core:ledger` must not depend on `:core:budget`
 * (`money <- ledger <- budget`), yet the save must refuse a bad budget reference inside its own atomic,
 * audited write. `:core:budget` implements it (`BudgetAssignmentCheck`); `:core:ledger` testFixtures have an
 * in-memory one. Only [TransactionLines] calls it.
 */
interface AssignableBudgets {
    /**
     * Returns normally when every budget in [ids] is a live, unarchived budget that counts by assignment.
     * [ids] are checked **in the order given** (the caller passes them sorted, so which refusal is reported
     * never depends on a set's order); the first one that fails is reported.
     *
     * @throws dev.imagh.pft.ledger.validation.LedgerError.NotFound (`budget`) for an unknown budget.
     * @throws dev.imagh.pft.ledger.validation.LedgerError.Deleted (`budget`) for a deleted one.
     * @throws dev.imagh.pft.ledger.validation.LedgerError.Archived (`budget`) for an archived one.
     * @throws dev.imagh.pft.ledger.validation.LedgerError.NotAssignable for a budget that counts by scope.
     */
    suspend fun requireAssignable(ids: List<BudgetId>)
}
