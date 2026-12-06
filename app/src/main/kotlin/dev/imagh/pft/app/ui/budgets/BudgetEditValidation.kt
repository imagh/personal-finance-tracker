package dev.imagh.pft.app.ui.budgets

import dev.imagh.pft.app.ui.common.FieldError
import dev.imagh.pft.app.ui.common.checkAmount
import dev.imagh.pft.app.ui.common.positive
import dev.imagh.pft.budget.BudgetLimits
import dev.imagh.pft.budget.BudgetScope
import dev.imagh.pft.budget.CountingMode
import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.validation.LedgerLimits
import dev.imagh.pft.ledger.validation.Validation
import dev.imagh.pft.money.Paise

/**
 * What a valid form holds, ready to become a draft or an edit.
 *
 * @property name the trimmed name.
 * @property limit the positive limit.
 * @property alertBps the alert level in basis points.
 * @property scope the AUTO scope (empty for All spending), or null for a MANUAL budget.
 * @property schedule the new budget's schedule, or null when editing (the period is fixed).
 */
internal class BudgetValues(
    val name: String,
    val limit: Paise,
    val alertBps: Int,
    val scope: BudgetScope?,
    val schedule: BudgetSchedule?,
)

/**
 * The outcome of [validated].
 *
 * @property state the form to show: every field checked, with its error where it has one.
 * @property values the values when every field is valid, else null.
 */
internal class BudgetEditVerdict(
    val state: BudgetEditUiState,
    val values: BudgetValues?,
)

/**
 * Checks every field at once with core's own rules (the name through `Validation.requireName`, the limit through
 * `PaiseParser` and positivity, the alert level, the dates, the scope), so every error shows together. Core checks
 * each again on save.
 */
internal fun BudgetEditUiState.validated(): BudgetEditVerdict {
    val nameCheck = name.check { Validation.requireName(it, LedgerLimits.MAX_NAME_LENGTH) }
    val limitCheck = limit.checkAmount().positive()
    val alertCheck = alertAt.checkPercent()
    val dates = datesVerdict()
    val scope = scopeVerdict()
    val checked =
        copy(
            name = nameCheck.state,
            limit = limitCheck.state,
            alertAt = alertCheck.state,
            endsError = dates.error,
            scopeError = scope.error,
        )
    // A new budget needs its schedule; an edit has none (the period is fixed).
    val blocked = dates.error != null || scope.error != null || (!editing && dates.schedule == null)
    val values =
        if (blocked) {
            null
        } else {
            assemble(nameCheck.value, limitCheck.value, alertCheck.value, scope.scope, dates.schedule)
        }
    return BudgetEditVerdict(checked, values)
}

/** The values of a valid form, or null if any of the three checked fields has none. */
private fun assemble(
    name: String?,
    limit: Paise?,
    percent: Int?,
    scope: BudgetScope?,
    schedule: BudgetSchedule?,
): BudgetValues? =
    if (name != null && limit != null && percent != null) {
        BudgetValues(name, limit, percentToBps(percent), scope, schedule)
    } else {
        null
    }

/** The schedule of a valid new budget (null when editing) or the error on "Ends on". */
private class DatesVerdict(
    val schedule: BudgetSchedule?,
    val error: FieldError?,
)

private fun BudgetEditUiState.datesVerdict(): DatesVerdict {
    val start = startsOn
    val end = endsOn.takeIf { periodType == PeriodType.CUSTOM }
    return when {
        editing || start == null -> DatesVerdict(null, null)
        // Fixed dates always carries an end (the reducer sets it); a missing one is refused like one before the start.
        periodType == PeriodType.CUSTOM && (end == null || end < start) ->
            DatesVerdict(null, FieldError.EndsBeforeStart)
        else -> DatesVerdict(BudgetSchedule(periodType, start, end), null)
    }
}

/** The scope of a valid form (null for MANUAL) or the error on the scope row. */
private class ScopeVerdict(
    val scope: BudgetScope?,
    val error: FieldError?,
)

private fun BudgetEditUiState.scopeVerdict(): ScopeVerdict {
    val size = categoryIds.size + tagIds.size
    return when {
        counting == CountingMode.MANUAL -> ScopeVerdict(null, null)
        !scopeChosen -> ScopeVerdict(BudgetScope(), null)
        size == 0 -> ScopeVerdict(null, FieldError.Required)
        size > BudgetLimits.MAX_SCOPE_ITEMS -> ScopeVerdict(null, FieldError.TooMany(BudgetLimits.MAX_SCOPE_ITEMS))
        else -> ScopeVerdict(BudgetScope(categoryIds, tagIds), null)
    }
}
