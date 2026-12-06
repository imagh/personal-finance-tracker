package dev.imagh.pft.app.ui.budgets

import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.awaitSettled
import dev.imagh.pft.budget.BudgetCounting
import dev.imagh.pft.budget.BudgetEdit
import dev.imagh.pft.budget.BudgetScope
import dev.imagh.pft.budget.BudgetStatus
import dev.imagh.pft.budget.period.BudgetPeriod
import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.category.CategoryColour
import dev.imagh.pft.ledger.category.CategoryDraft
import dev.imagh.pft.ledger.category.CategoryKind
import dev.imagh.pft.ledger.query.LedgerEntry
import dev.imagh.pft.money.Paise
import io.kotest.matchers.shouldBe
import org.junit.Test
import java.time.LocalDate

/**
 * [BudgetDetailViewModel]'s reading (plan BD11, D4d): which period it shows, what it reads and how often, the
 * saved period treated as untrusted, the stepper's ends, the past periods, what counts and the names it covers.
 * Real in-memory Room through the production wiring; the actions are `BudgetDetailViewModelActionsTest`'s.
 */
internal class BudgetDetailViewModelTest : BudgetDetailViewModelTestBase() {
    private fun nov(day: Int) = LocalDate.of(2026, 11, day)

    private val november = BudgetPeriod(nov(1), nov(30))

    // --- the period shown

    @Test
    fun `it shows the current period with its figures, the day it read and the names it needs`() {
        start()
        val id = create("Groceries").meta.id
        expense(rupees = 6_500)

        val state = detail(id.value).state.value

        state.notFound shouldBe false
        state.today shouldBe today
        state.detail
            ?.progress
            ?.period shouldBe november
        state.detail
            ?.progress
            ?.spent shouldBe Paise(650_000)
        state.detail
            ?.progress
            ?.status shouldBe BudgetStatus.AT_THRESHOLD
        state.detail
            ?.budget
            ?.name shouldBe "Groceries"
    }

    @Test
    fun `it reads the spending once at start, the first resume reads nothing and a later resume reads again`() {
        start()
        val id = create("Groceries").meta.id
        expense(rupees = 100)

        val vm = detail(id.value)
        spendingReads.reads shouldBe 1

        vm.onResume()
        database.awaitSettled()
        spendingReads.reads shouldBe 1

        vm.onResume()
        awaitMain { spendingReads.reads == 2 }
        spendingReads.reads shouldBe 2
    }

    @Test
    fun `a saved period that is not a start of this budget's periods shows the current period`() {
        start()
        val id = create("Groceries", schedule = monthly(LocalDate.of(2026, 9, 1))).meta.id
        val bad =
            listOf(
                "garbage",
                "",
                "2026-13-45",
                "0000-00-00",
                "2026-10-15",
                "2026-10-02",
                "2026-08-01",
                "2026-12-01",
                "2027-11-01",
                "2026-11-01T00:00",
                " 2026-10-01",
            )

        bad.forEach { raw ->
            val vm = detail(id.value, period = raw)
            val shown =
                vm.state.value.detail
                    ?.progress
                    ?.period
            (raw to shown) shouldBe (raw to november)
            vm.savedPeriod() shouldBe "2026-11-01"
        }
    }

