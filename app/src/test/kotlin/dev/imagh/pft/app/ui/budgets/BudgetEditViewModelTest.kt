package dev.imagh.pft.app.ui.budgets

import android.os.Looper
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.ui.common.FieldError
import dev.imagh.pft.budget.CountingMode
import dev.imagh.pft.budget.ScopeKind
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.TagId
import io.kotest.matchers.shouldBe
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.time.LocalDate

/**
 * [BudgetEditViewModel] creating a budget: what each field refuses, what a save writes and audits (the stored budget
 * and its limit revision are read back, never the UI state), how a MANUAL choice or a switch away from Fixed dates
 * drops what no longer applies, and what a double submit and a failure do. "Today" is 22 Nov 2026 in Kolkata. The
 * ViewModel runs on the main dispatcher, so tests wait with [awaitMain].
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BudgetEditViewModelTest : BudgetEditViewModelTestBase() {
    // --- A new form

    @Test
    fun `a new form reads its choices, then starts monthly from the 1st, alert at 80, by category over all spending`() {
        val food = category("Food")
        val household = tag("household")
        val vm = newForm()

        val state = vm.state.value
        state.editing shouldBe false
        state.notFound shouldBe false
        state.name.text shouldBe ""
        state.limit.text shouldBe ""
        state.periodType shouldBe PeriodType.MONTHLY
        state.startsOn shouldBe LocalDate.of(2026, 11, 1)
        state.endsOn shouldBe null
        state.alertAt.text shouldBe "80"
        state.counting shouldBe CountingMode.AUTO
        state.scopeChosen shouldBe false
        state.choices.categories.active
            .map { it.meta.id } shouldBe listOf(food.meta.id)
        state.choices.tags.active
            .map { it.meta.id } shouldBe listOf(household.meta.id)
    }

    @Test
    fun `the default Starts on follows the period type`() {
        val vm = newForm()
        val expected =
            mapOf(
                PeriodType.WEEKLY to today,
                PeriodType.MONTHLY to LocalDate.of(2026, 11, 1),
                PeriodType.YEARLY to LocalDate.of(2026, 1, 1),
                PeriodType.CUSTOM to today,
                PeriodType.NONE to today,
            )

        PeriodType.entries.forEach { type ->
            vm.onChange(BudgetEditChange.Period(type))
            vm.state.value.periodType shouldBe type
            vm.state.value.startsOn shouldBe expected.getValue(type)
        }
    }

    @Test
    fun `Starts on re-defaults when the type changes only while the user has not edited it`() {
        val untouched = newForm()
        untouched.onChange(BudgetEditChange.Period(PeriodType.YEARLY))
        untouched.state.value.startsOn shouldBe LocalDate.of(2026, 1, 1)
        untouched.onChange(BudgetEditChange.Period(PeriodType.NONE))
        untouched.state.value.startsOn shouldBe today

        val edited = newForm()
        edited.onChange(BudgetEditChange.StartsOn(LocalDate.of(2026, 4, 1)))
        edited.onChange(BudgetEditChange.Period(PeriodType.YEARLY))
        edited.state.value.startsOn shouldBe LocalDate.of(2026, 4, 1)
        edited.onChange(BudgetEditChange.Period(PeriodType.NONE))
        edited.state.value.startsOn shouldBe LocalDate.of(2026, 4, 1)
    }

    @Test
    fun `choosing Fixed dates offers an Ends on a month after the start, and No end drops it`() {
        val vm = newForm()

        vm.onChange(BudgetEditChange.Period(PeriodType.CUSTOM))
        vm.state.value.endsOn shouldBe LocalDate.of(2026, 12, 21)

        vm.onChange(BudgetEditChange.Period(PeriodType.NONE))
        vm.state.value.endsOn shouldBe null
    }

    // --- Create: what is saved

    @Test
    fun `Groceries Rs 8,000 monthly from the 1st over a category and a tag is stored with its first limit`() {
        val groceries = category("Groceries")
        val household = tag("household")
        val vm = newForm()
        vm.fill()
        vm.onChange(BudgetEditChange.ScopeChosen(true))
        vm.onChange(BudgetEditChange.Categories(setOf(groceries.meta.id)))
        vm.onChange(BudgetEditChange.Tags(setOf(household.meta.id)))

        vm.saveAndWait()

        val stored = budgetRows().single()
        stored.name shouldBe "Groceries"
        stored.periodType shouldBe PeriodType.MONTHLY
        stored.anchorDate shouldBe LocalDate.of(2026, 11, 1)
        stored.customEndDate shouldBe null
        stored.countingMode shouldBe CountingMode.AUTO
        stored.scopeKind shouldBe ScopeKind.SELECTED
        stored.categoryIds shouldBe setOf(groceries.meta.id)
        stored.tagIds shouldBe setOf(household.meta.id)
        stored.alertThresholdBps shouldBe 8_000
        limits(stored.meta.id) shouldBe listOf(LocalDate.of(2026, 11, 1) to 800_000L)
        trail(stored.meta.id) shouldBe listOf(AuditAction.CREATE)
    }

    @Test
    fun `a name is trimmed, and the alert level is stored in basis points`() {
        val vm = newForm()
        vm.fill(name = "  Groceries \n")
        vm.onChange(BudgetEditChange.AlertAt(" 95 "))

        vm.saveAndWait()

        val stored = budgetRows().single()
        stored.name shouldBe "Groceries"
        stored.alertThresholdBps shouldBe 9_500
    }

    @Test
    fun `an alert level of 1 and of 100 are both stored`() {
        listOf("1" to 100, "100" to 10_000).forEachIndexed { index, (text, bps) ->
            val vm = newForm()
            vm.fill(name = "Budget $index")
            vm.onChange(BudgetEditChange.AlertAt(text))
            vm.saveAndWait()

            budgetRows().single { it.name == "Budget $index" }.alertThresholdBps shouldBe bps
        }
    }

    @Test
    fun `Goa trip Rs 40,000 with No end and I will add them is a manual budget with no scope`() {
        val vm = newForm()
        vm.fill(name = "Goa trip", limit = "40,000")
        vm.onChange(BudgetEditChange.Period(PeriodType.NONE))
        vm.onChange(BudgetEditChange.Counting(CountingMode.MANUAL))

        vm.saveAndWait()

        val stored = budgetRows().single()
        stored.periodType shouldBe PeriodType.NONE
        stored.anchorDate shouldBe today
        stored.customEndDate shouldBe null
        stored.countingMode shouldBe CountingMode.MANUAL
        stored.scopeKind shouldBe null
        limits(stored.meta.id) shouldBe listOf(today to 4_000_000L)
    }

    @Test
    fun `FY 2026-27 Rs 6,00,000 every year from 1 April is a yearly budget anchored on that date`() {
        val vm = newForm()
        vm.fill(name = "FY 2026-27", limit = "6,00,000")
        vm.onChange(BudgetEditChange.Period(PeriodType.YEARLY))
        vm.onChange(BudgetEditChange.StartsOn(LocalDate.of(2026, 4, 1)))

        vm.saveAndWait()

        val stored = budgetRows().single()
        stored.periodType shouldBe PeriodType.YEARLY
        stored.anchorDate shouldBe LocalDate.of(2026, 4, 1)
        limits(stored.meta.id) shouldBe listOf(LocalDate.of(2026, 4, 1) to 60_000_000L)
    }

    @Test
    fun `Fixed dates stores both dates`() {
        val vm = newForm()
        vm.fill(name = "Wedding")
        vm.onChange(BudgetEditChange.Period(PeriodType.CUSTOM))
        vm.onChange(BudgetEditChange.StartsOn(LocalDate.of(2026, 12, 1)))
        vm.onChange(BudgetEditChange.EndsOn(LocalDate.of(2026, 12, 31)))

        vm.saveAndWait()

        val stored = budgetRows().single()
        stored.periodType shouldBe PeriodType.CUSTOM
        stored.anchorDate shouldBe LocalDate.of(2026, 12, 1)
        stored.customEndDate shouldBe LocalDate.of(2026, 12, 31)
    }

    @Test
    fun `switching from Fixed dates to No end drops the end date, so the saved budget has none`() {
        val vm = newForm()
        vm.fill(name = "Trip")
        vm.onChange(BudgetEditChange.Period(PeriodType.CUSTOM))
        vm.onChange(BudgetEditChange.EndsOn(LocalDate.of(2026, 12, 31)))
        vm.onChange(BudgetEditChange.Period(PeriodType.NONE))

        vm.saveAndWait()

        val stored = budgetRows().single()
        stored.periodType shouldBe PeriodType.NONE
        stored.customEndDate shouldBe null
    }

    @Test
    fun `a scope chosen before switching to I will add them is dropped, not saved`() {
        val groceries = category("Groceries")
        val household = tag("household")
        val vm = newForm()
        vm.fill()
        vm.onChange(BudgetEditChange.ScopeChosen(true))
        vm.onChange(BudgetEditChange.Categories(setOf(groceries.meta.id)))
        vm.onChange(BudgetEditChange.Tags(setOf(household.meta.id)))
        vm.onChange(BudgetEditChange.Counting(CountingMode.MANUAL))

        vm.state.value.categoryIds shouldBe emptySet()
        vm.state.value.tagIds shouldBe emptySet()
        vm.saveAndWait()

        val stored = budgetRows().single()
        stored.countingMode shouldBe CountingMode.MANUAL
        stored.scopeKind shouldBe null
        stored.categoryIds shouldBe emptySet()
        stored.tagIds shouldBe emptySet()
        // Back to by category, the scope starts again from all spending.
        vm.onChange(BudgetEditChange.Counting(CountingMode.AUTO))
        vm.state.value.scopeChosen shouldBe false
    }

    @Test
    fun `All spending saves an overall budget even after a selection was made`() {
        val groceries = category("Groceries")
        val vm = newForm()
        vm.fill()
        vm.onChange(BudgetEditChange.ScopeChosen(true))
        vm.onChange(BudgetEditChange.Categories(setOf(groceries.meta.id)))
        vm.onChange(BudgetEditChange.ScopeChosen(false))

        vm.saveAndWait()

        val stored = budgetRows().single()
        stored.scopeKind shouldBe ScopeKind.OVERALL
        stored.categoryIds shouldBe emptySet()
    }

    @Test
    fun `a sub-category can be the whole scope`() {
        val food = category("Food")
        val snacks = category("Snacks", parent = food)
        val vm = newForm()
        vm.fill()
        vm.onChange(BudgetEditChange.ScopeChosen(true))
        vm.onChange(BudgetEditChange.Categories(setOf(snacks.meta.id)))

        vm.saveAndWait()

        budgetRows().single().categoryIds shouldBe setOf(snacks.meta.id)
    }

    // --- Create: what is refused

    private fun assertRefused(
        vm: BudgetEditViewModel,
        rowsBefore: Int = 0,
    ) {
        val auditBefore = auditRowCount()
        vm.submit()
        shadowOf(Looper.getMainLooper()).idle()
        vm.state.value.saving shouldBe false
        vm.state.value.saved shouldBe false
        budgetRows().size shouldBe rowsBefore
        auditRowCount() shouldBe auditBefore
    }

    @Test
    fun `a blank name shows Required and an over-long one shows its limit, and nothing is saved`() {
        val blank = newForm()
        blank.fill(name = "   ")
        assertRefused(blank)
        blank.state.value.name.error shouldBe FieldError.Required

        val long = newForm()
        long.fill(name = "n".repeat(101))
        assertRefused(long)
        long.state.value.name.error shouldBe FieldError.TooLong(100)
    }

    @Test
    fun `a bad limit shows its fixed error and nothing is saved`() {
        listOf("12.345", "abc", "0", "0.00", "-5", "9".repeat(33), "1e5").forEach { text ->
            val vm = newForm()
            vm.fill(limit = text)
            assertRefused(vm)
            vm.state.value.limit.error shouldBe FieldError.InvalidAmount
            vm.state.value.limit.text shouldBe text
        }
        val blank = newForm()
        blank.fill(limit = "  ")
        assertRefused(blank)
        blank.state.value.limit.error shouldBe FieldError.Required
    }

    @Test
    fun `an alert level that is not a whole number from 1 to 100 in ASCII digits is refused`() {
        val arabicIndic = String(intArrayOf(0x0668, 0x0660), 0, 2)
        val fullWidth = String(intArrayOf(0xFF18, 0xFF10), 0, 2)
        listOf("0", "101", "00", "8 0", "80.5", "-5", "+5", "1000", "99999999999", arabicIndic, fullWidth, "eighty")
            .forEach { text ->
                val vm = newForm()
                vm.fill()
                vm.onChange(BudgetEditChange.AlertAt(text))
                assertRefused(vm)
                vm.state.value.alertAt.error shouldBe FieldError.InvalidPercent
            }
        val blank = newForm()
        blank.fill()
        blank.onChange(BudgetEditChange.AlertAt(""))
        assertRefused(blank)
        blank.state.value.alertAt.error shouldBe FieldError.Required
    }

    @Test
    fun `Fixed dates with an end before the start is refused on the end date`() {
        val vm = newForm()
        vm.fill()
        vm.onChange(BudgetEditChange.Period(PeriodType.CUSTOM))
        vm.onChange(BudgetEditChange.StartsOn(LocalDate.of(2026, 12, 10)))
        vm.onChange(BudgetEditChange.EndsOn(LocalDate.of(2026, 12, 9)))

        assertRefused(vm)

        vm.state.value.endsError shouldBe FieldError.EndsBeforeStart
        // The same day is a one-day budget, which is allowed.
        vm.onChange(BudgetEditChange.EndsOn(LocalDate.of(2026, 12, 10)))
        vm.state.value.endsError shouldBe null
        vm.saveAndWait()
        budgetRows().single().customEndDate shouldBe LocalDate.of(2026, 12, 10)
    }

    @Test
    fun `Choose with nothing chosen is refused instead of quietly counting everything`() {
        val vm = newForm()
        vm.fill()
        vm.onChange(BudgetEditChange.ScopeChosen(true))

        assertRefused(vm)

        vm.state.value.scopeError shouldBe FieldError.Required
    }

    @Test
    fun `a scope of more than 50 items is refused before core sees it`() {
        val vm = newForm()
        vm.fill()
        vm.onChange(BudgetEditChange.ScopeChosen(true))
        vm.onChange(BudgetEditChange.Categories((1..30).map { CategoryId("c$it") }.toSet()))
        vm.onChange(BudgetEditChange.Tags((1..21).map { TagId("t$it") }.toSet()))

        assertRefused(vm)

        vm.state.value.scopeError shouldBe FieldError.TooMany(50)
    }

    @Test
    fun `a name another budget has, in any case, is refused on the name field and nothing is logged`() {
        create("Groceries")
        val vm = newForm()
        vm.fill(name = "GROCERIES")
        ShadowLog.clear()
        val auditBefore = auditRowCount()

        vm.submit()
        awaitMain { vm.state.value.name.error != null }

        vm.state.value.name.error shouldBe FieldError.Duplicate
        vm.state.value.saving shouldBe false
        vm.state.value.saveFailed shouldBe false
        budgetRows().size shouldBe 1
        auditRowCount() shouldBe auditBefore
        appLogs() shouldBe emptyList()
    }

    @Test
    fun `an edit clears its field's error and the save-failed line`() {
        val vm = newForm()
        vm.fill(name = "", limit = "abc")
        assertRefused(vm)

        vm.onChange(BudgetEditChange.Name("Groceries"))
        vm.onChange(BudgetEditChange.Limit("8000"))

        vm.state.value.name.error shouldBe null
        vm.state.value.limit.error shouldBe null
    }

    // --- One save

    @Test
    fun `a second submit while saving is ignored, even with different input`() {
        val vm = newForm()
        vm.fill(name = "Groceries")

        vm.submit()
        vm.state.value.saving shouldBe true
        // Without the guard this would save a second budget named Travel (a different name, so no duplicate refusal).
        vm.onChange(BudgetEditChange.Name("Travel"))
        vm.submit()
        awaitMain { vm.state.value.saved }

        budgetRows().map { it.name } shouldBe listOf("Groceries")
        auditRowCount() shouldBe 3 + 2 // the identity's three, the budget and its revision
    }

    @Test
    fun `submitting again once saved changes nothing`() {
        val vm = newForm()
        vm.fill(name = "Groceries")
        vm.saveAndWait()

        vm.onChange(BudgetEditChange.Name("Travel"))
        vm.submit()
        repeat(5) { shadowOf(Looper.getMainLooper()).idle() }

        budgetRows().map { it.name } shouldBe listOf("Groceries")
        auditRowCount() shouldBe 3 + 2
    }

    @Test
    fun `a submit before the form has loaded is ignored`() {
        ensureIdentity()
        val vm = BudgetEditViewModel(kit.budgets, kit.categories, kit.tags, { now }, null)
        // Not yet awaited: the first read has not finished.
        vm.state.value.loaded shouldBe false

        vm.submit()
        awaitMain { vm.state.value.loaded }

        budgetRows() shouldBe emptyList()
        vm.state.value.name.error shouldBe null
    }

    // --- An unexpected failure

    @Test
    fun `a failing audit keeps the text, resets saving, sets saveFailed and logs only the enum`() {
        val vm = newForm()
        vm.fill(name = "  Secret Groceries ", limit = " 12,345 ")
        audit.failure = IllegalStateException("secret detail Secret Groceries 12345")
        ShadowLog.clear()

        vm.submit()
        awaitMain { vm.state.value.saveFailed }

        val state = vm.state.value
        audit.failedAppends shouldBe 1
        state.saving shouldBe false
        state.saved shouldBe false
        state.name.text shouldBe "  Secret Groceries "
        state.limit.text shouldBe " 12,345 "
        budgetRows() shouldBe emptyList()
        appLogs() shouldBe listOf("entity_save_failed kind=BUDGET")
    }

    @Test
    fun `after a failure a retry saves once, and editing a field clears the message`() {
        val vm = newForm()
        vm.fill()
        audit.failure = IllegalStateException("disk")
        vm.submit()
        awaitMain { vm.state.value.saveFailed }
        vm.onChange(BudgetEditChange.Name("Groceries 2"))
        vm.state.value.saveFailed shouldBe false
        vm.submit()
        awaitMain { vm.state.value.saveFailed }
        audit.failure = null

        vm.submit()
        awaitMain { vm.state.value.saved }

        budgetRows().map { it.name } shouldBe listOf("Groceries 2")
    }
}
