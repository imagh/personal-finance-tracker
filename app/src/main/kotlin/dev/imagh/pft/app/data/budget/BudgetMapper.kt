package dev.imagh.pft.app.data.budget

import dev.imagh.pft.app.data.common.MetaMapper
import dev.imagh.pft.budget.Budget
import dev.imagh.pft.budget.BudgetLimits
import dev.imagh.pft.budget.CountingMode
import dev.imagh.pft.budget.ScopeKind
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.TagId
import java.time.LocalDate
import java.time.format.DateTimeParseException

/**
 * Maps a core [Budget] to its [BudgetEntity] row and back. The scope ids live in join tables, so
 * [toModel] takes the ids the repository read from them (as `TransactionLineMapper` takes a line's tags).
 *
 * A stored budget is untrusted on read (a corrupt row, or data synced from a newer version in M2), and
 * every stored value here **drives a rule** rather than looks (the period maths, the counting mode, the
 * scope shape), so an inconsistent one **fails closed** with `IllegalStateException`, never a fallback
 * (plan §4, data-model.md). Each message names the **column** and never the stored value (CLAUDE.md §3.7).
 * The checks are explicit and independent, so no one check hides another: a MANUAL budget read with a
 * scope kind, or an `OVERALL`/`SELECTED` kind that disagrees with the join rows, is refused on its own.
 */
object BudgetMapper {
    /** The budget row for [model]; the scope ids are written to the join tables by [RoomBudgetRepository]. */
    fun toRow(model: Budget): BudgetEntity =
        BudgetEntity(
            meta = MetaMapper.toColumns(model.meta),
            name = model.name,
            periodType = model.periodType.name,
            anchorDate = model.anchorDate.toString(),
            customEndDate = model.customEndDate?.toString(),
            countingMode = model.countingMode.name,
            scopeKind = model.scopeKind?.name,
            alertThresholdBps = model.alertThresholdBps,
        )

    /**
     * The budget stored in [row] with the scope [categoryIds] and [tagIds] read from the join tables.
     *
     * @throws IllegalStateException if any stored value is one this build cannot read or that disagrees
     *   with the join rows (the message names the column, never the value).
     */
    fun toModel(
        row: BudgetEntity,
        categoryIds: Set<CategoryId>,
        tagIds: Set<TagId>,
    ): Budget {
        val periodType = parseEnum(PeriodType.entries, row.periodType, "period_type")
        val countingMode = parseEnum(CountingMode.entries, row.countingMode, "counting_mode")
        val scopeKind = row.scopeKind?.let { parseEnum(ScopeKind.entries, it, "scope_kind") }
        val anchorDate = parseDate(row.anchorDate, "anchor_date")
        val customEndDate = row.customEndDate?.let { parseDate(it, "custom_end_date") }
        requireCustomEnd(periodType, customEndDate)
        requireScopeConsistent(countingMode, scopeKind, categoryIds.isNotEmpty() || tagIds.isNotEmpty())
        val thresholds = BudgetLimits.MIN_ALERT_THRESHOLD_BPS..BudgetLimits.MAX_ALERT_THRESHOLD_BPS
        check(row.alertThresholdBps in thresholds) {
            "A budget row has an out-of-range value in column alert_threshold_bps"
        }
        return Budget(
            meta = MetaMapper.toMeta(row.meta, ::BudgetId),
            name = row.name,
            periodType = periodType,
            anchorDate = anchorDate,
            customEndDate = customEndDate,
            countingMode = countingMode,
            scopeKind = scopeKind,
            categoryIds = categoryIds,
            tagIds = tagIds,
            alertThresholdBps = row.alertThresholdBps,
        )
    }

    /** A CUSTOM budget has an end date and every other type (NONE included) has none. */
    private fun requireCustomEnd(
        periodType: PeriodType,
        customEndDate: LocalDate?,
    ) {
        if (periodType == PeriodType.CUSTOM) {
            check(customEndDate != null) { "A budget row is missing column custom_end_date" }
        } else {
            check(customEndDate == null) { "A budget row has an unexpected value in column custom_end_date" }
        }
    }

    /**
     * The counting mode, the scope kind and whether there are scope rows must tell one story (plan BD5):
     * MANUAL has no scope kind and no rows; AUTO has a scope kind, `OVERALL` has no rows and `SELECTED`
     * has at least one. Each branch is its own check so a mutation of any one rule fails on its own.
     */
    private fun requireScopeConsistent(
        countingMode: CountingMode,
        scopeKind: ScopeKind?,
        hasRows: Boolean,
    ) {
        when (countingMode) {
            CountingMode.MANUAL -> {
                check(scopeKind == null) { SCOPE_KIND_DISAGREES }
                check(!hasRows) { SCOPE_KIND_DISAGREES }
            }
            CountingMode.AUTO ->
                when (scopeKind) {
                    null -> error(SCOPE_KIND_DISAGREES)
                    ScopeKind.OVERALL -> check(!hasRows) { SCOPE_KIND_DISAGREES }
                    ScopeKind.SELECTED -> check(hasRows) { SCOPE_KIND_DISAGREES }
                }
        }
    }

    private fun <T : Enum<T>> parseEnum(
        values: List<T>,
        stored: String,
        column: String,
    ): T =
        checkNotNull(values.firstOrNull { it.name == stored }) {
            "A budget row has an unknown value in column $column"
        }

    private fun parseDate(
        stored: String,
        column: String,
    ): LocalDate =
        try {
            LocalDate.parse(stored)
        } catch (_: DateTimeParseException) {
            error("A budget row has an unparsable date in column $column")
        }

    private const val SCOPE_KIND_DISAGREES = "A budget row's column scope_kind disagrees with its scope rows"
}
