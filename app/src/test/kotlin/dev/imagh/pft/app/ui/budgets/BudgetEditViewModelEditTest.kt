package dev.imagh.pft.app.ui.budgets

import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.ui.common.FieldError
import dev.imagh.pft.budget.BudgetCounting
import dev.imagh.pft.budget.BudgetDraft
import dev.imagh.pft.budget.BudgetScope
import dev.imagh.pft.budget.CountingMode
import dev.imagh.pft.budget.ScopeKind
import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.money.Paise
import io.kotest.matchers.shouldBe
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.time.LocalDate

/**
 * [BudgetEditViewModel] editing a budget (and the stale-screen answers): how edit mode loads, what it can and cannot
 * change (the period, dates and counting mode are fixed), the limit revision an edited limit writes, an unknown or
 * deleted budget, and a budget that vanishes or a write that fails while the form is open.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BudgetEditViewModelEditTest : BudgetEditViewModelTestBase() {
    // --- Edit

    @Test
    fun `an edit form loads the stored values with the limit of the shown period`() {
        val groceries = category("Groceries")
        val household = tag("household")
        val budget =
            create(
                "Groceries",
                limitRupees = 8_000,
                counting = BudgetCounting.Auto(BudgetScope(setOf(groceries.meta.id), setOf(household.meta.id))),
            )

        val vm = editForm(budget)

        val state = vm.state.value
        state.editing shouldBe true
        state.notFound shouldBe false
        state.name.text shouldBe "Groceries"
        state.limit.text shouldBe "8,000.00"
        state.alertAt.text shouldBe "80"
        state.counting shouldBe CountingMode.AUTO
        state.scopeChosen shouldBe true
        state.categoryIds shouldBe setOf(groceries.meta.id)
        state.tagIds shouldBe setOf(household.meta.id)
    }

    @Test
    fun `an edit form of an overall budget shows All spending and one of a manual budget has no scope`() {
        val overall = editForm(create("All"))
        overall.state.value.scopeChosen shouldBe false

        val manual = editForm(create("Trip", counting = BudgetCounting.Manual))
        manual.state.value.counting shouldBe CountingMode.MANUAL
        manual.state.value.scopeChosen shouldBe false
    }

    @Test
    fun `changing the limit adds a revision for the shown period and leaves the earlier one`() {
        val budget = create(schedule = BudgetSchedule(PeriodType.MONTHLY, LocalDate.of(2026, 9, 1)))
        val vm = editForm(budget)
        vm.onChange(BudgetEditChange.Limit("9,000"))

        vm.saveAndWait()

        limits(budget.meta.id) shouldBe
            listOf(LocalDate.of(2026, 9, 1) to 800_000L, LocalDate.of(2026, 11, 1) to 900_000L)
        trail(budget.meta.id) shouldBe listOf(AuditAction.CREATE)
        // The name and the alert level are untouched, and the stored schedule never changes.
        budgetRows().single().alertThresholdBps shouldBe 8_000
    }

    @Test
    fun `editing the name and alert level and scope saves them`() {
        val groceries = category("Groceries")
        val budget = create()
        val vm = editForm(budget)
        vm.onChange(BudgetEditChange.Name("Food"))
        vm.onChange(BudgetEditChange.AlertAt("90"))
        vm.onChange(BudgetEditChange.ScopeChosen(true))
        vm.onChange(BudgetEditChange.Categories(setOf(groceries.meta.id)))

        vm.saveAndWait()

        val stored = budgetRows().single()
        stored.name shouldBe "Food"
        stored.alertThresholdBps shouldBe 9_000
        stored.scopeKind shouldBe ScopeKind.SELECTED
        stored.categoryIds shouldBe setOf(groceries.meta.id)
        trail(budget.meta.id) shouldBe listOf(AuditAction.CREATE, AuditAction.UPDATE)
    }

    @Test
    fun `an alert level that is not a whole percent is kept while its text is untouched, and replaced once edited`() {
        ensureIdentity()
        val schedule = BudgetSchedule(PeriodType.MONTHLY, LocalDate.of(2026, 11, 1))
        val budget =
            blocking {
                kit.budgets.create(BudgetDraft("Groceries", schedule, Paise(800_000), BudgetCounting.Auto(), 8_050))
            }
        val renamed = editForm(budget)
        renamed.state.value.alertAt.text shouldBe "80"
        renamed.onChange(BudgetEditChange.Name("Food"))
        renamed.saveAndWait()
        budgetRows().single().alertThresholdBps shouldBe 8_050

        val edited = editForm(budget)
        edited.onChange(BudgetEditChange.AlertAt("81"))
        edited.saveAndWait()
        budgetRows().single().alertThresholdBps shouldBe 8_100
    }

    @Test
    fun `an edit that changes nothing writes no audit entry`() {
        val budget = create()
        val vm = editForm(budget)
        val before = auditRowCount()

        vm.saveAndWait()

        auditRowCount() shouldBe before
        trail(budget.meta.id) shouldBe listOf(AuditAction.CREATE)
    }

    @Test
    fun `an edit form ignores a change of period, dates or counting, which are fixed once created`() {
        val budget = create(schedule = BudgetSchedule(PeriodType.WEEKLY, LocalDate.of(2026, 11, 2)))
        val vm = editForm(budget)

        vm.onChange(BudgetEditChange.Period(PeriodType.YEARLY))
        vm.onChange(BudgetEditChange.StartsOn(LocalDate.of(2020, 1, 1)))
        vm.onChange(BudgetEditChange.EndsOn(LocalDate.of(2027, 1, 1)))
        vm.onChange(BudgetEditChange.Counting(CountingMode.MANUAL))
        vm.onChange(BudgetEditChange.Name("Renamed"))
        vm.saveAndWait()

        val stored = budgetRows().single()
        stored.name shouldBe "Renamed"
        stored.periodType shouldBe PeriodType.WEEKLY
        stored.anchorDate shouldBe LocalDate.of(2026, 11, 2)
        stored.customEndDate shouldBe null
        stored.countingMode shouldBe CountingMode.AUTO
    }

    @Test
    fun `a manual budget is edited without a scope even if one is chosen on the way`() {
        val groceries = category("Groceries")
        val budget = create("Trip", counting = BudgetCounting.Manual)
        val vm = editForm(budget)
        vm.onChange(BudgetEditChange.ScopeChosen(true))
        vm.onChange(BudgetEditChange.Categories(setOf(groceries.meta.id)))
        vm.onChange(BudgetEditChange.Name("Goa"))
        vm.state.value.scopeChosen shouldBe false
        vm.state.value.categoryIds shouldBe emptySet()

        vm.saveAndWait()

        val stored = budgetRows().single()
        stored.name shouldBe "Goa"
        stored.scopeKind shouldBe null
        stored.categoryIds shouldBe emptySet()
    }

    @Test
    fun `renaming a budget to another's name is refused on the name field`() {
        create("Travel")
        val budget = create("Groceries")
        val vm = editForm(budget)
        vm.onChange(BudgetEditChange.Name("travel"))

        vm.submit()
        awaitMain { vm.state.value.name.error != null }

        vm.state.value.name.error shouldBe FieldError.Duplicate
        vm.state.value.saving shouldBe false
        budgetRows().map { it.name }.sorted() shouldBe listOf("Groceries", "Travel")
    }

    @Test
    fun `an archived budget can be edited`() {
        val budget = create()
        blocking { kit.budgets.archive(budget.meta.id) }
        val vm = editForm(budget)
        vm.onChange(BudgetEditChange.Name("Old groceries"))

        vm.saveAndWait()

        budgetRows().single().name shouldBe "Old groceries"
    }

    // --- Not found and vanished

    @Test
    fun `an unknown, deleted or odd id ends in not found and never crashes`() {
        val deleted = create("Gone")
        blocking { kit.budgets.delete(deleted.meta.id) }
        listOf(deleted.meta.id.value, "", "   ", "../../etc/passwd", "x'); DROP TABLE budget; --", "a".repeat(10_000))
            .forEach { raw ->
                val vm = BudgetEditViewModel(kit.budgets, kit.categories, kit.tags, { now }, raw)

                awaitMain { vm.state.value.notFound }

                vm.state.value.loaded shouldBe true
                vm.state.value.saved shouldBe false
                vm.state.value.name.text shouldBe ""
            }
        budgetRows() shouldBe emptyList()
    }

    @Test
    fun `a budget deleted after the form loaded ends in not found on save, with nothing logged`() {
        val budget = create()
        val vm = editForm(budget)
        blocking { kit.budgets.delete(budget.meta.id) }
        vm.onChange(BudgetEditChange.Name("Renamed"))
        ShadowLog.clear()

        vm.submit()
        awaitMain { vm.state.value.notFound }

        vm.state.value.saved shouldBe false
        vm.state.value.saving shouldBe false
        vm.state.value.saveFailed shouldBe false
        appLogs() shouldBe emptyList()
        trail(budget.meta.id) shouldBe listOf(AuditAction.CREATE, AuditAction.DELETE)
    }

    @Test
    fun `a failing audit on an edit leaves the stored budget as it was`() {
        val budget = create()
        val vm = editForm(budget)
        vm.onChange(BudgetEditChange.Name("Renamed"))
        audit.failure = IllegalStateException("disk")
        ShadowLog.clear()

        vm.submit()
        awaitMain { vm.state.value.saveFailed }

        budgetRows().single().name shouldBe "Groceries"
        appLogs() shouldBe listOf("entity_save_failed kind=BUDGET")
    }
}
