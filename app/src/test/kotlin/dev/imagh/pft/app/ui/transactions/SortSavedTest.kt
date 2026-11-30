package dev.imagh.pft.app.ui.transactions

import android.os.Bundle
import androidx.core.os.bundleOf
import dev.imagh.pft.ledger.query.TransactionSort
import io.kotest.matchers.shouldBe
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The sort as kept in saved state (slice C C5d): every key and direction survives a round trip, and a restored
 * bundle is untrusted, so an unknown key, a value of the wrong kind or nothing at all gives the default order and
 * never crashes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SortSavedTest {
    @Test
    fun `every key in both directions comes back as it went`() {
        for (key in TransactionSort.Key.entries) {
            for (descending in listOf(true, false)) {
                val sort = TransactionSort(key, descending)
                sortOf(sort.toBundle()) shouldBe sort
            }
        }
    }

    @Test
    fun `nothing saved is the default order`() {
        sortOf(null) shouldBe TransactionSort.DEFAULT
        sortOf(Bundle()) shouldBe TransactionSort.DEFAULT
    }

    @Test
    fun `an unknown key name gives the whole default, not its direction`() {
        sortOf(bundleOf("key" to "DROP TABLE", "descending" to false)) shouldBe TransactionSort.DEFAULT
        sortOf(bundleOf("key" to "amount", "descending" to false)) shouldBe TransactionSort.DEFAULT
        sortOf(bundleOf("key" to "", "descending" to false)) shouldBe TransactionSort.DEFAULT
    }

    @Test
    fun `a key of the wrong kind gives the default`() {
        sortOf(bundleOf("key" to 3, "descending" to false)) shouldBe TransactionSort.DEFAULT
        sortOf(bundleOf("key" to arrayListOf("AMOUNT"), "descending" to false)) shouldBe TransactionSort.DEFAULT
    }

    @Test
    fun `a direction of the wrong kind or missing is descending`() {
        sortOf(bundleOf("key" to "AMOUNT", "descending" to "no")) shouldBe TransactionSort(TransactionSort.Key.AMOUNT)
        sortOf(bundleOf("key" to "TITLE")) shouldBe TransactionSort(TransactionSort.Key.TITLE, descending = true)
    }
}
