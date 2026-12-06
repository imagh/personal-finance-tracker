package dev.imagh.pft.app.ui.budgets

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.common.EntityRow
import dev.imagh.pft.app.ui.common.EntitySection
import dev.imagh.pft.app.ui.common.MoneySemantic
import dev.imagh.pft.app.ui.common.RowAmount
import dev.imagh.pft.app.ui.transactions.SectionHeading
import dev.imagh.pft.budget.Budget
import dev.imagh.pft.budget.PeriodProgress
import java.time.LocalDate

/**
 * "Past periods" (plan BD11): the periods before the shown one of a repeating budget, newest first, as rows in one
 * grouped island, each with the limit that period had (B-4). A row says the period, what was spent (in the status
 * tone), "of ₹8,000.00 · ₹1,000.00 left" or "over by", the meter and the "Alert reached" or "Over" pill, and **opens
 * that period** when tapped. Draws nothing when [rows] is empty (a budget at its first period, or one with a single
 * period).
 *
 * @param rows the past periods as rows ([toRow]), newest first.
 */
@Composable
internal fun PastPeriods(
    rows: List<EntityRow>,
    modifier: Modifier = Modifier,
) {
    if (rows.isEmpty()) return
    Column(modifier) {
        SectionHeading(stringResource(R.string.budget_detail_past_periods))
        EntitySection(rows)
    }
}

/**
 * This past period as a row of the shared list section; tapping it calls [onOpen] with the period's start.
 *
 * @param budget the budget (its alert level draws the meter's tick).
 * @param today the day the figures were read for.
 * @param texts the row words.
 * @param words the detail's words (a period's range).
 */
internal fun PeriodProgress.toRow(
    budget: Budget,
    today: LocalDate,
    texts: BudgetTexts,
    words: DetailWords,
    onOpen: (LocalDate) -> Unit,
): EntityRow {
    val figures = progress
    val end = period.endInclusive
    return EntityRow(
        key = period.start.toString(),
        title = end?.let { BudgetDetailMapper.range(period.start, it, words) } ?: words.dates.full(period.start),
        supporting = BudgetDetailMapper.caption(figures, today, texts),
        onClick = { onOpen(period.start) },
        trailing = RowAmount(figures.spent, MoneySemantic.Budget(BudgetRowMapper.state(figures.status))),
        progress = BudgetRowMapper.meter(figures, budget.alertThresholdBps, texts),
        badge = BudgetRowMapper.badge(figures.status, texts),
    )
}
