package dev.imagh.pft.budget

import dev.imagh.pft.ledger.entity.EntityRepository
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.ids.BudgetRevisionId

/**
 * Where limit revisions are stored: [EntityRepository]'s read and write plus the one query revisions
 * need. Implemented with Room in `app` (step D3); holds no business logic.
 */
interface BudgetRevisionRepository : EntityRepository<BudgetRevision, BudgetRevisionId> {
    /**
     * Every live revision of [budgetId], in no particular order ([Revisions.limitFor] does not depend
     * on it). Revisions are never tombstoned, so this is all of them, even when the budget is deleted.
     */
    suspend fun forBudget(budgetId: BudgetId): List<BudgetRevision>
}
