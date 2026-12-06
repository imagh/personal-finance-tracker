package dev.imagh.pft.app.ui.budgets

import dev.imagh.pft.budget.Budget
import dev.imagh.pft.budget.BudgetProgress
import dev.imagh.pft.budget.BudgetStatus
import dev.imagh.pft.budget.CountingMode
import dev.imagh.pft.budget.period.BudgetPeriod
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.money.PaiseFormat
import java.time.LocalDate

/** One label and its value in the detail's facts island. */
internal class DetailFact(
    val label: String,
    val value: String,
)

/** One basis point is a hundredth of a percent. */
private const val BPS_PER_PERCENT = 100

/**
 * The words of the budget detail (plan BD11): the subtitle, the caption under the hero and the facts. Pure: every
 * figure is core's [BudgetProgress] (the only arithmetic is the "over by" difference, as on the list) and it only
 * chooses words.
 */
internal object BudgetDetailMapper {
    private const val SEPARATOR = " · "
    private const val EN_DASH = "–"

    /**
     * The subtitle under the title, from the shown [period]: its two dates ("1 Nov – 30 Nov 2026", "1 Apr 2026 –
     * 31 Mar 2027", in the locale's own order) or, for a period with no end, "Since 1 Dec 2026".
     */
    fun subtitle(
        period: BudgetPeriod,
        words: DetailWords,
    ): String {
        val end = period.endInclusive
        return if (end == null) {
            words.schedule.since(words.dates.full(period.start))
        } else {
            range(period.start, end, words)
        }
    }

    /**
     * The caption under the hero: "of ₹8,000.00 · ₹1,500.00 left", "of ₹3,000.00 · over by ₹1,200.00" (a plain
     * amount, never negative) or, for a period that has not started, "of ₹8,000.00 · starts on 1 Dec".
     */
    fun caption(
        progress: BudgetProgress,
        today: LocalDate,
        texts: BudgetTexts,
    ): String {
        val limit = texts.amounts.of(PaiseFormat.format(progress.limit))
        val period = progress.period
        val second =
            when {
                today < period.start -> texts.period.startsOn(texts.period.date(period.start, today))
                progress.status == BudgetStatus.OVER ->
                    texts.amounts.overBy(
                        PaiseFormat.format(
                            progress.spent - progress.limit,
                        ),
                    )
                else -> texts.amounts.left(PaiseFormat.format(progress.remaining))
            }
        return listOf(limit, second).joinToString(SEPARATOR)
    }

    /**
     * The facts, in order: the period, what it covers, the alert level and (only when there is one) the daily pace.
     * A no-end budget never has a pace row, whatever it is handed (an open period has no days left to spread over).
     */
    fun facts(
        budget: Budget,
        progress: BudgetProgress,
        covers: List<ScopeName>,
        words: DetailWords,
    ): List<DetailFact> {
        val pace = progress.dailyPace?.takeIf { budget.periodType != PeriodType.NONE }
        return listOfNotNull(
            DetailFact(words.labels.period, periodFact(budget, words)),
            DetailFact(words.labels.covers, coversFact(budget, covers, words)),
            DetailFact(words.labels.alertAt, words.alertValue(percent(budget.alertThresholdBps))),
            pace?.let { DetailFact(words.labels.dailyPace, words.paceValue(PaiseFormat.format(it))) },
        )
    }

    private fun periodFact(
        budget: Budget,
        words: DetailWords,
    ): String {
        val anchor = budget.anchorDate
        val schedule = words.schedule
        return when (budget.periodType) {
            PeriodType.WEEKLY -> schedule.weekly(words.dates.full(anchor))
            PeriodType.MONTHLY -> schedule.monthly(schedule.ordinal(anchor.dayOfMonth))
            PeriodType.YEARLY -> schedule.yearly(words.dates.dayMonth(anchor))
            PeriodType.CUSTOM -> budget.customEndDate?.let { range(anchor, it, words) } ?: words.dates.full(anchor)
            PeriodType.NONE -> schedule.noEnd(words.dates.full(anchor))
        }
    }

    private fun coversFact(
        budget: Budget,
        covers: List<ScopeName>,
        words: DetailWords,
    ): String =
        when {
            budget.countingMode == CountingMode.MANUAL -> words.covers.manual
            budget.isOverall -> words.covers.allSpending
            else ->
                covers.joinToString(", ") { cover ->
                    when {
                        cover.name == null -> words.covers.unknown
                        cover.deleted -> words.covers.deleted(cover.name)
                        else -> cover.name
                    }
                }
        }

    /** The alert level as percent text: whole when it is whole, else two places (basis points, no floating point). */
    private fun percent(bps: Int): String =
        if (bps % BPS_PER_PERCENT == 0) {
            (bps / BPS_PER_PERCENT).toString()
        } else {
            "${bps / BPS_PER_PERCENT}.${(bps % BPS_PER_PERCENT).toString().padStart(2, '0')}"
        }

    /**
     * Two dates as one range, in the locale's own date order: the first date without its year when both are in the
     * same year ("30 Nov – 6 Dec 2026"), else both in full ("1 Apr 2026 – 31 Mar 2027").
     */
    fun range(
        start: LocalDate,
        endInclusive: LocalDate,
        words: DetailWords,
    ): String {
        val first = if (start.year == endInclusive.year) words.dates.dayMonth(start) else words.dates.full(start)
        return "$first $EN_DASH ${words.dates.full(endInclusive)}"
    }
}
