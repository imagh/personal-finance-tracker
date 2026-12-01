package dev.imagh.pft.budget.period

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.ints.shouldBeBetween
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.RandomSource
import io.kotest.property.arbitrary.bind
import io.kotest.property.arbitrary.choice
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.long
import io.kotest.property.arbitrary.map
import io.kotest.property.checkAll
import java.time.LocalDate
import java.time.Year
import java.time.YearMonth
import java.time.temporal.ChronoUnit

private val YEARS = 1900..2200

/** Anchors in years 1900..2200: any day, the 28th to the 31st (clamped to the month), and 29 Feb of leap years. */
private val anchors: Arb<LocalDate> =
    Arb.choice(
        Arb.bind(Arb.int(YEARS), Arb.int(1..12), Arb.int(1..28)) { y, m, day -> LocalDate.of(y, m, day) },
        Arb.bind(Arb.int(YEARS), Arb.int(1..12), Arb.int(28..31)) { y, m, day ->
            YearMonth.of(y, m).atDay(minOf(day, YearMonth.of(y, m).lengthOfMonth()))
        },
        Arb.element(YEARS.filter { Year.isLeap(it.toLong()) }).map { LocalDate.of(it, 2, 29) },
    )

private val offsets: Arb<Long> = Arb.long(0L..4000L)

private val repeating = listOf(PeriodType.WEEKLY, PeriodType.MONTHLY, PeriodType.YEARLY)

private fun BudgetPeriod.end(): LocalDate = checkNotNull(endInclusive)

class PeriodPropertiesTest :
    FunSpec({
        test("every date from the anchor on is in exactly one period, and containing finds it") {
            repeating.forEach { type ->
                checkAll(anchors, offsets) { anchor, offset ->
                    val schedule = BudgetSchedule(type, anchor)
                    val date = anchor.plusDays(offset)
                    val found = PeriodCalculator.containing(schedule, date)!!
                    // Walk every period from the first until one passes the date: the periods are
                    // contiguous, so exactly one of them holds it.
                    val walked =
                        generateSequence(PeriodCalculator.first(schedule)) { PeriodCalculator.next(schedule, it) }
                            .takeWhile { it.start <= date }
                            .toList()
                    walked.filter { date in it } shouldBe listOf(found)
                    walked.last() shouldBe found
                }
            }
        }

        test("a date before the anchor is in no period") {
            repeating.forEach { type ->
                checkAll(anchors, Arb.long(1L..4000L)) { anchor, back ->
                    PeriodCalculator.containing(BudgetSchedule(type, anchor), anchor.minusDays(back)) shouldBe null
                }
            }
        }

        test("the next period starts the day after this one ends, and previous undoes next") {
            repeating.forEach { type ->
                checkAll(anchors, offsets) { anchor, offset ->
                    val schedule = BudgetSchedule(type, anchor)
                    val p = PeriodCalculator.containing(schedule, anchor.plusDays(offset))!!
                    val next = PeriodCalculator.next(schedule, p)!!
                    next.start shouldBe p.end().plusDays(1)
                    PeriodCalculator.previous(schedule, next) shouldBe p
                }
            }
        }

        test("a period is never empty") {
            repeating.forEach { type ->
                checkAll(anchors, offsets) { anchor, offset ->
                    val p = PeriodCalculator.containing(BudgetSchedule(type, anchor), anchor.plusDays(offset))!!
                    (p.days!! >= 1) shouldBe true
                    (p.end() >= p.start) shouldBe true
                }
            }
        }

        test("a yearly period is 365 or 366 days, or 364 to 366 around a 29 Feb anchor") {
            checkAll(anchors, offsets) { anchor, offset ->
                val schedule = BudgetSchedule(PeriodType.YEARLY, anchor)
                val days = PeriodCalculator.containing(schedule, anchor.plusDays(offset))!!.days!!
                if (anchor.monthValue == 2 && anchor.dayOfMonth == 29) {
                    days.shouldBeBetween(364, 366)
                } else {
                    days.shouldBeBetween(365, 366)
                }
            }
        }

        test("every yearly start keeps the anchor's month and, when the day exists that year, its day") {
            checkAll(anchors) { anchor ->
                periodsFrom(BudgetSchedule(PeriodType.YEARLY, anchor), 12).forEachIndexed { k, p ->
                    p.start.year shouldBe anchor.year + k
                    p.start.month shouldBe anchor.month
                    p.start.dayOfMonth shouldBe minOf(anchor.dayOfMonth, p.start.lengthOfMonth())
                }
            }
        }

        test("every monthly start is on the anchor's day, or the last day of a shorter month") {
            checkAll(anchors) { anchor ->
                periodsFrom(BudgetSchedule(PeriodType.MONTHLY, anchor), 30).forEachIndexed { k, p ->
                    YearMonth.from(p.start) shouldBe YearMonth.from(anchor).plusMonths(k.toLong())
                    p.start.dayOfMonth shouldBe minOf(anchor.dayOfMonth, p.start.lengthOfMonth())
                }
            }
        }

        test("every weekly period is seven days from the anchor") {
            checkAll(anchors, offsets) { anchor, offset ->
                val schedule = BudgetSchedule(PeriodType.WEEKLY, anchor)
                val p = PeriodCalculator.containing(schedule, anchor.plusDays(offset))!!
                p.days shouldBe 7
                ChronoUnit.DAYS.between(anchor, p.start) % 7 shouldBe 0L
            }
        }

        test("the generated anchors include 29 February and the 28th to the 31st") {
            // Guards the generator itself: without these the leap-day and month-end properties prove little.
            val sample =
                anchors
                    .samples(RandomSource.seeded(1L))
                    .take(3000)
                    .map { it.value }
                    .toList()
            sample.map { it.dayOfMonth } shouldContain 31
            sample.map { it.dayOfMonth } shouldContain 30
            (sample.count { it.monthValue == 2 && it.dayOfMonth == 29 } > 0) shouldBe true
        }
    })
