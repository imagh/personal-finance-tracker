package dev.imagh.pft.app.data.budget

import androidx.room.Dao
import androidx.room.Query
import dev.imagh.pft.app.data.common.BaseDao

/**
 * Reads for `budget_revision`; inserts and updates come from [BaseDao]. No logic: `Revisions.limitFor`
 * in core picks the revision that applies, so this needs no order.
 */
@Dao
interface BudgetRevisionDao : BaseDao<BudgetRevisionEntity> {
    @Query("SELECT * FROM budget_revision WHERE id = :id")
    override suspend fun byId(id: String): BudgetRevisionEntity?

    /**
     * Every revision of [budgetId] that is not a tombstone, in no particular order. Revisions are never
     * tombstoned, so this is all of them, even when the budget is deleted.
     */
    @Query("SELECT * FROM budget_revision WHERE budget_id = :budgetId AND deleted_at IS NULL")
    suspend fun forBudget(budgetId: String): List<BudgetRevisionEntity>
}