    @Test
    fun `a saved period that is a start of this budget's periods shows that period with the limit it had`() {
        start()
        val budget = create("Groceries", limit = 800_000, schedule = monthly(LocalDate.of(2026, 9, 1)))
        blocking {
            kit.budgets.edit(budget.meta.id, BudgetEdit(budget.name, Paise(900_000), budget.scope, 8_000), today)
        }

        val october = detail(budget.meta.id.value, period = "2026-10-01").state.value.detail

        october?.progress?.period shouldBe BudgetPeriod(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31))
        october?.progress?.limit shouldBe Paise(800_000)
        october?.canNext shouldBe true
        october?.canPrevious shouldBe true
        detail(budget.meta.id.value)
            .state.value.detail
            ?.progress
            ?.limit shouldBe Paise(900_000)
    }

    @Test
    fun `back at the first period is impossible, and so is going on from the current one, with no read`() {
        start()
        val id = create("Groceries").meta.id
        val vm = detail(id.value)
        val reads = spendingReads.reads

        vm.state.value.detail
            ?.canPrevious shouldBe false
        vm.state.value.detail
            ?.canNext shouldBe false
        vm.show(PeriodStep.Previous)
        vm.show(PeriodStep.Next)
        database.awaitSettled()

        spendingReads.reads shouldBe reads
        vm.state.value.detail
            ?.progress
            ?.period shouldBe november
        vm.savedPeriod() shouldBe "2026-11-01"
    }

    @Test
    fun `stepping back and forth shows the neighbouring periods and keeps the shown start in the saved state`() {
        start()
        val id = create("Groceries", schedule = monthly(LocalDate.of(2026, 9, 1))).meta.id
        expense(rupees = 700, at = "2026-10-15T06:30:00Z")
        val vm = detail(id.value)

        vm.show(PeriodStep.Previous)
        vm.awaitPeriod("2026-10-01")
        vm.savedPeriod() shouldBe "2026-10-01"
        vm.state.value.detail
            ?.progress
            ?.spent shouldBe Paise(70_000)
        vm.state.value.detail
            ?.progress
            ?.period
            ?.start shouldBe LocalDate.of(2026, 10, 1)
        vm.state.value.detail
            ?.canNext shouldBe true

        vm.show(PeriodStep.Next)
        vm.awaitPeriod("2026-11-01")
        vm.savedPeriod() shouldBe "2026-11-01"
        vm.state.value.detail
            ?.progress
            ?.spent shouldBe Paise(0)
        vm.state.value.detail
            ?.canNext shouldBe false
    }

    @Test
    fun `opening a past period shows it, and a start that is not one of its periods falls back to the current one`() {
        start()
        val id = create("Groceries", schedule = monthly(LocalDate.of(2026, 9, 1))).meta.id
        val vm = detail(id.value)

        vm.show(PeriodStep.Open(LocalDate.of(2026, 9, 1)))
        vm.awaitPeriod("2026-09-01")
        vm.savedPeriod() shouldBe "2026-09-01"
        vm.state.value.detail
            ?.canPrevious shouldBe false

        vm.show(PeriodStep.Open(LocalDate.of(2026, 9, 17)))
        vm.awaitPeriod("2026-11-01")
        vm.savedPeriod() shouldBe "2026-11-01"
    }

    @Test
    fun `a budget that has not started shows its first period`() {
        start()
        val id = create("Soon", schedule = monthly(LocalDate.of(2026, 12, 1))).meta.id

        val state = detail(id.value).state.value

        state.detail
            ?.progress
            ?.period
            ?.start shouldBe LocalDate.of(2026, 12, 1)
        state.detail
            ?.canPrevious shouldBe false
        state.detail
            ?.canNext shouldBe false
    }

    @Test
    fun `a fixed-dates budget has one period, so the saved value is ignored and there is nothing to step to`() {
        start()
        val custom = BudgetSchedule(PeriodType.CUSTOM, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 31))
        val id = create("Trip", schedule = custom).meta.id
        val vm = detail(id.value, period = "2026-10-01")

        vm.state.value.detail
            ?.progress
            ?.period shouldBe BudgetPeriod(nov(1), LocalDate.of(2026, 12, 31))
        vm.state.value.detail
            ?.canPrevious shouldBe false
        vm.state.value.detail
            ?.canNext shouldBe false
        vm.state.value.past shouldBe emptyList()
        val reads = spendingReads.reads

        vm.show(PeriodStep.Previous)
        vm.show(PeriodStep.Next)
        vm.show(PeriodStep.Open(nov(1)))
        database.awaitSettled()
        spendingReads.reads shouldBe reads

        vm.state.value.detail
            ?.progress
            ?.period
            ?.endInclusive shouldBe LocalDate.of(2026, 12, 31)
        vm.savedPeriod() shouldBe null
    }

    @Test
    fun `a no-end budget shows its open period, with no past periods and no daily pace`() {
        start()
        val id = create("Goa", schedule = BudgetSchedule(PeriodType.NONE, LocalDate.of(2026, 11, 1))).meta.id
        expense(rupees = 1_000)

        val state = detail(id.value).state.value

        state.detail
            ?.progress
            ?.period
            ?.endInclusive shouldBe null
        state.detail
            ?.progress
            ?.dailyPace shouldBe null
        state.detail
            ?.progress
            ?.spent shouldBe Paise(100_000)
        state.past shouldBe emptyList()
    }

    @Test
    fun `a yearly budget steps a year at a time`() {
        start()
        val schedule = BudgetSchedule(PeriodType.YEARLY, LocalDate.of(2025, 4, 1))
        val id = create("FY", schedule = schedule).meta.id
        val vm = detail(id.value)

        vm.state.value.detail
            ?.progress
            ?.period shouldBe BudgetPeriod(LocalDate.of(2026, 4, 1), LocalDate.of(2027, 3, 31))
        vm.show(PeriodStep.Previous)
        vm.awaitPeriod("2025-04-01")
        vm.state.value.detail
            ?.progress
            ?.period shouldBe BudgetPeriod(LocalDate.of(2025, 4, 1), LocalDate.of(2026, 3, 31))
    }

    // --- past periods

    @Test
    fun `the past periods are the ones before the shown one, newest first, each with its own limit and spend`() {
        start()
        val budget = create("Groceries", limit = 800_000, schedule = monthly(LocalDate.of(2026, 8, 1)))
        expense(rupees = 300, at = "2026-09-10T06:30:00Z")
        blocking {
            kit.budgets.edit(budget.meta.id, BudgetEdit(budget.name, Paise(900_000), budget.scope, 8_000), today)
        }

        val vm = detail(budget.meta.id.value)

        vm.state.value.past
            .map { it.period.start } shouldBe
            listOf(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 9, 1), LocalDate.of(2026, 8, 1))
        vm.state.value.past
            .map { it.progress.limit } shouldBe listOf(Paise(800_000), Paise(800_000), Paise(800_000))
        vm.state.value.past[1]
            .progress.spent shouldBe Paise(30_000)

        vm.show(PeriodStep.Open(LocalDate.of(2026, 9, 1)))
        vm.awaitPeriod("2026-09-01")
        vm.state.value.past
            .map { it.period.start } shouldBe listOf(LocalDate.of(2026, 8, 1))
    }

    @Test
    fun `at most six past periods are listed`() {
        start()
        val id = create("Groceries", schedule = monthly(LocalDate.of(2026, 1, 1))).meta.id

        val past = detail(id.value).state.value.past

        past.map { it.period.start } shouldBe listOf(10, 9, 8, 7, 6, 5).map { LocalDate.of(2026, it, 1) }
    }

    @Test
    fun `a budget at its first period lists no past periods and reads no history`() {
        start()
        val id = create("Groceries").meta.id

        detail(id.value).state.value.past shouldBe emptyList()
        spendingReads.reads shouldBe 1
    }

    // --- what counts

    @Test
    fun `the entries are the counted expenses, grouped by their day in the clock's zone, newest first`() {
        start()
        val id = create("Groceries").meta.id
        // 23:30 IST on the 9th and 00:30 IST on the 10th are both the 9th in UTC: the days are the zone's, not UTC's.
        val late = expense(rupees = 100, at = "2026-11-09T18:00:00Z")
        val early = expense(rupees = 200, at = "2026-11-09T19:00:00Z")
        val newest = expense(rupees = 300, at = "2026-11-12T06:30:00Z")

        val state = detail(id.value).state.value

        state.days.map { it.day } shouldBe listOf(nov(12), nov(10), nov(9))
        state.days
            .map { day ->
                day.entries.map {
                    (it as LedgerEntry.Single)
                        .transaction.meta.id.value
                }
            } shouldBe
            listOf(listOf(newest.value), listOf(early.value), listOf(late.value))
        state.counted[newest] shouldBe Paise(30_000)
    }

    @Test
    fun `an itemised expense counts only the matching items, and the counted amounts add up to the spend`() {
        start()
        val groceries =
            blocking {
                kit.categories.create(
                    null,
                    CategoryKind.EXPENSE,
                    CategoryDraft("Groceries", CategoryColour.OLIVE, null),
                )
            }
        val household =
            blocking {
                kit.categories.create(
                    null,
                    CategoryKind.EXPENSE,
                    CategoryDraft("Household", CategoryColour.CORAL, null),
                )
            }
        val scope = BudgetCounting.Auto(BudgetScope(categoryIds = setOf(groceries.meta.id)))
        val id = create("Groceries", counting = scope).meta.id
        val whole =
            blocking {
                kit.transactions.create(
                    dev.imagh.pft.ledger.transaction.TransactionDraft(
                        dev.imagh.pft.ledger.transaction.TransactionType.EXPENSE,
                        Paise(200_000),
                        java.time.Instant.parse("2026-11-10T06:30:00Z"),
                        checkNotNull(account),
                        lines =
                            listOf(
                                dev.imagh.pft.ledger.transaction.LineDraft(
                                    amount = Paise(120_000),
                                    categoryId = groceries.meta.id,
                                ),
                                dev.imagh.pft.ledger.transaction.LineDraft(
                                    amount = Paise(80_000),
                                    categoryId = household.meta.id,
                                ),
                            ),
                    ),
                )
            }.transaction.meta.id
        expense(rupees = 6_500, categoryId = groceries.meta.id)

        val state = detail(id.value).state.value

        state.counted[whole] shouldBe Paise(120_000)
        state.counted.values.fold(Paise.ZERO) { sum, part -> sum + part } shouldBe state.detail?.progress?.spent
        state.detail
            ?.progress
            ?.spent shouldBe Paise(770_000)
    }

    @Test
    fun `a manual budget lists exactly the transactions assigned to it, at their whole amounts`() {
        start()
        val manual = create("Goa", counting = BudgetCounting.Manual).meta.id
        val mine = expense(rupees = 1_000, budgetIds = setOf(manual))
        expense(rupees = 5_000)

        val state = detail(manual.value).state.value

        state.counted shouldBe mapOf(mine to Paise(100_000))
        state.detail
            ?.progress
            ?.spent shouldBe Paise(100_000)
    }

    // --- names, pins, not found

    @Test
    fun `covers names its categories and tags, an archived one plainly and a deleted one marked as deleted`() {
        start()
        // Created in an order that is neither the sorted order nor its reverse, for categories and tags alike.
        val archived =
            blocking {
                kit.categories.create(
                    null,
                    CategoryKind.EXPENSE,
                    CategoryDraft("Retired", CategoryColour.ROSE, null),
                )
            }
        val live =
            blocking {
                kit.categories.create(
                    null,
                    CategoryKind.EXPENSE,
                    CategoryDraft("Groceries", CategoryColour.OLIVE, null),
                )
            }
        val old =
            blocking {
                kit.categories.create(
                    null,
                    CategoryKind.EXPENSE,
                    CategoryDraft("Old", CategoryColour.CORAL, null),
                )
            }
        val zebra = blocking { kit.tags.create("Zebra") }
        val household = blocking { kit.tags.create("household") }
        val scope =
            BudgetScope(setOf(archived.meta.id, live.meta.id, old.meta.id), setOf(zebra.meta.id, household.meta.id))
        val id = create("Mixed", counting = BudgetCounting.Auto(scope)).meta.id
        blocking {
            kit.categories.archive(archived.meta.id)
            kit.categories.delete(old.meta.id)
        }

        val covers = detail(id.value).state.value.covers

        covers shouldBe
            listOf(
                ScopeName("Groceries", deleted = false),
                ScopeName("Old", deleted = true),
                ScopeName("Retired", deleted = false),
                ScopeName("household", deleted = false),
                ScopeName("Zebra", deleted = false),
            )
    }

    @Test
    fun `an overall budget covers nothing in particular and a manual one has no scope to name`() {
        start()
        val overall = create("All").meta.id
        val manual = create("Goa", counting = BudgetCounting.Manual).meta.id

        detail(overall.value).state.value.covers shouldBe emptyList()
        detail(manual.value).state.value.covers shouldBe emptyList()
    }

    @Test
    fun `pinned says whether the budget is on Home and full says no place is left for it`() {
        start()
        val mine = create("Mine").meta.id
        val others = (1..6).map { create("Other $it").meta.id }
        val before = detail(mine.value).state.value
        before.pinned shouldBe false
        before.homeFull shouldBe false

        blocking { others.forEach { kit.budgets.setShownOnHome(it, true) } }
        val full = detail(mine.value).state.value
        full.pinned shouldBe false
        full.homeFull shouldBe true

        blocking { kit.budgets.setShownOnHome(others.first(), false) }
        blocking { kit.budgets.setShownOnHome(mine, true) }
        val mineShown = detail(mine.value).state.value
        mineShown.pinned shouldBe true
        mineShown.homeFull shouldBe false
    }

    @Test
    fun `an unknown, deleted, blank or missing id is not found, with nothing logged`() {
        start()
        val gone = create("Gone").meta.id
        blocking { kit.budgets.delete(gone) }
        listOf("nope", "   ", gone.value, null, "a/b?c=d").forEach { raw ->
            val state = detail(raw).state.value
            (raw to state.notFound) shouldBe (raw to true)
            state.detail shouldBe null
        }
        logged() shouldBe emptyList()
    }
}
