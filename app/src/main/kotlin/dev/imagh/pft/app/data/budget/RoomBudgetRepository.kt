package dev.imagh.pft.app.data.budget

import dev.imagh.pft.budget.Budget
import dev.imagh.pft.budget.BudgetRepository
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.tx.TransactionRunner

/**
 * The Room implementation of core's [BudgetRepository]. A budget is three kinds of rows: its `budget`
 * row and, for an AUTO `SELECTED` budget, one `budget_category` row per scoped category and one
 * `budget_tag` row per scoped tag. This repository writes them all **in one Room transaction**
 * ([runner]; it nests inside the service's own), so a bad scope id leaves neither the budget nor a
 * partial scope behind, even when the repository is used outside a service transaction. [update]
 * replaces the scope: it deletes the budget's join rows and inserts the new ones, because join rows are
 * not entities (the audited `category_ids`/`tag_ids` diff is the record of the change, data-model.md).
 *
 * It does not extend `RoomEntityRepository`: the shared base maps one row to one model, and a budget
 * needs its scope to be complete. It keeps the base's no-row guard, [update] failing when no row matched,
 * with a message that names the kind only.
 *
 * Holds no business logic: the scope references, the name rules and the scope shape are core's.
 */
class RoomBudgetRepository(
    private val dao: BudgetDao,
    private val runner: TransactionRunner,
) : BudgetRepository {
    override val entityType = "budget"

    override suspend fun get(id: BudgetId): Budget? = dao.byId(id.value)?.let { withScope(listOf(it)).single() }

    override suspend fun getLive(id: BudgetId): Budget? = get(id)?.takeUnless { it.meta.isDeleted }

    override suspend fun insert(entity: Budget) {
        runner.inTransaction {
            dao.insert(BudgetMapper.toRow(entity))
            insertScope(entity)
        }
    }

    override suspend fun update(entity: Budget) {
        runner.inTransaction {
            // The message names the kind only, never the id or any value.
            check(dao.update(BudgetMapper.toRow(entity)) == 1) { "No stored $entityType to update" }
            dao.deleteCategoriesOf(entity.meta.id.value)
            dao.deleteTagsOf(entity.meta.id.value)
            insertScope(entity)
        }
    }

    override suspend fun allLive(): List<Budget> = withScope(dao.allLive())

    private suspend fun insertScope(budget: Budget) {
        if (budget.categoryIds.isNotEmpty()) {
            dao.insertCategories(budget.categoryIds.map { BudgetCategoryEntity(budget.meta.id.value, it.value) })
        }
        if (budget.tagIds.isNotEmpty()) {
            dao.insertTags(budget.tagIds.map { BudgetTagEntity(budget.meta.id.value, it.value) })
        }
    }

    /** [rows] as budgets, each with its scope ids read in one query per join table (never one per budget). */
    private suspend fun withScope(rows: List<BudgetEntity>): List<Budget> {
        if (rows.isEmpty()) return emptyList()
        val ids = rows.map { it.meta.id }
        val categoriesByBudget = dao.categoriesOf(ids).groupBy({ it.budgetId }, { CategoryId(it.categoryId) })
        val tagsByBudget = dao.tagsOf(ids).groupBy({ it.budgetId }, { TagId(it.tagId) })
        return rows.map { row ->
            BudgetMapper.toModel(
                row,
                categoriesByBudget[row.meta.id].orEmpty().toSet(),
                tagsByBudget[row.meta.id].orEmpty().toSet(),
            )
        }
    }
}
