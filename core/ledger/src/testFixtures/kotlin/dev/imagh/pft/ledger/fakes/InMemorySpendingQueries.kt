package dev.imagh.pft.ledger.fakes

import dev.imagh.pft.ledger.query.LedgerEntries
import dev.imagh.pft.ledger.query.LedgerEntry
import dev.imagh.pft.ledger.query.SpendingQueries
import dev.imagh.pft.ledger.query.TimeWindow
import dev.imagh.pft.ledger.transaction.LedgerTransaction
import dev.imagh.pft.ledger.transaction.TransactionType
import java.time.Instant

/**
 * The in-memory [SpendingQueries] (slice D, BD3), joined to [transactions] and [lines] the way
 * [InMemoryTransactionLineRepository] is and matching the Room read exactly: live expenses only, `occurredAt` in
 * the half-open window (compared in epoch milliseconds, as the column is stored), newest first with the id
 * ascending as the tie-break, each with its live lines by position, uncapped.
 *
 * It builds entries with [LedgerEntries.fold], the step the Room read uses, so the lines come in the same order.
 */
class InMemorySpendingQueries(
    private val transactions: InMemoryTransactionRepository,
    private val lines: InMemoryTransactionLineRepository,
) : SpendingQueries {
    override suspend fun spendingBetween(window: TimeWindow): List<LedgerEntry.Single> {
        val matching =
            transactions
                .all()
                .filter { !it.meta.isDeleted && it.type == TransactionType.EXPENSE && it.occurredAt in window }
                .sortedWith(NEWEST_FIRST)
        val linesOf = lines.all().filter { !it.meta.isDeleted }.groupBy { it.transactionId }
        return LedgerEntries.fold(matching, linesOf, foldTransfers = false).filterIsInstance<LedgerEntry.Single>()
    }

    private operator fun TimeWindow.contains(at: Instant): Boolean =
        at.toEpochMilli().let { it >= startMs && it < endMs }

    private companion object {
        val NEWEST_FIRST: Comparator<LedgerTransaction> =
            compareByDescending<LedgerTransaction> { it.occurredAt.toEpochMilli() }.thenBy { it.meta.id.value }
    }
}
