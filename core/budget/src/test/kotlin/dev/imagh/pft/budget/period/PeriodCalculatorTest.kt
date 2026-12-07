package dev.imagh.pft.budget.period

import dev.imagh.pft.ledger.validation.LedgerError
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import java.time.DayOfWeek

class PeriodCalculatorTest :
    FunSpec({
        fun monthly(anchor: java.time.LocalDate) = BudgetSchedule(PeriodType.MONTHLY, anchor)

        fun yearly(anchor: java.time.LocalDate) = BudgetSchedule(PeriodType.YEARLY, anchor)

        context("MONTHLY") {
            test("anchored on the 1st it gives calendar months") {
                val schedule = monthly(d(2026, 1, 1))
                periodsFrom(schedule, 3) shouldBe
                    listOf(
                        period(d(2026, 1, 1), d(2026, 1, 31)),
                        period(d(2026, 2, 1), d(2026, 2, 28)),
                        period(d(2026, 3, 1), d(2026, 3, 31)),
                    )
                PeriodCalculator.containing(schedule, d(2026, 2, 28)) shouldBe period(d(2026, 2, 1), d(2026, 2, 28))
            }

            test("anchored on the 31st it starts on 31 Jan, 28 Feb, 31 Mar and 30 Apr, computed from the anchor") {
                val schedule = monthly(d(2027, 1, 31))
                periodsFrom(schedule, 4) shouldBe
                    listOf(
                        period(d(2027, 1, 31), d(2027, 2, 27)),
                        period(d(2027, 2, 28), d(2027, 3, 30)),
                        // 31 Mar, not 28 Mar: chaining from February's start would stick on the 28th.
                        period(d(2027, 3, 31), d(2027, 4, 29)),
                        period(d(2027, 4, 30), d(2027, 5, 30)),
                    )
            }

            test("anchored on the 31st it starts on 29 Feb in a leap year") {
                periodsFrom(monthly(d(2028, 1, 31)), 3) shouldBe
                    listOf(
                        period(d(2028, 1, 31), d(2028, 2, 28)),
                        period(d(2028, 2, 29), d(2028, 3, 30)),
                        period(d(2028, 3, 31), d(2028, 4, 29)),
                    )
            }

            test("containing finds a later period straight from the anchor, past a short month") {
                val schedule = monthly(d(2027, 1, 31))
                PeriodCalculator.containing(schedule, d(2027, 3, 30)) shouldBe period(d(2027, 2, 28), d(2027, 3, 30))
                PeriodCalculator.containing(schedule, d(2027, 3, 31)) shouldBe period(d(2027, 3, 31), d(2027, 4, 29))
                PeriodCalculator.containing(schedule, d(2030, 6, 15)) shouldBe period(d(2030, 5, 31), d(2030, 6, 29))
            }

            test("anchored on the 15th it spans two calendar months") {
                val schedule = monthly(d(2026, 1, 15))
                periodsFrom(schedule, 2) shouldBe
                    listOf(
                        period(d(2026, 1, 15), d(2026, 2, 14)),
                        period(d(2026, 2, 15), d(2026, 3, 14)),
                    )
                PeriodCalculator.containing(schedule, d(2026, 2, 14)) shouldBe period(d(2026, 1, 15), d(2026, 2, 14))
            }

            test("it crosses a year end") {
                PeriodCalculator.containing(monthly(d(2026, 1, 15)), d(2027, 1, 3)) shouldBe
                    period(d(2026, 12, 15), d(2027, 1, 14))
            }
        }

        context("YEARLY") {
            test("anchored on 1 April it gives Indian financial years") {
                periodsFrom(yearly(d(2026, 4, 1)), 2) shouldBe
                    listOf(
                        period(d(2026, 4, 1), d(2027, 3, 31)),
                        period(d(2027, 4, 1), d(2028, 3, 31)),
                    )
            }

            test("anchored on 29 Feb it starts on 28 Feb in a common year and on 29 Feb again in the next leap year") {
                periodsFrom(yearly(d(2028, 2, 29)), 6) shouldBe
                    listOf(
                        period(d(2028, 2, 29), d(2029, 2, 27)),
                        period(d(2029, 2, 28), d(2030, 2, 27)),
                        period(d(2030, 2, 28), d(2031, 2, 27)),
                        period(d(2031, 2, 28), d(2032, 2, 28)),
                        // 29 Feb again, not 28 Feb: the start is computed from the anchor.
                        period(d(2032, 2, 29), d(2033, 2, 27)),
                        period(d(2033, 2, 28), d(2034, 2, 27)),
                    )
            }

            test("containing picks the right 29 Feb anchored period around the leap days") {
                val schedule = yearly(d(2028, 2, 29))
                PeriodCalculator.containing(schedule, d(2029, 2, 27)) shouldBe period(d(2028, 2, 29), d(2029, 2, 27))
                PeriodCalculator.containing(schedule, d(2029, 2, 28)) shouldBe period(d(2029, 2, 28), d(2030, 2, 27))
                PeriodCalculator.containing(schedule, d(2032, 2, 28)) shouldBe period(d(2031, 2, 28), d(2032, 2, 28))
                PeriodCalculator.containing(schedule, d(2032, 2, 29)) shouldBe period(d(2032, 2, 29), d(2033, 2, 27))
            }

            test("anchored on 31 December the periods cross the calendar year") {
                periodsFrom(yearly(d(2026, 12, 31)), 2) shouldBe
                    listOf(
                        period(d(2026, 12, 31), d(2027, 12, 30)),
                        period(d(2027, 12, 31), d(2028, 12, 30)),
                    )
                PeriodCalculator.containing(yearly(d(2026, 12, 31)), d(2027, 6, 1)) shouldBe
                    period(d(2026, 12, 31), d(2027, 12, 30))
            }
        }

        context("WEEKLY") {
            test("a Monday anchor gives Monday to Sunday") {
                val monday = d(2026, 11, 30)
                monday.dayOfWeek shouldBe DayOfWeek.MONDAY
                val schedule = BudgetSchedule(PeriodType.WEEKLY, monday)
                periodsFrom(schedule, 2) shouldBe
                    listOf(
                        period(d(2026, 11, 30), d(2026, 12, 6)),
                        period(d(2026, 12, 7), d(2026, 12, 13)),
                    )
                PeriodCalculator.containing(schedule, d(2026, 12, 6)) shouldBe period(d(2026, 11, 30), d(2026, 12, 6))
                PeriodCalculator.containing(schedule, d(2027, 11, 30)) shouldBe period(d(2027, 11, 29), d(2027, 12, 5))
            }
        }

        context("CUSTOM") {
            val schedule = BudgetSchedule(PeriodType.CUSTOM, d(2026, 12, 20), d(2027, 1, 5))
            val only = period(d(2026, 12, 20), d(2027, 1, 5))

            test("it is one range, and a date outside it has no period") {
                PeriodCalculator.first(schedule) shouldBe only
                PeriodCalculator.containing(schedule, d(2026, 12, 20)) shouldBe only
                PeriodCalculator.containing(schedule, d(2027, 1, 5)) shouldBe only
                PeriodCalculator.containing(schedule, d(2026, 12, 19)) shouldBe null
                PeriodCalculator.containing(schedule, d(2027, 1, 6)) shouldBe null
            }

            test("it has no neighbours and no past periods") {
                PeriodCalculator.previous(schedule, only) shouldBe null
                PeriodCalculator.next(schedule, only) shouldBe null
                PeriodCalculator.previousPeriods(schedule, only, 6).shouldBeEmpty()
            }

            test("shown is the range before, during and after it") {
                PeriodCalculator.shown(schedule, d(2026, 1, 1)) shouldBe only
                PeriodCalculator.shown(schedule, d(2026, 12, 25)) shouldBe only
                PeriodCalculator.shown(schedule, d(2030, 1, 1)) shouldBe only
            }
        }

        context("NONE") {
            val anchor = d(2026, 4, 1)
            val schedule = BudgetSchedule(PeriodType.NONE, anchor)
            val open = period(anchor, null)

            test("it is one open period from the anchor on") {
                PeriodCalculator.first(schedule) shouldBe open
                PeriodCalculator.containing(schedule, anchor) shouldBe open
                PeriodCalculator.containing(schedule, anchor.plusYears(50)) shouldBe open
                open.endInclusive shouldBe null
                open.days shouldBe null
            }

            test("the day before the anchor has no period") {
                PeriodCalculator.containing(schedule, anchor.minusDays(1)) shouldBe null
            }

            test("it has no neighbours and no past periods") {
                PeriodCalculator.previous(schedule, open) shouldBe null
                PeriodCalculator.next(schedule, open) shouldBe null
                PeriodCalculator.previousPeriods(schedule, open, 6).shouldBeEmpty()
            }

            test("shown before the anchor is that period") {
                PeriodCalculator.shown(schedule, anchor.minusYears(1)) shouldBe open
                PeriodCalculator.shown(schedule, anchor.plusYears(1)) shouldBe open
            }
        }

        context("edges of a repeating schedule") {
            test("a date before the anchor has no period") {
                PeriodType.entries.forEach { type ->
                    val end = if (type == PeriodType.CUSTOM) d(2027, 1, 1) else null
                    val schedule = BudgetSchedule(type, d(2026, 6, 15), end)
                    PeriodCalculator.containing(schedule, d(2026, 6, 14)) shouldBe null
                }
            }

            test("the first period has no previous one, and the next one's previous is the first") {
                val schedule = monthly(d(2026, 6, 15))
                val first = PeriodCalculator.first(schedule)
                PeriodCalculator.previous(schedule, first) shouldBe null
                PeriodCalculator.previous(schedule, PeriodCalculator.next(schedule, first)!!) shouldBe first
            }

            test("the first period at the start of year 1 has no previous one") {
                val schedule = BudgetSchedule(PeriodType.WEEKLY, d(1, 1, 1))
                PeriodCalculator.previous(schedule, PeriodCalculator.first(schedule)) shouldBe null
            }

            test("shown is the period containing today, and the first one while today is before the anchor") {
                val schedule = monthly(d(2026, 6, 15))
                PeriodCalculator.shown(schedule, d(2026, 8, 20)) shouldBe period(d(2026, 8, 15), d(2026, 9, 14))
                PeriodCalculator.shown(schedule, d(2026, 6, 15)) shouldBe period(d(2026, 6, 15), d(2026, 7, 14))
                PeriodCalculator.shown(schedule, d(2026, 1, 1)) shouldBe period(d(2026, 6, 15), d(2026, 7, 14))
            }

            test("previousPeriods lists the newest first and stops at the first period") {
                val schedule = monthly(d(2026, 1, 1))
                val current = PeriodCalculator.containing(schedule, d(2026, 4, 10))!!
                PeriodCalculator.previousPeriods(schedule, current, 2) shouldBe
                    listOf(period(d(2026, 3, 1), d(2026, 3, 31)), period(d(2026, 2, 1), d(2026, 2, 28)))
                PeriodCalculator.previousPeriods(schedule, current, 6) shouldBe
                    listOf(
                        period(d(2026, 3, 1), d(2026, 3, 31)),
                        period(d(2026, 2, 1), d(2026, 2, 28)),
                        period(d(2026, 1, 1), d(2026, 1, 31)),
                    )
                PeriodCalculator.previousPeriods(schedule, current, 0).shouldBeEmpty()
                PeriodCalculator.previousPeriods(schedule, PeriodCalculator.first(schedule), 6).shouldBeEmpty()
            }

            test("previousPeriods refuses a negative count") {
                val schedule = monthly(d(2026, 1, 1))
                shouldThrow<LedgerError.InvalidRange> {
                    PeriodCalculator.previousPeriods(schedule, PeriodCalculator.first(schedule), -1)
                }
            }

            test("next is null once the next period would start after year 9999") {
                val yearlySchedule = yearly(d(9998, 1, 1))
                val in9998 = PeriodCalculator.first(yearlySchedule)
                val in9999 = PeriodCalculator.next(yearlySchedule, in9998)
                in9999 shouldBe period(d(9999, 1, 1), d(9999, 12, 31))
                PeriodCalculator.next(yearlySchedule, in9999!!) shouldBe null

                val monthlySchedule = monthly(d(9999, 11, 1))
                val november = PeriodCalculator.first(monthlySchedule)
                val december = PeriodCalculator.next(monthlySchedule, november)
                december shouldBe period(d(9999, 12, 1), d(9999, 12, 31))
                PeriodCalculator.next(monthlySchedule, december!!) shouldBe null

                val weekly = BudgetSchedule(PeriodType.WEEKLY, d(9999, 12, 25))
                // 25 Dec 9999 (a Saturday) + 7 days is 1 Jan 10000.
                PeriodCalculator.next(weekly, PeriodCalculator.first(weekly)) shouldBe null
            }
        }
    })
