package dev.imagh.pft.app.ui.transactions

import android.os.Bundle
import androidx.core.os.bundleOf
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.validation.LedgerLimits
import io.kotest.matchers.shouldBe
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The filter as kept in saved state (slice C C5c): it survives a round trip, and whatever a restored bundle holds is
 * untrusted, so a value of the wrong kind, an unknown type, a blank id or an oversized text is repaired or dropped and
 * never crashes the tab.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FilterStateSavedTest {
    private val busy =
        FilterState(
            categoryIds = setOf(CategoryId("c1"), CategoryId("c2")),
            types = setOf(TransactionType.EXPENSE, TransactionType.TRANSFER),
            accountIds = setOf(AccountId("a1")),
            people = setOf(UserId("u1")),
            title = "swiggy",
            notes = "party",
        ).withAmountRange(100, 500, 1_000)

    @Test
    fun `a filter comes back as it went`() {
        filterStateOf(busy.toBundle()) shouldBe busy
    }

    @Test
    fun `nothing saved is no filter`() {
        filterStateOf(null) shouldBe FilterState()
        filterStateOf(Bundle()) shouldBe FilterState()
    }

    @Test
    fun `values of the wrong kind are ignored`() {
        val bundle =
            bundleOf(
                "categories" to "not a list",
                "types" to 7,
                "accounts" to longArrayOf(1),
                "people" to true,
                "min" to "ten",
                "max" to 2.5,
                "title" to 3,
                "notes" to arrayListOf("x"),
            )

        filterStateOf(bundle) shouldBe FilterState()
    }

    @Test
    fun `an unknown type and a blank id are dropped, the good ones kept`() {
        val bundle =
            bundleOf(
                "types" to arrayListOf("EXPENSE", "LOAN", "", "expense"),
                "categories" to arrayListOf("c1", "", "   "),
                "accounts" to arrayListOf(" ", "a1"),
                "people" to arrayListOf("u1", ""),
            )

        filterStateOf(bundle) shouldBe
            FilterState(
                types = setOf(TransactionType.EXPENSE),
                categoryIds = setOf(CategoryId("c1")),
                accountIds = setOf(AccountId("a1")),
                people = setOf(UserId("u1")),
            )
    }

    @Test
    fun `a stored range the wrong way round or too large is repaired`() {
        val state = filterStateOf(bundleOf("min" to 900L, "max" to 100L))
        state.amountMinRupees shouldBe 100L
        state.amountMaxRupees shouldBe 900L

        filterStateOf(bundleOf("max" to Long.MAX_VALUE)).amountMaxRupees shouldBe MAX_FILTER_RUPEES
    }

    @Test
    fun `a stored text over the cap is cut`() {
        val long = "z".repeat(LedgerLimits.MAX_SEARCH_TEXT_LENGTH * 4)

        val state = filterStateOf(bundleOf("title" to long, "notes" to long))

        state.title.length shouldBe LedgerLimits.MAX_SEARCH_TEXT_LENGTH
        state.notes.length shouldBe LedgerLimits.MAX_SEARCH_TEXT_LENGTH
    }
}
