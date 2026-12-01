package dev.imagh.pft.budget.fakes

import dev.imagh.pft.budget.Budget
import dev.imagh.pft.budget.BudgetRepository
import dev.imagh.pft.ledger.fakes.InMemoryEntityRepository
import dev.imagh.pft.ledger.fakes.InMemoryLedgerStore
import dev.imagh.pft.ledger.ids.BudgetId

/**
 * The in-memory [BudgetRepository]: the generic fake plus the live query. [allLive] returns the rows
 * **newest first**, deliberately not in insertion order: the contract promises no order, so a service
 * test that passes only because the fake happens to return insertion order is exposed here.
 */
class InMemoryBudgetRepository(
    ledger: InMemoryLedgerStore,
) : InMemoryEntityRepository<Budget, BudgetId>(ledger, "budget"),
    BudgetRepository {
    override suspend fun allLive(): List<Budget> = rows.all().filterNot { it.meta.isDeleted }.reversed()
}
