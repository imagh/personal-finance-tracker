package dev.imagh.pft.budget

import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.query.SearchPage
import dev.imagh.pft.ledger.query.SpendingQueries
import dev.imagh.pft.ledger.query.TimeWindow
import dev.imagh.pft.money.Paise
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.time.Instant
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
private val kolkata: ZoneId = ZoneId.of("Asia/Kolkata")

/**
 * `overview` and `homeCards` of [BudgetProgressService] (plan BD4, BD17): every budget's shown period over real
 * expenses written through `TransactionService`, with the spending read counted so the "one read" rule is proved.
 */
class BudgetProgressOverviewTest :
    FunSpec({
        context("overview") {
            test("lists each active budget's shown period with its limit and what it counted, overall first") {
                val p = ProgressFixture().start()
                val groceries = p.f.category("Groceries")
                val food =
                    p.f.service.create(
                        p.f.draft("Food", counting = BudgetCounting.Auto(BudgetScope(setOf(groceries.meta.id)))),
                    )
                val all = p.f.service.create(p.f.draft("Everything", limit = 5_000_00))
                p.expense(d(2026, 11, 3), 300_00, groceries)
                p.expense(d(2026, 11, 5), 200_00)

                val summaries = p.service.overview(p.today, utc)

                summaries.map { it.budget.meta.id } shouldBe listOf(all.meta.id, food.meta.id)
                summaries[0].progress.run {
                    period shouldBe p.november
                    limit shouldBe Paise(5_000_00)
                    spent shouldBe Paise(500_00)
                }
                summaries[1].progress.run {
                    limit shouldBe Paise(800_00)
                    spent shouldBe Paise(300_00)
                    dailyPace shouldBe Paise((800_00 - 300_00L) / 11)
                }
            }

            test("an archived budget and a deleted budget are not listed") {
                val p = ProgressFixture().start()
                val kept = p.f.createMonthly("Kept")
                p.f.archive(p.f.createMonthly("Archived"))
                p.f.service.delete(
                    p.f
                        .createMonthly("Deleted")
                        .meta.id,
                )

                p.service.overview(p.today, utc).map { it.budget.meta.id } shouldBe listOf(kept.meta.id)
            }

            test(
                "with includeArchived an archived budget is listed with its figures in one read, a deleted one is not",
            ) {
                val p = ProgressFixture().start()
                val kept = p.f.createMonthly("Kept")
                val old = p.f.createMonthly("Alpha old")
                p.expense(d(2026, 11, 3), 250_00)
                p.f.archive(old)
                p.f.service.delete(
                    p.f
                        .createMonthly("Deleted")
                        .meta.id,
                )

                val summaries = p.service.overview(p.today, utc, includeArchived = true)

                // "Alpha old" sorts before "Kept": the order is lists()', archived or not, never "active first".
                summaries.map { it.budget.meta.id } shouldBe listOf(old.meta.id, kept.meta.id)
                summaries.map { it.budget.meta.isArchived } shouldBe listOf(true, false)
                summaries.first().progress.spent shouldBe Paise(250_00)
                p.reads.windows.size shouldBe 1
            }

            test("budgets are in the order of lists(): overall first, then by name ignoring case, then by id") {
                val p = ProgressFixture().start()
                val tag = p.f.tag()
                val scoped = BudgetCounting.Auto(BudgetScope(tagIds = setOf(tag.meta.id)))
                // Created in an order that is neither the wanted order nor its reverse, so a read that trusts the
                // repository's order (the fake returns newest first) or the creation order is caught.
                val b = p.f.service.create(p.f.draft("b", counting = scoped))
                val z = p.f.service.create(p.f.draft("zeta"))
                val a = p.f.service.create(p.f.draft("A", counting = scoped))
                val c = p.f.service.create(p.f.draft("C", counting = scoped))

                p.service.overview(p.today, utc).map { it.budget.meta.id } shouldBe
                    listOf(z.meta.id, a.meta.id, b.meta.id, c.meta.id)
            }

            test("a deleted transaction drops out and comes back on restore") {
                val p = ProgressFixture().start()
                p.f.createMonthly()
                val gone = p.expense(d(2026, 11, 4), 120_00)
                p.expense(d(2026, 11, 6), 30_00)

                p.transactions.delete(gone.meta.id)
                p.service
                    .overview(p.today, utc)
                    .single()
                    .progress.spent shouldBe Paise(30_00)

                p.transactions.restore(gone.meta.id)
                p.service
                    .overview(p.today, utc)
                    .single()
                    .progress.spent shouldBe Paise(150_00)
            }

            test("an income and a transfer never count") {
                val p = ProgressFixture().start()
                p.f.createMonthly()
                p.expense(d(2026, 11, 4), 40_00)
                p.income(d(2026, 11, 4), 900_00)
                p.transfer(d(2026, 11, 4), 700_00)

                p.service
                    .overview(p.today, utc)
                    .single()
                    .progress.spent shouldBe Paise(40_00)
            }

            test("an expense belongs to the period of its date in the caller's zone, not UTC") {
                val p = ProgressFixture().start()
                p.f.createMonthly()
                // 20:00 UTC on 30 Nov is 01:30 on 1 Dec in Kolkata: November in one zone, December in the other.
                p.expense(d(2026, 11, 30), 75_00, at = Instant.parse("2026-11-30T20:00:00Z"))

                p.service
                    .overview(p.today, utc)
                    .single()
                    .progress.spent shouldBe Paise(75_00)
                p.service
                    .overview(p.today, kolkata)
                    .single()
                    .progress.spent shouldBe Paise.ZERO
            }

            test("with no budgets it reads nothing and returns an empty list") {
                val p = ProgressFixture().start()

                p.service.overview(p.today, utc) shouldBe emptyList()
                p.reads.windows.size shouldBe 0
            }

            test("a budget anchored months ago shows the period holding today, with the limit in force now") {
                val p = ProgressFixture().start()
                val budget = p.f.service.create(p.f.draft(schedule = p.f.monthly(d(2026, 9, 1)), limit = 100_00))
                p.f.service.edit(budget.meta.id, p.f.edit(budget, limit = 300_00), d(2026, 10, 12))
                p.expense(d(2026, 9, 10), 11_00)
                p.expense(d(2026, 11, 10), 22_00)

                val progress =
                    p.service
                        .overview(p.today, utc)
                        .single()
                        .progress

                progress.period shouldBe p.november
                progress.limit shouldBe Paise(300_00)
                progress.spent shouldBe Paise(22_00)
            }

            test("before the anchor it shows the first period and counts nothing from before the anchor") {
                val p = ProgressFixture().start()
                p.f.createMonthly()
                p.expense(d(2026, 10, 20), 500_00)

                val progress =
                    p.service
                        .overview(d(2026, 10, 25), utc)
                        .single()
                        .progress

                progress.period shouldBe p.november
                progress.spent shouldBe Paise.ZERO
                progress.dailyPace shouldBe null
            }
        }

        context("the spending read is made once") {
            test("overview reads once over the union of the shown periods") {
                val p = ProgressFixture().start()
                p.f.createMonthly("Monthly")
                p.f.service.create(p.f.draft("Weekly", schedule = BudgetSchedule(PeriodType.WEEKLY, d(2026, 11, 16))))

                p.service.overview(d(2026, 11, 20), utc)

                // Monthly 1-30 Nov and weekly 16-22 Nov: one window, 1 Nov to the end of 30 Nov.
                p.reads.windows shouldBe listOf(TimeWindow.ofDates(d(2026, 11, 1), d(2026, 11, 30), utc))
            }

            test("with a NONE budget among them it still reads once, and the window is open-ended") {
                val p = ProgressFixture().start()
                p.f.createMonthly("Monthly")
                p.f.service.create(p.f.draft("Open", schedule = open(d(2026, 10, 5))))

                p.service.overview(p.today, utc)

                p.reads.windows shouldBe listOf(TimeWindow.ofDates(d(2026, 10, 5), null, utc))
            }

            test("the union starts at the earliest shown period whatever the order of the budgets") {
                val p = ProgressFixture().start()
                p.f.service.create(p.f.draft("Later", schedule = custom(d(2026, 12, 1), d(2026, 12, 31))))
                p.f.service.create(p.f.draft("Earlier", schedule = custom(d(2026, 6, 1), d(2026, 6, 30))))

                p.service.overview(p.today, utc)

                p.reads.windows shouldBe listOf(TimeWindow.ofDates(d(2026, 6, 1), d(2026, 12, 31), utc))
            }

            test("each of two budgets counts only the expenses inside its own period, from the one read") {
                val p = ProgressFixture().start()
                val monthly = p.f.createMonthly("Monthly")
                val weekly =
                    p.f.service.create(
                        p.f.draft("Weekly", schedule = BudgetSchedule(PeriodType.WEEKLY, d(2026, 11, 16))),
                    )
                p.expense(d(2026, 11, 2), 10_00)
                p.expense(d(2026, 11, 17), 20_00)
                p.expense(d(2026, 11, 23), 40_00)

                val spent =
                    p.service.overview(d(2026, 11, 20), utc).associate { it.budget.meta.id to it.progress.spent.value }

                spent shouldBe mapOf(monthly.meta.id to 70_00L, weekly.meta.id to 20_00L)
                p.reads.windows.size shouldBe 1
            }

            test("a period starts at its first instant and ends before the first instant of the next day") {
                val p = ProgressFixture().start()
                p.f.createMonthly("Monthly")
                p.f.service.create(p.f.draft("Weekly", schedule = BudgetSchedule(PeriodType.WEEKLY, d(2026, 11, 16))))
                p.expense(d(2026, 11, 15), 1_00, at = Instant.parse("2026-11-15T23:59:59.999Z"))
                p.expense(d(2026, 11, 16), 2_00, at = Instant.parse("2026-11-16T00:00:00Z"))
                p.expense(d(2026, 11, 22), 4_00, at = Instant.parse("2026-11-22T23:59:59.999Z"))
                p.expense(d(2026, 11, 23), 8_00, at = Instant.parse("2026-11-23T00:00:00Z"))

                val spent = p.service.overview(d(2026, 11, 20), utc).map { it.budget.name to it.progress.spent.value }

                spent.toMap() shouldBe mapOf("Monthly" to 15_00L, "Weekly" to 6_00L)
            }

            test("a period's edges are in the caller's zone when the read is wider than the period") {
                val p = ProgressFixture().start()
                p.f.createMonthly("Monthly")
                p.f.service.create(p.f.draft("Weekly", schedule = BudgetSchedule(PeriodType.WEEKLY, d(2026, 11, 16))))
                // 19:00 UTC on 22 Nov is 00:30 on 23 Nov in Kolkata: still the week in UTC, the next week in IST.
                p.expense(d(2026, 11, 22), 5_00, at = Instant.parse("2026-11-22T19:00:00Z"))

                val inUtc =
                    p.service.overview(d(2026, 11, 20), utc).associate {
                        it.budget.name to
                            it.progress.spent.value
                    }
                val inKolkata =
                    p.service.overview(d(2026, 11, 20), kolkata).associate { it.budget.name to it.progress.spent.value }

                inUtc shouldBe mapOf("Monthly" to 5_00L, "Weekly" to 5_00L)
                inKolkata shouldBe mapOf("Monthly" to 5_00L, "Weekly" to 0L)
            }

            test("it is not capped: more expenses than a search page holds are all counted") {
                val p = ProgressFixture().start()
                p.f.createMonthly()
                val many = (1..SearchPage.FETCH_ROWS + 1).map { entry("t$it", 1) }
                val uncapped =
                    BudgetProgressService(
                        p.kit.store,
                        p.f.budgetRepository,
                        p.f.revisionRepository,
                        object : SpendingQueries {
                            override suspend fun spendingBetween(window: TimeWindow) = many
                        },
                        p.kit.categoryRepository,
                    )

                uncapped
                    .overview(p.today, utc)
                    .single()
                    .progress.spent shouldBe Paise(many.size.toLong())
            }
        }

        context("homeCards") {
            test("returns the pinned budgets in pin order, whatever their period or counting mode") {
                val p = ProgressFixture().start()
                val monthly = p.f.createMonthly("Monthly")
                val open = p.manual("Open", open(d(2026, 10, 1)))
                val yearly =
                    p.f.service.create(p.f.draft("Yearly", schedule = BudgetSchedule(PeriodType.YEARLY, d(2026, 4, 1))))
                p.expense(d(2026, 11, 3), 100_00, budgets = setOf(open.meta.id))

                val cards = p.service.homeCards(listOf(yearly.meta.id, monthly.meta.id, open.meta.id), p.today, utc)

                cards.map { it.budget.meta.id } shouldBe listOf(yearly.meta.id, monthly.meta.id, open.meta.id)
                cards.map { it.progress.spent.value } shouldBe listOf(100_00L, 100_00L, 100_00L)
                cards.map { it.progress.period.endInclusive } shouldBe listOf(d(2027, 3, 31), d(2026, 11, 30), null)
            }

            test("skips an unknown, a deleted and an archived id and keeps the order of the others") {
                val p = ProgressFixture().start()
                val first = p.f.createMonthly("First")
                val archived = p.f.createMonthly("Archived").also { p.f.archive(it) }
                val deleted = p.f.createMonthly("Deleted").also { p.f.service.delete(it.meta.id) }
                val last = p.f.createMonthly("Last")
                val unknown = BudgetId("no-such-budget")

                val cards =
                    p.service.homeCards(
                        listOf(last.meta.id, unknown, archived.meta.id, deleted.meta.id, first.meta.id),
                        p.today,
                        utc,
                    )

                cards.map { it.budget.meta.id } shouldBe listOf(last.meta.id, first.meta.id)
            }

            test("no pins is an empty list with no read, and a budget that was not pinned is never added") {
                val p = ProgressFixture().start()
                val pinned = p.f.createMonthly("Pinned")
                p.f.createMonthly("Not pinned")

                p.service.homeCards(emptyList(), p.today, utc) shouldBe emptyList()
                p.reads.windows.size shouldBe 0

                p.service.homeCards(listOf(pinned.meta.id), p.today, utc).map { it.budget.meta.id } shouldBe
                    listOf(pinned.meta.id)
            }

            test("a repeated id is one card") {
                val p = ProgressFixture().start()
                val b = p.f.createMonthly()

                p.service.homeCards(listOf(b.meta.id, b.meta.id), p.today, utc).size shouldBe 1
            }

            test("reads once for all the pinned budgets") {
                val p = ProgressFixture().start()
                val a = p.f.createMonthly("A")
                val b = p.manual("B", open(d(2026, 9, 1)))

                p.service.homeCards(listOf(a.meta.id, b.meta.id), p.today, utc)

                p.reads.windows.size shouldBe 1
            }
        }
    })
