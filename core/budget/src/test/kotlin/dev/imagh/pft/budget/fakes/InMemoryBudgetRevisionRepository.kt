package dev.imagh.pft.budget.fakes

import dev.imagh.pft.budget.BudgetRevision
import dev.imagh.pft.budget.BudgetRevisionRepository
import dev.imagh.pft.ledger.fakes.InMemoryEntityRepository
import dev.imagh.pft.ledger.fakes.InMemoryLedgerStore
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.ids.BudgetRevisionId

/**
 * The in-memory [BudgetRevisionRepository]: the generic fake plus the per-budget query, newest first
 * (not insertion order, as the contract promises none).
 */
class InMemoryBudgetRevisionRepository(
    ledger: InMemoryLedgerStore,
) : InMemoryEntityRepository<BudgetRevision, BudgetRevisionId>(ledger, "budget_revision"),
    BudgetRevisionRepository {
    override suspend fun forBudget(budgetId: BudgetId): List<BudgetRevision> =
        rows.all().filter { it.budgetId == budgetId && !it.meta.isDeleted }.reversed()
}
