package dev.imagh.pft.app.ui.transactions

import dev.imagh.pft.app.data.QueryWorld.Companion.ist
import dev.imagh.pft.app.log.SafeLog
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.budget.Budget
import dev.imagh.pft.budget.BudgetCounting
import dev.imagh.pft.budget.BudgetDraft
import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.transaction.LineDraft
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TransactionWithLines
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.money.Paise
import io.kotest.matchers.shouldBe
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.time.LocalDate

/**
 * The "Budgets" field of [TransactionEditViewModel] (slice D D4g, plan BD16): which budgets are offered (active
 * MANUAL ones whose period contains the date), what a type change does to the selection, what is saved and kept
 * on an edit, and what a refused budget shows. Real in-memory Room through [EditHarness], with the real
 * `BudgetService` and the real `BudgetAssignmentCheck` behind the transaction service. "Today" is 2026-11-15.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TransactionEditViewModelBudgetsTest {
    private val h = EditHarness().start()

    @After
    fun closeDatabase() = h.close()

    private val bank get() = h.world.bank.meta.id

    private val nov15 = LocalDate.of(2026, 11, 15)
    private val oct20 = LocalDate.of(2026, 10, 20)

    /** Monthly from 1 Nov: its period contains 15 Nov, and no date before the anchor. */
    private lateinit var goa: Budget

    /** No end, since 1 Oct: contains every date from then on. */
    private lateinit var wedding: Budget

    private fun seed() {
        goa = h.manualBudget("Goa trip")
        wedding = h.manualBudget("Wedding", BudgetSchedule(PeriodType.NONE, LocalDate.of(2026, 10, 1)))
    }

    private fun TransactionEditViewModel.fillExpense() {
        onTextChange(EditField.AMOUNT, "250")
        onAccountPick(bank)
    }

    /** A stored expense of Rs 500 on 3 Nov assigned to [budgets]. */
    private fun storedExpense(vararg budgets: Budget): TransactionWithLines =
        h.blocking {
            h.kit.transactions.create(
                TransactionDraft(
                    TransactionType.EXPENSE,
                    Paise(50_000),
                    ist(2026, 11, 3, 18),
                    bank,
                    title = "Dinner",
                    lines = listOf(LineDraft(null, Paise(50_000), h.world.groceries.meta.id)),
                    budgetIds = budgets.map { it.meta.id }.toSet(),
                ),
            )
        }

    private fun ids(vararg budgets: Budget): Set<BudgetId> = budgets.map { it.meta.id }.toSet()

    private fun names(vm: TransactionEditViewModel) =
        vm.state.value.offeredBudgets
            .map { it.name }

    /** Waits for [vm]'s save to end, and returns the lines this app logged meanwhile. */
    private fun submitAndWait(vm: TransactionEditViewModel): List<String> {
        ShadowLog.clear()
        vm.submit()
        h.awaitSaveEnd(vm)
        return ShadowLog.getLogs().filter { it.tag == SafeLog.TAG }.map { it.msg }
    }

    // --- What is offered

    @Test
    fun `the field offers the active MANUAL budgets whose period contains the date, in core's order, and no other`() {
        seed()
        h.manualBudget("Future", BudgetSchedule(PeriodType.MONTHLY, LocalDate.of(2026, 12, 1)))
        val old = h.manualBudget("Old")
        h.blocking {
            h.kit.budgets.archive(old.meta.id)
            h.kit.budgets.create(
                BudgetDraft("Groceries cap", goa.schedule, Paise(1_000_000), BudgetCounting.Auto()),
            )
        }

        val vm = h.open()

        names(vm) shouldBe listOf("Goa trip", "Wedding")
        vm.state.value.budgetsShown shouldBe true
        vm.state.value.budgetIds shouldBe emptySet()
    }

    @Test
    fun `the field is absent when nothing can be offered and nothing is selected`() {
        h.manualBudget("Future", BudgetSchedule(PeriodType.MONTHLY, LocalDate.of(2026, 12, 1)))
        h.blocking {
            h.kit.budgets.create(
                BudgetDraft(
                    "Groceries cap",
                    BudgetSchedule(PeriodType.MONTHLY, LocalDate.of(2026, 11, 1)),
                    Paise(1_000_000),
                    BudgetCounting.Auto(),
                ),
            )
        }

        val state = h.open().state.value

        state.offeredBudgets shouldBe emptyList()
        state.budgetsShown shouldBe false
    }

    @Test
    fun `changing the date re-reads the offer`() {
        seed()
        val vm = h.open()

        vm.onDateChange(oct20)
        awaitMain { names(vm) == listOf("Wedding") }
        vm.onDateChange(nov15)
        awaitMain { names(vm) == listOf("Goa trip", "Wedding") }
    }

    @Test
    fun `a chosen budget stays chosen when the date moves outside its period`() {
        seed()
        val vm = h.open()
        vm.onBudgetsDone(ids(goa))

        vm.onDateChange(oct20)
        awaitMain { names(vm) == listOf("Wedding") }

        vm.state.value.budgetIds shouldBe ids(goa)
        vm.state.value.budgetsShown shouldBe true
    }

    // --- Type

    @Test
    fun `income and transfer hide the field and clear the selection, which does not come back with the expense`() {
        seed()
        val vm = h.open()
        vm.onBudgetsDone(ids(goa, wedding))

        vm.onTypeChange(TransactionType.INCOME)
        vm.state.value.budgetsShown shouldBe false
        vm.state.value.budgetIds shouldBe emptySet()

        vm.onTypeChange(TransactionType.EXPENSE)
        vm.state.value.budgetsShown shouldBe true
        vm.state.value.budgetIds shouldBe emptySet()

        vm.onBudgetsDone(ids(goa))
        vm.onTypeChange(TransactionType.TRANSFER)
        vm.state.value.budgetsShown shouldBe false
        vm.state.value.budgetIds shouldBe emptySet()
    }

    @Test
    fun `an expense assigned to budgets edited into an income saves with none, and its history says so`() {
        seed()
        val saved = storedExpense(goa)
        val vm = h.open(saved.transaction.meta.id.value)
        vm.onTypeChange(TransactionType.INCOME)

        submitAndWait(vm)

        vm.state.value.saved shouldBe true
        val stored = checkNotNull(h.get(saved.transaction.meta.id.value)).transaction
        stored.type shouldBe TransactionType.INCOME
        stored.budgetIds shouldBe emptySet()
        val change =
            h
                .blocking { h.kit.trailOf("ledger_transaction", saved.transaction.meta.id.value) }
                .last { it.action == AuditAction.UPDATE }
                .changes
                .getValue("budget_ids")
        change.old shouldBe goa.meta.id.value
        change.new shouldBe null
    }

    // --- Saving

    @Test
    fun `a new expense saves the budgets chosen, audited on the transaction`() {
        seed()
        val vm = h.open()
        vm.fillExpense()
        vm.onBudgetsDone(ids(goa, wedding))

        submitAndWait(vm)

        vm.state.value.saved shouldBe true
        val stored = h.only().transaction
        stored.budgetIds shouldBe ids(goa, wedding)
        val created = h.blocking { h.kit.trailOf("ledger_transaction", stored.meta.id.value) }.single()
        created.changes.getValue("budget_ids").new shouldBe
            listOf(goa.meta.id.value, wedding.meta.id.value).sorted().joinToString(",")
    }

    @Test
    fun `a new expense with no budget chosen saves with none`() {
        seed()
        val vm = h.open()
        vm.fillExpense()

        submitAndWait(vm)

        h.only().transaction.budgetIds shouldBe emptySet()
    }

    @Test
    fun `editing prefills the stored budgets, and saving another field passes the same set`() {
        seed()
        val saved = storedExpense(goa, wedding)
        val vm = h.open(saved.transaction.meta.id.value)
        vm.state.value.budgetIds shouldBe ids(goa, wedding)
        vm.onTextChange(EditField.TITLE, "Renamed")

        submitAndWait(vm)

        vm.state.value.saved shouldBe true
        val stored = h.only().transaction
        stored.title shouldBe "Renamed"
        stored.budgetIds shouldBe ids(goa, wedding)
        val edit =
            h.blocking { h.kit.trailOf("ledger_transaction", stored.meta.id.value) }.last {
                it.action ==
                    AuditAction.UPDATE
            }
        edit.changes.keys.contains("budget_ids") shouldBe false
    }

    @Test
    fun `removing a budget on the form removes it from the transaction, and removing the last leaves none`() {
        seed()
        val saved = storedExpense(goa, wedding)
        val vm = h.open(saved.transaction.meta.id.value)

        vm.onBudgetsDone(ids(wedding))
        submitAndWait(vm)
        h.only().transaction.budgetIds shouldBe ids(wedding)

        val again = h.open(saved.transaction.meta.id.value)
        again.onBudgetsDone(emptySet())
        submitAndWait(again)
        h.only().transaction.budgetIds shouldBe emptySet()
    }

    @Test
    fun `a budget archived since it was assigned stays selected and assigned when another field is edited`() {
        seed()
        val saved = storedExpense(goa)
        h.blocking { h.kit.budgets.archive(goa.meta.id) }
        val vm = h.open(saved.transaction.meta.id.value)

        vm.state.value.budgetIds shouldBe ids(goa)
        names(vm) shouldBe listOf("Wedding")
        vm.state.value.names.budgets[goa.meta.id] shouldBe "Goa trip"
        vm.state.value.budgetsShown shouldBe true
        vm.onTextChange(EditField.TITLE, "Renamed")
        submitAndWait(vm)

        vm.state.value.saved shouldBe true
        h.only().transaction.budgetIds shouldBe ids(goa)
    }

    // --- Refusals

    @Test
    fun `a budget archived while the form is open is refused with a fixed message, saving and logging nothing`() {
        seed()
        val vm = h.open()
        vm.fillExpense()
        vm.onBudgetsDone(ids(goa))
        h.blocking { h.kit.budgets.archive(goa.meta.id) }
        val rows = h.auditRows()

        val logged = submitAndWait(vm)

        val state = vm.state.value
        state.budgetRefused shouldBe true
        state.saving shouldBe false
        state.saved shouldBe false
        state.saveFailed shouldBe false
        state.notFound shouldBe false
        state.amount.text shouldBe "250"
        h.storedIds() shouldBe emptyList()
        h.auditRows() shouldBe rows
        logged shouldBe emptyList()
    }

    @Test
    fun `a budget deleted while the form is open is refused too, and on an edit that is not a missing transaction`() {
        seed()
        val saved = storedExpense(wedding)
        val vm = h.open(saved.transaction.meta.id.value)
        vm.onBudgetsDone(ids(wedding, goa))
        h.blocking { h.kit.budgets.delete(goa.meta.id) }
        val rows = h.auditRows()

        val logged = submitAndWait(vm)

        val state = vm.state.value
        state.budgetRefused shouldBe true
        state.notFound shouldBe false
        state.saved shouldBe false
        h.only().transaction.budgetIds shouldBe ids(wedding)
        h.auditRows() shouldBe rows
        logged shouldBe emptyList()
    }

    @Test
    fun `choosing again clears the refusal, and a retry saves the new choice`() {
        seed()
        val vm = h.open()
        vm.fillExpense()
        vm.onBudgetsDone(ids(goa))
        h.blocking { h.kit.budgets.archive(goa.meta.id) }
        submitAndWait(vm)
        vm.state.value.budgetRefused shouldBe true

        vm.onBudgetsDone(ids(wedding))
        vm.state.value.budgetRefused shouldBe false
        submitAndWait(vm)

        vm.state.value.saved shouldBe true
        h.only().transaction.budgetIds shouldBe ids(wedding)
    }

    @Test
    fun `only a budget the form chose is a budget refusal, so a missing transaction or account is not`() {
        listOf(
            LedgerError.NotAssignable(),
            LedgerError.NotFound("budget"),
            LedgerError.Deleted("budget"),
            LedgerError.Archived("budget"),
        ).forEach { it.refusesBudgets() shouldBe true }
        listOf(
            LedgerError.NotFound("transaction"),
            LedgerError.NotFound("account"),
            LedgerError.Deleted("category"),
            LedgerError.Archived("account"),
            LedgerError.InvalidRange(),
            LedgerError.BlankName(),
        ).forEach { it.refusesBudgets() shouldBe false }
    }
}
