package dev.imagh.pft.budget.period

import java.time.LocalDate

/** A date by year, month and day, short enough for tables of expected periods. */
internal fun d(
    year: Int,
    month: Int,
    day: Int,
): LocalDate = LocalDate.of(year, month, day)

/** A closed period from [start] to [end]. */
internal fun period(
    start: LocalDate,
    end: LocalDate?,
): BudgetPeriod = BudgetPeriod(start, end)

/** The first [count] periods of [schedule], each reached with `next` from the one before. */
internal fun periodsFrom(
    schedule: BudgetSchedule,
    count: Int,
): List<BudgetPeriod> =
    generateSequence(PeriodCalculator.first(schedule)) { PeriodCalculator.next(schedule, it) }
        .take(count)
        .toList()
