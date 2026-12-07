package dev.imagh.pft.app.data

import androidx.sqlite.db.SupportSQLiteProgram
import dev.imagh.pft.app.data.transaction.TransactionQuerySql
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.query.TimeWindow
import dev.imagh.pft.ledger.query.TransactionFilter
import dev.imagh.pft.ledger.query.TransactionSort
import io.kotest.matchers.shouldBe
import org.junit.Test

/**
 * The SQL of `TransactionQuerySql.budgetLinks` (slice D D3b, plan BD16): joined to the same matching
 * sub-query as the lines and their tags, with **only bound arguments**: no value from the filter is in the
 * text, and the placeholder count equals the argument count. The values here are recognisable so a leak shows.
 */
class TransactionQuerySqlBudgetLinksTest {
    private val filter =
        TransactionFilter(
            accountIds = setOf(AccountId("acct-secret-1"), AccountId("acct-secret-2")),
            categoryIds = setOf(CategoryId("cat-secret")),
            text = "needle-secret",
        )
    private val match = TransactionQuerySql.match(TimeWindow(1_000, 2_000), filter, setOf(CategoryId("cat-secret")))
    private val sort = TransactionSort.DEFAULT
    private val budgets = TransactionQuerySql.budgetLinks(match, sort, 7)

    @Test
    fun `it joins the same matching sub-query as the lines and the tag rows`() {
        val subQuery = budgets.sql.substringAfter("JOIN ").substringBefore(" ON m.id")

        subQuery.contains(match.sql) shouldBe true
        TransactionQuerySql.lines(match, sort, 7).sql.contains(subQuery) shouldBe true
        TransactionQuerySql.lineTags(match, sort, 7).sql.contains(subQuery) shouldBe true
    }

    @Test
    fun `every value is a bound argument, in placeholder order, and the limit is the last`() {
        val bound = sortedMapOf<Int, Any?>()
        budgets.bindTo(RecordingProgram(bound))

        // 1-based placeholder index to value: the match's arguments in order, then the limit.
        bound.values.toList() shouldBe match.args + 7L
        budgets.argCount shouldBe match.args.size + 1
        budgets.sql.count { it == '?' } shouldBe budgets.argCount
        listOf("secret", "needle").forEach { budgets.sql.contains(it) shouldBe false }
    }

    @Test
    fun `it never uses a list of transaction ids`() {
        budgets.sql.contains("b.transaction_id IN") shouldBe false
    }
}

/** A [SupportSQLiteProgram] that records what is bound at each 1-based index. */
private class RecordingProgram(
    private val bound: MutableMap<Int, Any?>,
) : SupportSQLiteProgram {
    override fun bindNull(index: Int) {
        bound[index] = null
    }

    override fun bindLong(
        index: Int,
        value: Long,
    ) {
        bound[index] = value
    }

    override fun bindDouble(
        index: Int,
        value: Double,
    ) {
        bound[index] = value
    }

    override fun bindString(
        index: Int,
        value: String,
    ) {
        bound[index] = value
    }

    override fun bindBlob(
        index: Int,
        value: ByteArray,
    ) {
        bound[index] = value
    }

    override fun clearBindings() = bound.clear()

    override fun close() = Unit
}
