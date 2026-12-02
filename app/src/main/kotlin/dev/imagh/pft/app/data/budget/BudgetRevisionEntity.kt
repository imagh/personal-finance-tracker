package dev.imagh.pft.app.data.budget

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import dev.imagh.pft.app.data.common.MetaColumns

/**
 * Table `budget_revision` (schema v7, plan §4, BD6): one row per `(budget, effective date)`, the Room
 * twin of core's `BudgetRevision`. It holds the limit that applies to a budget from a date on, so
 * editing the limit never rewrites a past period.
 *
 * - `effective_from` is ISO `yyyy-MM-dd` text; `limit_amount` is positive paise (the `> 0` rule lives in
 *   core and in [BudgetRevisionMapper], not a `CHECK`).
 * - A foreign key to `budget` with no `onDelete` action (a deleted budget keeps its revisions), the
 *   [Index] Room requires for it, and an index on `(budget_id, effective_from)` for the limit lookup.
 *
 * The meta columns are embedded, and [Entity.primaryKeys] names `id` (deterministic, BD6: a second edit
 * in the same period updates the same row).
 */
@Entity(
    tableName = "budget_revision",
    primaryKeys = ["id"],
    foreignKeys = [
        ForeignKey(
            entity = BudgetEntity::class,
            parentColumns = ["id"],
            childColumns = ["budget_id"],
        ),
    ],
    indices = [Index(value = ["budget_id", "effective_from"])],
)
data class BudgetRevisionEntity(
    @Embedded val meta: MetaColumns,
    @ColumnInfo(name = "budget_id") val budgetId: String,
    /** The first day the limit applies, ISO `yyyy-MM-dd`. */
    @ColumnInfo(name = "effective_from") val effectiveFrom: String,
    /** The limit for a period, positive paise. */
    @ColumnInfo(name = "limit_amount") val limitAmount: Long,
)
