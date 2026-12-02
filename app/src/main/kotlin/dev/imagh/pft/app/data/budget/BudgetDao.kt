package dev.imagh.pft.app.data.budget

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import dev.imagh.pft.app.data.common.BaseDao

/**
 * Reads and writes for `budget` and its two scope join tables `budget_category` and `budget_tag`;
 * inserts and updates of the budget row come from [BaseDao]. No logic:
 * [RoomBudgetRepository] makes a budget and its scope rows one unit, and core decides the rules.
 */
@Dao
interface BudgetDao : BaseDao<BudgetEntity> {
    @Query("SELECT * FROM budget WHERE id = :id")
    override suspend fun byId(id: String): BudgetEntity?

    /** Every budget row that is not a tombstone, archived ones included, in no particular order. */
    @Query("SELECT * FROM budget WHERE deleted_at IS NULL")
    suspend fun allLive(): List<BudgetEntity>

    /** The category rows of the given budgets, in no particular order. */
    @Query("SELECT * FROM budget_category WHERE budget_id IN (:budgetIds)")
    suspend fun categoriesOf(budgetIds: List<String>): List<BudgetCategoryEntity>

    /** The tag rows of the given budgets, in no particular order. */
    @Query("SELECT * FROM budget_tag WHERE budget_id IN (:budgetIds)")
    suspend fun tagsOf(budgetIds: List<String>): List<BudgetTagEntity>

    /** Adds category rows; fails (rolling the surrounding transaction back) on an unknown budget or category. */
    @Insert
    suspend fun insertCategories(rows: List<BudgetCategoryEntity>)

    /** Adds tag rows; fails (rolling the surrounding transaction back) on an unknown budget or tag. */
    @Insert
    suspend fun insertTags(rows: List<BudgetTagEntity>)

    /** Removes every category row of [budgetId]: a budget's scope is replaced as a set, never tombstoned. */
    @Query("DELETE FROM budget_category WHERE budget_id = :budgetId")
    suspend fun deleteCategoriesOf(budgetId: String)

    /** Removes every tag row of [budgetId]: a budget's scope is replaced as a set, never tombstoned. */
    @Query("DELETE FROM budget_tag WHERE budget_id = :budgetId")
    suspend fun deleteTagsOf(budgetId: String)
}
