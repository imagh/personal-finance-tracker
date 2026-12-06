package dev.imagh.pft.app.ui.home

import androidx.compose.runtime.Immutable
import dev.imagh.pft.app.ui.budgets.BudgetRowMapper
import dev.imagh.pft.app.ui.budgets.BudgetTexts
import dev.imagh.pft.app.ui.common.ProgressMeterModel
import dev.imagh.pft.budget.BudgetSummary
import dev.imagh.pft.budget.period.BudgetPeriod
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.money.Paise
import dev.imagh.pft.money.PaiseFormat
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth

/**
 * Everything one budget page on Home shows, as plain data (plan BD17): no entity and no period logic.
 *
 * @property budgetId the budget the page opens when it is tapped.
 * @property title the heading: the budget's name and its period ("Groceries · November", "Goa trip · no end, since
 *   3 Nov").
 * @property spent the hero: what the period has counted, a magnitude.
 * @property limit "of ₹8,000.00".
 * @property meter the bar: the verified and unverified shares, the alert tick and the spoken label.
 * @property standing "₹2,900.00 left · 5 days left", or "over by ₹1,200.00 · 5 days left". A budget with no end has
 *   no days part (its title already says "no end").
 * @property description what a screen reader says for the whole page, one string ("Groceries, November: ₹5,100.00 of
 *   ₹8,000.00, 63%, ₹2,900.00 left, 5 days left").
 */
@Immutable
internal data class BudgetCardModel(
    val budgetId: BudgetId,
    val title: String,
    val spent: Paise,
    val limit: String,
    val meter: ProgressMeterModel,
    val standing: String,
    val description: String,
)

/**
 * The words a budget page adds to the row's [BudgetTexts], already in the current locale, so [BudgetCardMapper] stays
 * a pure function of data.
 *
 * @property monthName a month's own name ("November"), for a period that is one whole calendar month.
 * @property range a period as its two dates ("1 Nov – 30 Nov 2026"), for any other period with an end.
 * @property noEndSince "no end, since 3 Nov", from a formatted date.
 * @property spoken the page's one spoken line from the name, the period, the formatted spend, the "of" limit, the
 *   percent used and what is left and where the period stands.
 */
internal class BudgetCardWords(
    val monthName: (Month) -> String,
    val range: (BudgetPeriod) -> String,
    val noEndSince: (String) -> String,
    val spoken: (name: String, period: String, spent: String, limit: String, percent: Int, standing: String) -> String,
)

/**
 * Turns a pinned budget's core figures into a [BudgetCardModel] (plan D4f, BD17). It does arithmetic on nothing: the
 * money and the shares are core's ([dev.imagh.pft.budget.BudgetProgress]), and the phrases for "left", "over by" and
 * the days are the budget list row's own ([BudgetRowMapper.standing]), so Home and the list never word them twice.
 */
internal object BudgetCardMapper {
    private const val SEPARATOR = " · "
    private const val SPOKEN_SEPARATOR = ", "

    /** One basis point is a hundredth of a percent. */
    private const val BPS_PER_PERCENT = 100

    /**
     * The page for [summary] on [today].
     *
     * @param texts the row's words (shared with the Budgets list).
     * @param words the words only a page adds.
     */
    fun toModel(
        summary: BudgetSummary,
        today: LocalDate,
        texts: BudgetTexts,
        words: BudgetCardWords,
    ): BudgetCardModel {
        val budget = summary.budget
        val progress = summary.progress
        val period = periodName(progress.period, today, texts, words)
        val standing = BudgetRowMapper.standing(progress, today, texts)
        // A budget with no end has said so in its title; "no end" again would be said twice.
        val where = standing.period.takeUnless { progress.period.endInclusive == null && standing.remaining != null }
        val parts = listOfNotNull(standing.remaining, where)
        val limit = texts.amounts.of(PaiseFormat.format(progress.limit))
        return BudgetCardModel(
            budgetId = budget.meta.id,
            title = budget.name + SEPARATOR + period,
            spent = progress.spent,
            limit = limit,
            meter = BudgetRowMapper.meter(progress, budget.alertThresholdBps, texts),
            standing = parts.joinToString(SEPARATOR),
            description =
                words.spoken(
                    budget.name,
                    period,
                    PaiseFormat.format(progress.spent),
                    PaiseFormat.format(progress.limit),
                    progress.usedBps / BPS_PER_PERCENT,
                    parts.joinToString(SPOKEN_SEPARATOR),
                ),
        )
    }

    /** "no end, since 3 Nov", a month's name for one whole calendar month, else the period's dates. */
    private fun periodName(
        period: BudgetPeriod,
        today: LocalDate,
        texts: BudgetTexts,
        words: BudgetCardWords,
    ): String {
        val end = period.endInclusive ?: return words.noEndSince(texts.period.date(period.start, today))
        val month = YearMonth.from(period.start)
        val wholeMonth = period.start == month.atDay(1) && end == month.atEndOfMonth()
        return if (wholeMonth) words.monthName(period.start.month) else words.range(period)
    }
}
