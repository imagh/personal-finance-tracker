package dev.imagh.pft.budget

import dev.imagh.pft.budget.period.BudgetPeriod
import dev.imagh.pft.ledger.query.LedgerEntry
import dev.imagh.pft.ledger.query.TimeWindow
import java.time.ZoneId

/** One budget and the one period of it to measure. */
internal data class Target(
    val budget: Budget,
    val period: BudgetPeriod,
)

/** What measuring a [Target] produced: its figures and the entries that count. */
internal class Measured(
    val target: Target,
    val progress: BudgetProgress,
    val entries: List<BudgetEntry>,
)

/**
 * The one window that holds every period in [periods] (which must not be empty): from the start of the earliest
 * period to the end of the latest, and **open-ended as soon as one period is** (a NONE budget). Built with
 * [TimeWindow.ofDates], the one place a date becomes epoch milliseconds.
 */
internal fun unionWindow(
    periods: List<BudgetPeriod>,
    zone: ZoneId,
): TimeWindow {
    val first = periods.minOf { it.start }
    val last = if (periods.any { it.endInclusive == null }) null else periods.maxOf { checkNotNull(it.endInclusive) }
    return TimeWindow.ofDates(first, last, zone)
}

/** The entries whose instant is inside [period] in [zone] (half open, as the spending read itself is). */
internal fun List<LedgerEntry.Single>.within(
    period: BudgetPeriod,
    zone: ZoneId,
): List<LedgerEntry.Single> {
    val window = TimeWindow.ofDates(period.start, period.endInclusive, zone)
    return filter {
        it.transaction.occurredAt
            .toEpochMilli()
            .let { at -> at >= window.startMs && at < window.endMs }
    }
}
