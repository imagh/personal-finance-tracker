package dev.imagh.pft.app.data.budget

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import dev.imagh.pft.app.data.transaction.LedgerTransactionEntity

/**
 * Table `budget_transaction` (schema v7, plan §4, BD16): which transactions are manually assigned to a
 * budget. A **join table, not a ledger entity** (no meta columns, listed as a non-entity table). Its
 * content is audited as the owning transaction's `budget_ids`.
 *
 * It is owned by the **transaction**, not the budget: `RoomTransactionRepository` writes it in D3b. D3
 * creates the table (so the schema and the migration are complete) and accounts for it in
 * `AuditedTables.notEntityTables`; there is no writer and no DAO yet.
 *
 * The primary key `(budget_id, transaction_id)` also indexes `budget_id`; the extra index on
 * `transaction_id` serves the per-transaction read. Both are foreign keys with no `onDelete` action.
 */
@Entity(
    tableName = "budget_transaction",
    primaryKeys = ["budget_id", "transaction_id"],
    foreignKeys = [
        ForeignKey(
            entity = BudgetEntity::class,
            parentColumns = ["id"],
            childColumns = ["budget_id"],
        ),
        ForeignKey(
            entity = LedgerTransactionEntity::class,
            parentColumns = ["id"],
            childColumns = ["transaction_id"],
        ),
    ],
    indices = [Index(value = ["transaction_id"])],
)
data class BudgetTransactionEntity(
    @ColumnInfo(name = "budget_id") val budgetId: String,
    @ColumnInfo(name = "transaction_id") val transactionId: String,
)
