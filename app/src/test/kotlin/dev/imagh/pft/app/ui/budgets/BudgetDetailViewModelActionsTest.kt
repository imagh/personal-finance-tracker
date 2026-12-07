package dev.imagh.pft.app.ui.budgets

import dev.imagh.pft.app.log.EntityAction
import dev.imagh.pft.app.log.EntityKind
import dev.imagh.pft.app.log.LogEvent
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.ui.transactions.UndoNotice
import dev.imagh.pft.budget.BudgetSettingKeys
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.money.Paise
import io.kotest.matchers.shouldBe
import org.junit.Test
import org.robolectric.shadows.ShadowLog

/**
 * [BudgetDetailViewModel]'s actions (plan BD11, BD17, D4d): pin to Home, archive, unarchive and the Undo of a
 * transaction deleted from the transaction detail, with what each audits and what a failure does and does not log.
 */
internal class BudgetDetailViewModelActionsTest : BudgetDetailViewModelTestBase() {
    private fun failedLine(
        kind: EntityKind,
        action: EntityAction,
    ) = LogEvent.EntityActionFailed(kind, action).line()

    // --- pin to Home

    @Test
    fun `showing a budget on Home pins it at the end and the screen says so`() {
        start()
        val first = create("First").meta.id
        val mine = create("Mine").meta.id
        blocking { kit.budgets.setShownOnHome(first, true) }
        val vm = detail(mine.value)

        vm.setShownOnHome(true)
        awaitMain { vm.state.value.pinned }

        pinned() shouldBe listOf(first, mine)
        vm.state.value.homeFull shouldBe false
    }

    @Test
    fun `removing a budget from Home removes only it, and each change audits one setting row`() {
        start()
        val a = create("A").meta.id
        val b = create("B").meta.id
        val c = create("C").meta.id
        blocking { listOf(a, b, c).forEach { kit.budgets.setShownOnHome(it, true) } }
        val vm = detail(b.value)
        vm.state.value.pinned shouldBe true
        val rows = trail("app_setting", BudgetSettingKeys.HOME_BUDGET_IDS).size

        vm.setShownOnHome(false)
        awaitMain { !vm.state.value.pinned }

        pinned() shouldBe listOf(a, c)
        trail("app_setting", BudgetSettingKeys.HOME_BUDGET_IDS).size shouldBe rows + 1
    }

    @Test
    fun `a seventh pin is refused with a fixed notice, nothing is written and nothing is logged`() {
        start()
        val others = (1..6).map { create("Other $it").meta.id }
        blocking { others.forEach { kit.budgets.setShownOnHome(it, true) } }
        val mine = create("Mine").meta.id
        val vm = detail(mine.value)
        val rows = trail("app_setting", BudgetSettingKeys.HOME_BUDGET_IDS).size
        ShadowLog.clear()

        vm.setShownOnHome(true)
        awaitMain { vm.state.value.pinRefused }

        pinned() shouldBe others
        trail("app_setting", BudgetSettingKeys.HOME_BUDGET_IDS).size shouldBe rows
        vm.state.value.failedAction shouldBe null
        logged() shouldBe emptyList()

        vm.failureShown()
        vm.state.value.pinRefused shouldBe false
    }

    @Test
    fun `pinning a budget archived elsewhere is a stale screen, not a failure`() {
        start()
        val mine = create("Mine").meta.id
        val vm = detail(mine.value)
        blocking { kit.budgets.archive(mine) }
        ShadowLog.clear()

        vm.setShownOnHome(true)
        awaitMain {
            vm.state.value.detail
                ?.budget
                ?.meta
                ?.isArchived == true
        }

        pinned() shouldBe emptyList()
        vm.state.value.failedAction shouldBe null
        logged() shouldBe emptyList()
    }

    @Test
    fun `a pin that fails to write shows a fixed failure, logs only enums and keeps the screen as it was`() {
        start()
        val mine = create("Groceries").meta.id
        val vm = detail(mine.value)
        audit.failure = IllegalStateException("secret detail Groceries Akash")
        ShadowLog.clear()

        vm.setShownOnHome(true)
        awaitMain { vm.state.value.failedAction != null }

        vm.state.value.failedAction shouldBe EntityAction.PIN_TO_HOME
        vm.state.value.pinned shouldBe false
        logged() shouldBe listOf(failedLine(EntityKind.BUDGET, EntityAction.PIN_TO_HOME))
        logged().joinToString().contains("Groceries") shouldBe false
        logged().joinToString().contains("secret") shouldBe false
    }

    // --- archive and unarchive

    @Test
    fun `archive archives the budget, drops its pin, audits it and leaves the screen`() {
        start()
        val mine = create("Mine").meta.id
        val other = create("Other").meta.id
        blocking { listOf(mine, other).forEach { kit.budgets.setShownOnHome(it, true) } }
        val vm = detail(mine.value)
        ShadowLog.clear()

        vm.archive()
        awaitMain { vm.state.value.left }

        trail("budget", mine.value) shouldBe listOf(AuditAction.CREATE, AuditAction.ARCHIVE)
        pinned() shouldBe listOf(other)
        logged() shouldBe emptyList()
    }

