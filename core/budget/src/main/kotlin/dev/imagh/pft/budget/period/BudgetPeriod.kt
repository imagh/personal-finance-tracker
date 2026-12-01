package dev.imagh.pft.budget.period

import dev.imagh.pft.ledger.validation.LedgerError
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * One budget period, as calendar dates (no time zone; see `BudgetSchedule`).
 *
 * @param start the first day.
 * @param endInclusive the last day, or null for an **open** period (a [PeriodType.NONE] budget).
 * @throws LedgerError.InvalidRange if [endInclusive] is before [start] (a period is never empty).
 */
data class BudgetPeriod(
    val start: LocalDate,
    val endInclusive: LocalDate?,
) {
    init {
        if (endInclusive != null && endInclusive < start) throw LedgerError.InvalidRange()
    }

    /** True if [date] is [start], [endInclusive] or a day between them; for an open period, any day from [start] on. */
    operator fun contains(date: LocalDate): Boolean = date >= start && (endInclusive == null || date <= endInclusive)

    /** The number of days, both ends counted, or null for an open period. */
    val days: Int?
        get() = endInclusive?.let { (ChronoUnit.DAYS.between(start, it) + 1).toInt() }
}
