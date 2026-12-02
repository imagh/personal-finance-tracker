package dev.imagh.pft.budget

import dev.imagh.pft.budget.period.BudgetPeriod
import dev.imagh.pft.money.Paise
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * How much can be spent each remaining day without passing the limit (plan BD7). Pure and exact: whole
 * paise, floored, over **local dates** (a clock change cannot shift a day count).
 */
object DailyPace {
    /**
     * [remaining] divided by the days left in [period] counting [today], floored; so the last day's pace is
     * all of [remaining]. Null when it has no meaning: nothing (or less than nothing) remains, [today] is
     * not inside the period (a past or future period), or the period is open (a NONE budget has no days
     * left to spread over).
     */
    fun of(
        period: BudgetPeriod,
        remaining: Paise,
        today: LocalDate,
    ): Paise? {
        val end = period.endInclusive
        if (end == null || remaining.value <= 0 || today !in period) return null
        val daysLeft = ChronoUnit.DAYS.between(today, end) + 1
        return Paise(remaining.value / daysLeft)
    }
}
