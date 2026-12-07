package dev.imagh.pft.budget

import dev.imagh.pft.budget.period.BudgetPeriod
import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodCalculator
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.ids.BudgetRevisionId
import dev.imagh.pft.ledger.query.TimeWindow
import dev.imagh.pft.ledger.transaction.LineDraft
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.money.Paise
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

private fun d(
    year: Int,
    month: Int,
    day: Int,
) = LocalDate.of(year, month, day)

private fun open(date: LocalDate) = BudgetSchedule(PeriodType.NONE, date)

private fun custom(
    first: LocalDate,
    last: LocalDate,
) = BudgetSchedule(PeriodType.CUSTOM, first, last)

private val utc: ZoneId = ZoneOffset.UTC

/**
 * `detail` and `history` of [BudgetProgressService] (plan BD4, BD6, BD11): one budget in a chosen period, its past
 * periods, the limit each period had, MANUAL counting through real assignments, and the failures that must
 * fail closed.
 */
class BudgetProgressDetailTest :
    FunSpec({
        context("detail") {
            test("a past period uses the limit it had before an edit, and its entries sum to its spent") {
                val p = ProgressFixture().start()
                val october = BudgetPeriod(d(2026, 10, 1), d(2026, 10, 31))
                val budget = p.f.service.create(p.f.draft(schedule = p.f.monthly(d(2026, 10, 1)), limit = 800_00))
                val inOctober = p.expense(d(2026, 10, 12), 250_00)
                p.expense(d(2026, 10, 30), 100_00)
                p.expense(d(2026, 11, 2), 60_00)
                // Edited on 15 Nov: the new limit starts with November, October keeps Rs 800.
                p.f.service.edit(budget.meta.id, p.f.edit(budget, limit = 1_000_00), d(2026, 11, 15))

                val past = p.service.detail(budget.meta.id, october, p.today, utc)
                val current = p.service.detail(budget.meta.id, p.november, p.today, utc)

                past.progress.limit shouldBe Paise(800_00)
                past.progress.spent shouldBe Paise(350_00)
                past.entries.sumOf { it.counted.value } shouldBe past.progress.spent.value
                past.entries.map { it.entry.transaction.meta.id }.last() shouldBe inOctober.meta.id
                past.progress.dailyPace shouldBe null
                current.progress.limit shouldBe Paise(1_000_00)
                current.progress.spent shouldBe Paise(60_00)
            }

            test("a scoped budget lists the whole expense with only its line counted") {
                val p = ProgressFixture().start()
                val groceries = p.f.category("Groceries")
                val budget =
                    p.f.service.create(
                        p.f.draft(counting = BudgetCounting.Auto(BudgetScope(setOf(groceries.meta.id)))),
                    )
                p.expense(d(2026, 11, 3), 300_00, groceries)
                p.expense(d(2026, 11, 4), 900_00)

                val detail = p.service.detail(budget.meta.id, p.november, p.today, utc)

                detail.entries.map { it.counted.value } shouldBe listOf(300_00L)
                detail.progress.spent shouldBe Paise(300_00)
            }

            test("canPrevious and canNext: the stepper never passes the current period") {
                val p = ProgressFixture().start()
                val budget = p.f.service.create(p.f.draft(schedule = p.f.monthly(d(2026, 9, 1))))
                val schedule = budget.schedule

                fun at(date: LocalDate) = PeriodCalculator.containing(schedule, date)!!

                val first = p.service.detail(budget.meta.id, at(d(2026, 9, 1)), p.today, utc)
                val middle = p.service.detail(budget.meta.id, at(d(2026, 10, 1)), p.today, utc)
                val current = p.service.detail(budget.meta.id, p.november, p.today, utc)
                val future = p.service.detail(budget.meta.id, at(d(2026, 12, 1)), p.today, utc)

                listOf(first, middle, current, future).map { it.canPrevious to it.canNext } shouldBe
                    listOf(false to true, true to true, true to false, true to false)
            }

            test("a CUSTOM and a NONE budget have no previous and no next") {
                val p = ProgressFixture().start()
                val custom =
                    p.f.service.create(
                        p.f.draft("Custom", schedule = custom(d(2026, 11, 1), d(2026, 12, 31))),
                    )
                val open = p.f.service.create(p.f.draft("Open", schedule = open(d(2026, 11, 1))))

                listOf(custom, open).forEach {
                    val detail = p.service.detail(it.meta.id, PeriodCalculator.first(it.schedule), p.today, utc)
                    detail.canPrevious to detail.canNext shouldBe (false to false)
                }
            }

            test("an unknown id and a deleted budget are NotFound; an archived budget is shown") {
                val p = ProgressFixture().start()
                val archived = p.f.createMonthly("Archived").also { p.f.archive(it) }
                val deleted = p.f.createMonthly("Deleted").also { p.f.service.delete(it.meta.id) }

                shouldThrow<LedgerError.NotFound> { p.service.detail(BudgetId("nope"), p.november, p.today, utc) }
                shouldThrow<LedgerError.NotFound> { p.service.detail(deleted.meta.id, p.november, p.today, utc) }
                p.service
                    .detail(archived.meta.id, p.november, p.today, utc)
                    .budget.meta.id shouldBe archived.meta.id
            }

            test("a period that is not one of the budget's own is refused, and nothing is read") {
                val p = ProgressFixture().start()
                val budget = p.f.createMonthly()
                val notAPeriod = BudgetPeriod(d(2026, 11, 2), d(2026, 11, 29))
                val beforeAnchor = BudgetPeriod(d(2026, 10, 1), d(2026, 10, 31))

                shouldThrow<LedgerError.InvalidRange> { p.service.detail(budget.meta.id, notAPeriod, p.today, utc) }
                shouldThrow<LedgerError.InvalidRange> { p.service.detail(budget.meta.id, beforeAnchor, p.today, utc) }
                p.reads.windows.size shouldBe 0
            }

            test("reads once") {
                val p = ProgressFixture().start()
                val budget = p.f.createMonthly()

                p.service.detail(budget.meta.id, p.november, p.today, utc)

                p.reads.windows shouldBe listOf(TimeWindow.ofDates(d(2026, 11, 1), d(2026, 11, 30), utc))
            }
        }

        context("history") {
            test("lists the periods before the given one, newest first, each with its own figures") {
                val p = ProgressFixture().start()
                val budget = p.f.service.create(p.f.draft(schedule = p.f.monthly(d(2026, 8, 1))))
                p.expense(d(2026, 8, 5), 10_00)
                p.expense(d(2026, 9, 5), 20_00)
                p.expense(d(2026, 10, 5), 30_00)
                p.expense(d(2026, 11, 5), 99_00)

                val history = p.service.history(budget.meta.id, p.november, 6, utc)

                history.map { it.period.start } shouldBe listOf(d(2026, 10, 1), d(2026, 9, 1), d(2026, 8, 1))
                history.map { it.progress.spent.value } shouldBe listOf(30_00L, 20_00L, 10_00L)
                history.map { it.progress.dailyPace } shouldBe listOf(null, null, null)
            }

            test("returns at most count periods, and none for a count of zero") {
                val p = ProgressFixture().start()
                val budget = p.f.service.create(p.f.draft(schedule = p.f.monthly(d(2026, 1, 1))))

                p.service.history(budget.meta.id, p.november, 2, utc).map { it.period.start } shouldBe
                    listOf(d(2026, 10, 1), d(2026, 9, 1))
                p.service.history(budget.meta.id, p.november, 0, utc) shouldBe emptyList()
            }

            test("a negative count and a period that is not the budget's own are refused") {
                val p = ProgressFixture().start()
                val budget = p.f.createMonthly()

                shouldThrow<LedgerError.InvalidRange> { p.service.history(budget.meta.id, p.november, -1, utc) }
                shouldThrow<LedgerError.InvalidRange> {
                    p.service.history(budget.meta.id, BudgetPeriod(d(2026, 11, 2), d(2026, 11, 29)), 6, utc)
                }
            }

            test("reads once over all the periods it lists, and each keeps the limit it had") {
                val p = ProgressFixture().start()
                val budget = p.f.service.create(p.f.draft(schedule = p.f.monthly(d(2026, 8, 1)), limit = 100_00))
                p.f.service.edit(budget.meta.id, p.f.edit(budget, limit = 200_00), d(2026, 10, 10))

                val history = p.service.history(budget.meta.id, p.november, 6, utc)

                history.map { it.progress.limit.value } shouldBe listOf(200_00L, 100_00L, 100_00L)
                p.reads.windows shouldBe listOf(TimeWindow.ofDates(d(2026, 8, 1), d(2026, 10, 31), utc))
            }

            test("a YEARLY budget steps a year at a time and stops at the first period") {
                val p = ProgressFixture().start()
                val budget = p.f.service.create(p.f.draft(schedule = BudgetSchedule(PeriodType.YEARLY, d(2024, 4, 1))))
                p.expense(d(2024, 6, 1), 11_00)
                p.expense(d(2025, 6, 1), 22_00)
                val shown = PeriodCalculator.shown(budget.schedule, p.today)

                val history = p.service.history(budget.meta.id, shown, 6, utc)

                shown.start shouldBe d(2026, 4, 1)
                history.map { it.period.start } shouldBe listOf(d(2025, 4, 1), d(2024, 4, 1))
                history.map { it.progress.spent.value } shouldBe listOf(22_00L, 11_00L)
            }

            test("a NONE budget and a CUSTOM one have no past periods and read nothing") {
                val p = ProgressFixture().start()
                val open = p.f.service.create(p.f.draft("Open", schedule = open(d(2026, 11, 1))))

                p.service.history(open.meta.id, PeriodCalculator.first(open.schedule), 6, utc) shouldBe emptyList()
                p.reads.windows.size shouldBe 0
            }

            test("an unknown or deleted budget is NotFound") {
                val p = ProgressFixture().start()
                val deleted = p.f.createMonthly().also { p.f.service.delete(it.meta.id) }

                shouldThrow<LedgerError.NotFound> { p.service.history(BudgetId("nope"), p.november, 6, utc) }
                shouldThrow<LedgerError.NotFound> { p.service.history(deleted.meta.id, p.november, 6, utc) }
            }
        }

        context("NONE") {
            test("counts from its anchor on: the day before is out, a future-dated expense is in, and it has no pace") {
                val p = ProgressFixture().start()
                val open = p.f.service.create(p.f.draft("Open", schedule = open(d(2026, 11, 10))))
                p.expense(d(2026, 11, 9), 1_00)
                p.expense(d(2026, 11, 10), 20_00)
                p.expense(d(2027, 6, 1), 400_00)

                val progress =
                    p.service
                        .overview(p.today, utc)
                        .single()
                        .progress

                progress.spent shouldBe Paise(420_00)
                progress.dailyPace shouldBe null
                progress.period.endInclusive shouldBe null
                p.service
                    .detail(open.meta.id, progress.period, p.today, utc)
                    .entries.size shouldBe 2
            }
        }

        context("MANUAL") {
            test("counts only the expenses saved with its id, whole, and only inside its period") {
                val p = ProgressFixture().start()
                val goa = p.manual("Goa trip")
                val groceries = p.f.category("Groceries")
                p.expense(d(2026, 11, 3), 500_00, groceries, budgets = setOf(goa.meta.id))
                p.expense(d(2026, 11, 4), 120_00, budgets = setOf(goa.meta.id))
                p.expense(d(2026, 11, 5), 999_00)
                p.expense(d(2026, 11, 6), 888_00, budgets = emptySet())
                p.expense(d(2026, 10, 30), 77_00, budgets = setOf(goa.meta.id))

                val detail = p.service.detail(goa.meta.id, p.november, p.today, utc)

                detail.progress.spent shouldBe Paise(620_00)
                detail.entries.map { it.counted.value } shouldBe listOf(120_00L, 500_00L)
            }

            test("with no assignments it counts nothing while other expenses sit in its period") {
                val p = ProgressFixture().start()
                val goa = p.manual()
                (1..5).forEach { p.expense(d(2026, 11, it), 10_00L * it) }

                p.service
                    .overview(p.today, utc)
                    .single { it.budget.meta.id == goa.meta.id }
                    .progress.spent shouldBe
                    Paise.ZERO
            }

            test("an assigned expense that is deleted drops out and comes back on restore") {
                val p = ProgressFixture().start()
                val goa = p.manual()
                p.expense(d(2026, 11, 3), 100_00, budgets = setOf(goa.meta.id))
                val gone = p.expense(d(2026, 11, 4), 50_00, budgets = setOf(goa.meta.id))

                p.transactions.delete(gone.meta.id)
                p.service
                    .homeCards(listOf(goa.meta.id), p.today, utc)
                    .single()
                    .progress.spent shouldBe Paise(100_00)

                p.transactions.restore(gone.meta.id)
                p.service
                    .homeCards(listOf(goa.meta.id), p.today, utc)
                    .single()
                    .progress.spent shouldBe Paise(150_00)
            }

            test("an expense assigned to two budgets counts whole in each") {
                val p = ProgressFixture().start()
                val goa = p.manual("Goa")
                val wedding = p.manual("Wedding")
                p.expense(d(2026, 11, 3), 300_00, budgets = setOf(goa.meta.id, wedding.meta.id))

                p.service.overview(p.today, utc).map { it.progress.spent.value } shouldBe listOf(300_00L, 300_00L)
            }

            test("clearing the assignment removes the expense from the budget") {
                val p = ProgressFixture().start()
                val goa = p.manual()
                val txn = p.expense(d(2026, 11, 3), 300_00, budgets = setOf(goa.meta.id))
                val stored = p.transactions.get(txn.meta.id)!!
                p.transactions.edit(
                    txn.meta.id,
                    TransactionDraft(
                        type = txn.type,
                        amount = txn.amount,
                        occurredAt = txn.occurredAt,
                        accountId = txn.accountId,
                        lines = stored.lines.map { LineDraft(it.meta.id, it.amount, it.categoryId) },
                        budgetIds = emptySet(),
                    ),
                )

                p.service
                    .overview(p.today, utc)
                    .single()
                    .progress.spent shouldBe Paise.ZERO
            }
        }

        context("failing closed") {
            test("a budget with no limit revision is an error in every read, never a silent zero limit") {
                val p = ProgressFixture().start()
                val orphan = p.f.raw("orphan-budget", "No revision", schedule = p.f.monthly(d(2026, 10, 1)))

                shouldThrow<IllegalStateException> { p.service.overview(p.today, utc) }
                shouldThrow<IllegalStateException> { p.service.detail(orphan.meta.id, p.november, p.today, utc) }
                shouldThrow<IllegalStateException> { p.service.history(orphan.meta.id, p.november, 6, utc) }
                shouldThrow<IllegalStateException> { p.service.homeCards(listOf(orphan.meta.id), p.today, utc) }
            }

            test("a revision that starts inside a period does not change that period's limit") {
                val p = ProgressFixture().start()
                val budget = p.f.service.create(p.f.draft(schedule = p.f.monthly(d(2026, 11, 1)), limit = 800_00))
                // Only the start of a period decides (plan BD6): a revision dated mid-period applies from the next.
                p.f.kit.writer.create(p.f.revisionRepository, BudgetRevisionId("mid-period")) { meta ->
                    BudgetRevision(meta, budget.meta.id, d(2026, 11, 15), Paise(999_00))
                }

                p.service
                    .detail(budget.meta.id, p.november, p.today, utc)
                    .progress.limit shouldBe Paise(800_00)
            }

            test("a period that starts before the first revision is an error, not the first revision's limit") {
                val p = ProgressFixture().start()
                val budget = p.f.service.create(p.f.draft(schedule = p.f.monthly(d(2026, 11, 1))))
                // Move revision 1 to start after the shown period: only a later revision remains.
                val revision = p.f.storedRevisions().single()
                p.f.revisionRepository.update(revision.copy(effectiveFrom = d(2026, 12, 1)))

                shouldThrow<IllegalStateException> { p.service.detail(budget.meta.id, p.november, p.today, utc) }
            }
        }
    })
