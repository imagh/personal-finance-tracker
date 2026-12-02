package dev.imagh.pft.app.data.budget

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import dev.imagh.pft.app.data.tag.TagEntity

/**
 * Table `budget_tag` (schema v7, plan §4): which tags an AUTO budget's scope counts. A **join table,
 * not a ledger entity**, exactly like [BudgetCategoryEntity]: no meta columns, listed as a non-entity
 * table, its content audited as the budget's `tag_ids`. Rows are replaced as a set, never tombstoned.
 *
 * The primary key `(budget_id, tag_id)` also indexes `budget_id`; the extra index on `tag_id` mirrors
 * `transaction_line_tag`. Both are foreign keys with no `onDelete` action.
 */
@Entity(
    tableName = "budget_tag",
    primaryKeys = ["budget_id", "tag_id"],
    foreignKeys = [
        ForeignKey(
            entity = BudgetEntity::class,
            parentColumns = ["id"],
            childColumns = ["budget_id"],
        ),
        ForeignKey(
            entity = TagEntity::class,
            parentColumns = ["id"],
            childColumns = ["tag_id"],
        ),
    ],
    indices = [Index(value = ["tag_id"])],
)
data class BudgetTagEntity(
    @ColumnInfo(name = "budget_id") val budgetId: String,
    @ColumnInfo(name = "tag_id") val tagId: String,
)
