package dev.imagh.pft.app.ui.nav

import dev.imagh.pft.ledger.transaction.TransactionType
import io.kotest.matchers.shouldBe
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The transaction form's route string (slice C D7): only ids, enum names and the one `split` flag go in it, each
 * encoded, and an argument that is not given is left out.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TransactionRoutesTest {
    @Test
    fun `with no arguments the route is just the form's path`() {
        Routes.transactionEdit() shouldBe "transactions/edit"
    }

    @Test
    fun `a new transaction of a type carries only its type`() {
        Routes.transactionEdit(type = TransactionType.INCOME) shouldBe "transactions/edit?type=INCOME"
    }

    @Test
    fun `opening an edit already split carries the id and the flag`() {
        Routes.transactionEdit(id = "t-1", split = true) shouldBe "transactions/edit?id=t-1&split=true"
    }

    @Test
    fun `the flag is left out unless it is set`() {
        Routes.transactionEdit(id = "t-1", split = false) shouldBe "transactions/edit?id=t-1"
    }

    @Test
    fun `an id is encoded, so nothing in it can add or end an argument`() {
        Routes.transactionEdit(id = "a b&split=true#x") shouldBe "transactions/edit?id=a%20b%26split%3Dtrue%23x"
    }

    @Test
    fun `the route pattern names the three arguments`() {
        Routes.TRANSACTION_EDIT shouldBe "transactions/edit?id={id}&type={type}&split={split}"
    }

    @Test
    fun `the detail route carries only the id, encoded, so nothing in it can add or end an argument`() {
        Routes.transactionDetail("t-1") shouldBe "transactions/detail?id=t-1"
        Routes.transactionDetail("a b&id=x#y") shouldBe "transactions/detail?id=a%20b%26id%3Dx%23y"
    }

    @Test
    fun `the detail route pattern names its one argument`() {
        Routes.TRANSACTION_DETAIL shouldBe "transactions/detail?id={id}"
    }
}