    @Test
    fun `unarchive makes the budget active again, stays on the screen and reads it again`() {
        start()
        val mine = create("Mine").meta.id
        blocking { kit.budgets.archive(mine) }
        val vm = detail(mine.value)
        vm.state.value.detail
            ?.budget
            ?.meta
            ?.isArchived shouldBe true

        vm.unarchive()
        awaitMain {
            vm.state.value.detail
                ?.budget
                ?.meta
                ?.isArchived == false
        }

        vm.state.value.left shouldBe false
        trail("budget", mine.value) shouldBe listOf(AuditAction.CREATE, AuditAction.ARCHIVE, AuditAction.UNARCHIVE)
    }

    @Test
    fun `an archive that fails changes nothing, shows a fixed failure and logs only enums`() {
        start()
        val mine = create("Groceries").meta.id
        val vm = detail(mine.value)
        audit.failure = IllegalStateException("secret detail Groceries Akash")
        ShadowLog.clear()

        vm.archive()
        awaitMain { vm.state.value.failedAction != null }

        vm.state.value.failedAction shouldBe EntityAction.ARCHIVE
        vm.state.value.left shouldBe false
        vm.state.value.detail
            ?.budget
            ?.meta
            ?.isArchived shouldBe false
        logged() shouldBe listOf(failedLine(EntityKind.BUDGET, EntityAction.ARCHIVE))
        logged().joinToString().contains("secret") shouldBe false

        vm.failureShown()
        vm.state.value.failedAction shouldBe null
    }

    @Test
    fun `archiving a budget deleted elsewhere is a stale screen, not found and nothing logged`() {
        start()
        val mine = create("Mine").meta.id
        val vm = detail(mine.value)
        blocking { kit.budgets.delete(mine) }
        ShadowLog.clear()

        vm.archive()
        awaitMain { vm.state.value.notFound }

        vm.state.value.failedAction shouldBe null
        logged() shouldBe emptyList()
    }

    // --- Undo of a transaction deleted from the transaction detail

    @Test
    fun `restoring the transaction deleted from its detail brings it back into the hero and the list`() {
        start()
        val mine = create("Groceries").meta.id
        val kept = expense(rupees = 1_000)
        val deleted = expense(rupees = 6_500)
        blocking { kit.transactions.delete(deleted) }
        val vm = detail(mine.value)
        vm.state.value.detail
            ?.progress
            ?.spent shouldBe Paise(100_000)

        vm.restore(deleted.value)
        awaitMain {
            vm.state.value.detail
                ?.progress
                ?.spent == Paise(750_000)
        }

        vm.state.value.counted.keys shouldBe setOf(kept, deleted)
        vm.state.value.notice shouldBe null
        trail("ledger_transaction", deleted.value).last() shouldBe AuditAction.RESTORE
    }

    @Test
    fun `an Undo that core refuses is a notice, nothing is logged and the figures do not change`() {
        start()
        val mine = create("Groceries").meta.id
        val deleted = expense(rupees = 6_500)
        blocking {
            kit.transactions.delete(deleted)
            kit.accounts.delete(checkNotNull(account))
        }
        val vm = detail(mine.value)
        ShadowLog.clear()

        vm.restore(deleted.value)
        awaitMain { vm.state.value.notice != null }

        vm.state.value.notice shouldBe UndoNotice.REFUSED
        vm.state.value.detail
            ?.progress
            ?.spent shouldBe Paise(0)
        logged() shouldBe emptyList()

        vm.noticeShown()
        vm.state.value.notice shouldBe null
    }

    @Test
    fun `an Undo that fails logs enums only, never the transaction's id`() {
        start()
        val mine = create("Groceries").meta.id
        val deleted = expense(rupees = 6_500, title = "Secret payee")
        blocking { kit.transactions.delete(deleted) }
        val vm = detail(mine.value)
        audit.failure = IllegalStateException("secret detail ${deleted.value}")
        ShadowLog.clear()

        vm.restore(deleted.value)
        awaitMain { vm.state.value.notice != null }

        vm.state.value.notice shouldBe UndoNotice.FAILED
        logged() shouldBe listOf(failedLine(EntityKind.TRANSACTION, EntityAction.RESTORE))
        logged().joinToString().contains(deleted.value) shouldBe false
        logged().joinToString().contains("Secret") shouldBe false
    }

    @Test
    fun `restoring a blank or unknown id restores nothing and changes nothing`() {
        start()
        val mine = create("Groceries").meta.id
        expense(rupees = 1_000)
        val vm = detail(mine.value)

        vm.restore("   ")
        vm.restore(TransactionId("not-a-transaction").value)
        awaitMain { vm.state.value.notice != null }

        vm.state.value.detail
            ?.progress
            ?.spent shouldBe Paise(100_000)
    }
}
