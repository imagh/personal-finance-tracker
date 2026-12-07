package dev.imagh.pft.app.ui.budgets

import dev.imagh.pft.app.ui.common.BudgetState
import dev.imagh.pft.app.ui.common.EntityRow
import dev.imagh.pft.app.ui.common.GlyphSource
import dev.imagh.pft.app.ui.common.MoneySemantic
import dev.imagh.pft.app.ui.common.MoneyTone
import dev.imagh.pft.app.ui.common.ProgressMeterModel
import dev.imagh.pft.app.ui.common.RowAction
import dev.imagh.pft.app.ui.common.RowAmount
import dev.imagh.pft.app.ui.common.RowBadge
import dev.imagh.pft.app.ui.common.RowGlyph
import dev.imagh.pft.app.ui.common.moneyTone
import dev.imagh.pft.app.ui.common.toGlyphSource
import dev.imagh.pft.app.ui.theme.PftSymbol
import dev.imagh.pft.budget.Budget
import dev.imagh.pft.budget.BudgetCalculator
import dev.imagh.pft.budget.BudgetProgress
import dev.imagh.pft.budget.BudgetStatus
import dev.imagh.pft.budget.BudgetSummary
import dev.imagh.pft.ledger.category.Category
import dev.imagh.pft.ledger.category.CategoryColour
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.money.Paise
import dev.imagh.pft.money.PaiseFormat
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** One basis point is a hundredth of a percent: the divisor from a share in basis points to whole percent. */
private const val BPS_PER_PERCENT = 100

/**
 * Everything budget-specific about drawing a budget in the shared list: which status a core status is, what the
 * second line says, the meter, the pill and the glyph. `EntityListScreen` stays ignorant of budgets; this is the only
 * place that knows (the same split as `AccountRowMapper`). It does arithmetic on nothing: every figure is core's
 * ([BudgetProgress]), and the only conversion is the shares of the limit the meter draws, which core computes
 * ([BudgetCalculator.usedBps]) with the same overflow-safe cap.
 */
internal object BudgetRowMapper {
    private const val SEPARATOR = " · "

    /** The display state of a core [status]: one exhaustive `when`, so a new status cannot be forgotten here. */
    fun state(status: BudgetStatus): BudgetState =
        when (status) {
            BudgetStatus.UNDER -> BudgetState.UNDER
            BudgetStatus.AT_THRESHOLD -> BudgetState.AT_THRESHOLD
            BudgetStatus.OVER -> BudgetState.OVER
        }

    /**
     * The pill beside the name, or null for a budget that is under its alert level. A pill is shown for the two
     * states that need attention so the status is never colour alone.
     */
    fun badge(
        status: BudgetStatus,
        texts: BudgetTexts,
    ): RowBadge? =
        when (status) {
            BudgetStatus.UNDER -> null
            BudgetStatus.AT_THRESHOLD -> RowBadge(texts.pills.alertReached, MoneyTone.Warning)
            BudgetStatus.OVER -> RowBadge(texts.pills.over, MoneyTone.Negative)
        }

    /**
     * The second line: "of ₹8,000.00 · ₹1,500.00 left · 9 days left". An over budget says "over by ₹1,200.00" where
     * it said what is left. The last part is where the period stands: days left (counting [today]), "no end" for an
     * open period, "ended 31 Oct" once a fixed range is over; a period that has not started says "starts on 1 Jan" in
     * place of both. Amounts are magnitudes: [PaiseFormat.format] never prints a sign.
     */
    fun supporting(
        progress: BudgetProgress,
        today: LocalDate,
        texts: BudgetTexts,
    ): String {
        val standing = standing(progress, today, texts)
        val limit = texts.amounts.of(PaiseFormat.format(progress.limit))
        return listOfNotNull(limit, standing.remaining, standing.period).joinToString(SEPARATOR)
    }

    /**
     * Where [progress] stands on [today], in words: what is left (or "over by") and where the period stands
     * ([Standing]). The one place these two phrases are worded, shared by the list row and Home's budget page, so
     * they cannot drift apart. Amounts are magnitudes: [PaiseFormat.format] never prints a sign.
     */
    fun standing(
        progress: BudgetProgress,
        today: LocalDate,
        texts: BudgetTexts,
    ): Standing {
        val period = progress.period
        if (today < period.start) {
            return Standing(remaining = null, period = texts.period.startsOn(texts.period.date(period.start, today)))
        }
        val remaining =
            when (progress.status) {
                BudgetStatus.OVER -> texts.amounts.overBy(PaiseFormat.format(progress.spent - progress.limit))
                BudgetStatus.UNDER, BudgetStatus.AT_THRESHOLD ->
                    texts.amounts.left(PaiseFormat.format(progress.remaining))
            }
        val end = period.endInclusive
        val where =
            when {
                end == null -> texts.period.noEnd
                today > end -> texts.period.ended(texts.period.date(end, today))
                else -> texts.period.daysLeft((ChronoUnit.DAYS.between(today, end) + 1).toInt())
            }
        return Standing(remaining, where)
    }

