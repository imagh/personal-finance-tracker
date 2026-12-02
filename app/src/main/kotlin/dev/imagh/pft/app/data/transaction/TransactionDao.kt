package dev.imagh.pft.app.data.transaction

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import dev.imagh.pft.app.data.budget.BudgetTransactionEntity
import dev.imagh.pft.app.data.common.BaseDao

/**
 * Reads for `ledger_transaction` and reads and writes for its join table `budget_transaction`; inserts and updates
 * of transactions come from [BaseDao]. No logic: [RoomTransactionRepository] makes a transaction and its budget
 * rows one unit, and the service decides what a transaction may be. The month, filter and search reads are in
 * [TransactionQueryDao].
 */
@Dao
interface TransactionDao : BaseDao<LedgerTransactionEntity> {
    @Query("SELECT * FROM ledger_transaction WHERE id = :id")
    override suspend fun byId(id: String): LedgerTransactionEntity?

    /** True if a transaction on [accountId] is not tombstoned (the in-use check; indexed by `account_id`). */
    @Query("SELECT EXISTS(SELECT 1 FROM ledger_transaction WHERE account_id = :accountId AND deleted_at IS NULL)")
    suspend fun isAccountUsed(accountId: String): Boolean

    /**
     * Every transaction of one transfer group, tombstones included (the legs; indexed by `transfer_group_id`).
     * Bound parameter only; the order is unspecified.
     */
    @Query("SELECT * FROM ledger_transaction WHERE transfer_group_id = :groupId")
    suspend fun byTransferGroup(groupId: String): List<LedgerTransactionEntity>

    /**
     * The budget rows of the given transactions, in no particular order. One bound list per call, at most the
     * legs of one transfer or one transaction, so the variable-count limit never applies.
     */
    @Query("SELECT * FROM budget_transaction WHERE transaction_id IN (:transactionIds)")
    suspend fun budgetLinksOf(transactionIds: List<String>): List<BudgetTransactionEntity>

    /** Adds budget rows; fails (and so rolls the surrounding transaction back) on an unknown budget or transaction. */
    @Insert
    suspend fun insertBudgetLinks(rows: List<BudgetTransactionEntity>)

    /** Removes every budget row of [transactionId]: assignments are replaced as a set, never tombstoned. */
    @Query("DELETE FROM budget_transaction WHERE transaction_id = :transactionId")
    suspend fun deleteBudgetLinksOf(transactionId: String)
}
