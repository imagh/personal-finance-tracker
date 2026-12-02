package dev.imagh.pft.app.data.budget

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import dev.imagh.pft.app.data.category.CategoryEntity

/**
 * Table `budget_category` (schema v7, plan §4): which categories an AUTO budget's scope counts. A
 * **join table, not a ledger entity**: it has no meta columns, is not in `AuditedTables.all` and is
 * listed there as a non-entity table. Its content is audited as the owning budget's `category_ids`
 * (the sorted ids joined with `,`, as a line's `tag_ids`), so a scope change shows as a budget update
 * with the old and new lists; this is why rows are replaced rather than tombstoned (plan BD5, §4).
 *
 * The primary key `(budget_id, category_id)` also indexes `budget_id`; the extra index on `category_id`
 * mirrors `transaction_line_tag`. Both are foreign keys with no `onDelete` action (rows are tombstoned,
 * never removed).
 */
@Entity(
    tableName = "budget_category",
    primaryKeys = ["budget_id", "category_id"],
    foreignKeys = [
        ForeignKey(
            entity = BudgetEntity::class,
            parentColumns = ["id"],
            childColumns = ["budget_id"],
        ),
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["category_id"],
        ),
    ],
    indices = [Index(value = ["category_id"])],
)
data class BudgetCategoryEntity(
    @ColumnInfo(name = "budget_id") val budgetId: String,
    @ColumnInfo(name = "category_id") val categoryId: String,
)