    /**
     * The meter: the verified and unverified shares of the limit, the alert tick, the status tone, and the words a
     * screen reader says ("81% used · alert at 80%"). The unverified amount is **not** in the label: it is drawn as
     * the row's note, which is spoken with the row, so it is said once. The shares may pass 10,000 (an over budget);
     * the model trims what it paints.
     */
    fun meter(
        progress: BudgetProgress,
        alertThresholdBps: Int,
        texts: BudgetTexts,
    ): ProgressMeterModel =
        ProgressMeterModel(
            verifiedBps = BudgetCalculator.usedBps(progress.verified, progress.limit),
            unverifiedBps = BudgetCalculator.usedBps(progress.unverified, progress.limit),
            thresholdBps = alertThresholdBps,
            tone = moneyTone(MoneySemantic.Budget(state(progress.status)), progress.spent),
            label = texts.meterLabel(progress.usedBps / BPS_PER_PERCENT, alertThresholdBps / BPS_PER_PERCENT),
        )

    /**
     * The badge at the start of the row, silent (the title already says the name): the category's own glyph for a
     * budget over exactly one category and nothing else, else the budget symbol. [category] is what the lookup found
     * for that one id; a mismatch or none (the category is gone) is the budget symbol too, so a wrong glyph is never
     * drawn.
     */
    fun glyph(
        budget: Budget,
        category: Category?,
    ): RowGlyph {
        val only = singleCategoryId(budget)
        if (only != null && category != null && category.meta.id == only) {
            return RowGlyph(category.iconKey.toGlyphSource(category.name), category.colour.key, label = null)
        }
        return RowGlyph(GlyphSource.Symbol(PftSymbol.DONUT_SMALL), CategoryColour.BLUE.key, label = null)
    }

    /** The one category [budget] covers when it covers exactly that and no tag (the glyph's category); else null. */
    fun singleCategoryId(budget: Budget): CategoryId? =
        budget.categoryIds.singleOrNull()?.takeIf { budget.tagIds.isEmpty() }
}

/**
 * Where a budget stands in its shown period, as two phrases.
 *
 * @property remaining "₹1,500.00 left" or "over by ₹1,200.00"; null for a period that has not started.
 * @property period "9 days left", "no end", "ended 31 Oct", or "starts on 1 Jan" for a period that has not started.
 */
internal data class Standing(
    val remaining: String?,
    val period: String,
)

/**
 * This budget and its figures as a list row: its name, the badge ([BudgetRowMapper.glyph]), the second line, the
 * spent figure in the budget's state, the meter, the status pill and the unverified note, what tapping it does and
 * the given [actions].
 *
 * @param today the day the figures were read for, which decides the "days left" part.
 * @param texts the words, already translated.
 * @param category the category the budget's single scoped id names (for its glyph), or null.
 * @param onClick what tapping the row does, or null for a row that is not tappable (until the detail exists).
 * @param actions the overflow menu entries the ViewModel offers for this budget.
 */
internal fun BudgetSummary.toRow(
    today: LocalDate,
    texts: BudgetTexts,
    category: Category?,
    onClick: (() -> Unit)?,
    actions: List<RowAction>,
): EntityRow {
    val state = BudgetRowMapper.state(progress.status)
    val unverified = progress.unverified
    val hasUnverified = unverified > Paise.ZERO
    val unverifiedNote = if (hasUnverified) texts.amounts.unverified(PaiseFormat.format(unverified)) else null
    return EntityRow(
        key = budget.meta.id.value,
        title = budget.name,
        supporting = BudgetRowMapper.supporting(progress, today, texts),
        glyph = BudgetRowMapper.glyph(budget, category),
        onClick = onClick,
        actions = actions,
        trailing = RowAmount(progress.spent, MoneySemantic.Budget(state)),
        progress = BudgetRowMapper.meter(progress, budget.alertThresholdBps, texts),
        badge = BudgetRowMapper.badge(progress.status, texts),
        progressNote = unverifiedNote,
    )
}
