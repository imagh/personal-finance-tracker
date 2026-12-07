package dev.imagh.pft.app.data.budget

import dev.imagh.pft.app.data.common.RoomEntityRepository
import dev.imagh.pft.budget.BudgetRevision
import dev.imagh.pft.budget.BudgetRevisionRepository
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.ids.BudgetRevisionId

/** The Room implementation of core's [BudgetRevisionRepository]: the shared base plus the one revision query. */
class RoomBudgetRevisionRepository(
    private val dao: BudgetRevisionDao,
) : RoomEntityRepository<BudgetRevision, BudgetRevisionEntity, BudgetRevisionId>(
        dao,
        "budget_revision",
        BudgetRevisionMapper,
    ),
    BudgetRevisionRepository {
    override suspend fun forBudget(budgetId: BudgetId): List<BudgetRevision> =
        dao.forBudget(budgetId.value).map(BudgetRevisionMapper::toModel)
}
