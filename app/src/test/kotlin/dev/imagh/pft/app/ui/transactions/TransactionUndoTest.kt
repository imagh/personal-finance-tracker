package dev.imagh.pft.app.ui.transactions

import dev.imagh.pft.app.data.QueryWorld.Companion.ist
import dev.imagh.pft.app.data.QueryWorld.Companion.rs
import dev.imagh.pft.app.log.SafeLog
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TransferDraft
import dev.imagh.pft.money.Paise
import io.kotest.matchers.shouldBe
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

/**
 * [TransactionUndo] over real in-memory Room (slice C C5a, D7): Undo brings back a deleted transaction with its
 * items (a transfer: both legs); core's refusal when something it uses was deleted meanwhile is a notice with
 * nothing written or logged; an unexpected failure is a different notice and logs the enums only.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TransactionUndoTest {
    private val h = EditHarness()
    private val world get() = h.world
    private val undo get() = TransactionUndo(h.kit.transactions)

    @Before
    fun start() {
        h.start()
        ShadowLog.clear()
    }

    @After
    fun close() = h.close()

    private fun logLines() = ShadowLog.getLogs().filter { it.tag == SafeLog.TAG }.map { it.msg }

    private fun deletedExpense() =
        h.blocking {
            val saved =
                h.kit.transactions.create(
                    TransactionDraft(
                        TransactionType.EXPENSE,
                        Paise(rs(500)),
                        ist(2026, 11, 14, 9),
                        world.bank.meta.id,
                        title = "Shopping",
                        lines = listOf(world.item(rs(300), world.groceries), world.item(rs(200), world.dining)),
                    ),
                )
            h.kit.transactions.delete(saved.transaction.meta.id)
            saved
        }

    @Test
    fun `undo brings a deleted transaction back with its items`() {
        val saved = deletedExpense()

        val notice = h.blocking { undo.restore(saved.transaction.meta.id.value) }

        notice shouldBe null
        val back = h.get(saved.transaction.meta.id.value)!!
        back.transaction.title shouldBe "Shopping"
        back.lines.map { it.amount.value } shouldBe listOf(rs(300), rs(200))
        h.blocking { h.kit.trailOf("ledger_transaction", saved.transaction.meta.id.value) }.map { it.action } shouldBe
            listOf(AuditAction.CREATE, AuditAction.DELETE, AuditAction.RESTORE)
        logLines() shouldBe emptyList()
    }

    @Test
    fun `undo of a deleted transfer brings both legs back`() {
        val moved =
            h.blocking {
                h.kit.transfers
                    .create(
                        TransferDraft(world.bank.meta.id, world.savings.meta.id, Paise(rs(100)), ist(2026, 11, 14, 9)),
                    ).also { h.kit.transactions.delete(it.out.transaction.meta.id) }
            }

        h.blocking { undo.restore(moved.out.transaction.meta.id.value) } shouldBe null

        h.get(moved.out.transaction.meta.id.value)!!.transaction.accountId shouldBe world.bank.meta.id
        h.get(moved.into.transaction.meta.id.value)!!.transaction.accountId shouldBe world.savings.meta.id
    }

    @Test
    fun `an Undo refused because an account was deleted meanwhile is a notice, with nothing written or logged`() {
        val saved = deletedExpense()
        h.blocking { h.kit.accounts.delete(world.bank.meta.id) }
        val before = h.auditRows()

        val notice = h.blocking { undo.restore(saved.transaction.meta.id.value) }

        notice shouldBe UndoNotice.REFUSED
        h.get(saved.transaction.meta.id.value) shouldBe null
        h.auditRows() shouldBe before
        logLines() shouldBe emptyList()
    }

    @Test
    fun `an Undo refused because a category was deleted meanwhile is the same notice`() {
        val saved = deletedExpense()
        h.blocking { h.kit.categories.delete(world.groceries.meta.id) }

        h.blocking { undo.restore(saved.transaction.meta.id.value) } shouldBe UndoNotice.REFUSED

        h.get(saved.transaction.meta.id.value) shouldBe null
    }

    @Test
    fun `an unexpected failure is the failed notice, logs the kind and action only, and writes nothing`() {
        val saved = deletedExpense()
        h.failure = IllegalStateException("disk full: Shopping")
        ShadowLog.clear()

        val notice = h.blocking { undo.restore(saved.transaction.meta.id.value) }

        notice shouldBe UndoNotice.FAILED
        h.get(saved.transaction.meta.id.value) shouldBe null
        logLines() shouldBe listOf("entity_action_failed kind=TRANSACTION action=RESTORE")
    }

    @Test
    fun `a blank id has nothing to restore`() {
        h.blocking { undo.restore("  ") } shouldBe null

        logLines() shouldBe emptyList()
    }
}
