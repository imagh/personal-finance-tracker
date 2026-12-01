package dev.imagh.pft.budget

import dev.imagh.pft.ledger.entity.EntityRepository
import dev.imagh.pft.ledger.ids.BudgetId

/**
 * Where budgets are stored: [EntityRepository]'s read and write plus the one query budgets need.
 * Implemented with Room in `app` (step D3); holds no business logic (the service sorts, splits and
 * checks names).
 */
interface BudgetRepository : EntityRepository<Budget, BudgetId> {
    /**
     * Every budget that is not tombstoned, archived ones included, in no particular order (the service
     * sorts, so implementations need not).
     */
    suspend fun allLive(): List<Budget>
}
