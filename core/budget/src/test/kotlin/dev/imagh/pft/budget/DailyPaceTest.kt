package dev.imagh.pft.budget

import dev.imagh.pft.budget.period.BudgetPeriod
import dev.imagh.pft.money.Paise
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.time.LocalDate

private fun d(
    month: Int,
    day: Int,
    year: Int = 2026,
) = LocalDate.of(year, month, day)

/** What can be spent per remaining day (plan BD7): floored, today counted, null when it has no meaning. */
class DailyPaceTest :
    FunSpec({
        val november = BudgetPeriod(d(11, 1), d(11, 30))

        test("remaining over the days left counting today, floored: Rs 100 over 3 days is Rs 33.33") {
            DailyPace.of(november, Paise(100_00), today = d(11, 28)) shouldBe Paise(33_33)
        }

        test("the last day is all of what remains") {
            DailyPace.of(november, Paise(77_00), today = d(11, 30)) shouldBe Paise(77_00)
        }

        test("the first day spreads over every day of the period") {
            DailyPace.of(november, Paise(30_00), today = d(11, 1)) shouldBe Paise(1_00)
        }

        test("a small positive remainder floors to zero paise but is still a pace, not null") {
            DailyPace.of(november, Paise(1), today = d(11, 28)) shouldBe Paise.ZERO
        }

        test("nothing remaining or over spent is null") {
            DailyPace.of(november, Paise.ZERO, today = d(11, 10)) shouldBe null
            DailyPace.of(november, Paise(-1), today = d(11, 10)) shouldBe null
            DailyPace.of(november, Paise(-50_00), today = d(11, 10)) shouldBe null
        }

        test("a past or a future period is null") {
            DailyPace.of(november, Paise(100_00), today = d(12, 1)) shouldBe null
            DailyPace.of(november, Paise(100_00), today = d(10, 31)) shouldBe null
        }

        test("a month with a clock change has the calendar days: 28 March in London has 4 days left") {
            // Europe/London springs forward on 28 March 2027; days are counted on local dates, so it cannot matter.
            val march = BudgetPeriod(d(3, 1, 2027), d(3, 31, 2027))

            DailyPace.of(march, Paise(40_00), today = d(3, 28, 2027)) shouldBe Paise(10_00)
        }

        test("a YEARLY period on its last day equals the remainder") {
            val year = BudgetPeriod(d(4, 1), d(3, 31, 2027))

            DailyPace.of(year, Paise(9_000_00), today = d(3, 31, 2027)) shouldBe Paise(9_000_00)
            DailyPace.of(year, Paise(36_500_00), today = d(4, 1)) shouldBe Paise(100_00)
        }

        test("an open (NONE) period never has a pace, however much remains") {
            val open = BudgetPeriod(d(11, 1), null)

            DailyPace.of(open, Paise(100_00), today = d(11, 1)) shouldBe null
            DailyPace.of(open, Paise(100_00), today = d(12, 25)) shouldBe null
        }
    })
