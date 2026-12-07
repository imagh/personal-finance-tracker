package dev.imagh.pft.budget

import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.ledger.validation.LedgerLimits
import dev.imagh.pft.ledger.validation.Validation
import dev.imagh.pft.money.Paise

/**
 * What the user changed on an existing budget, **untrusted until [BudgetService.edit] has validated
 * it**. It has no period fields and no counting mode: those are fixed at creation (plan BD5, BD15).
 *
 * @param name the new name, trimmed and checked like a new budget's.
 * @param limit the limit from the shown period on (see [BudgetService.edit]).
 * @param scope the new scope of an AUTO budget (empty means overall); **must be null for a MANUAL
 *   budget and non-null for an AUTO one**.
 * @param alertThresholdBps the alert threshold in basis points, 1 to 10,000.
 */
data class BudgetEdit(
    val name: String,
    val limit: Paise,
    val scope: BudgetScope?,
    val alertThresholdBps: Int,
)

/**
 * This edit with the name trimmed and everything checked against the budget's [mode].
 *
 * @throws LedgerError.BlankName / [LedgerError.NameTooLong] / [LedgerError.AmountNotPositive] /
 *   [LedgerError.AmountTooLarge] as for [BudgetDraft].
 * @throws LedgerError.InvalidRange for a threshold outside 1 to 10,000, a scope of more than
 *   [BudgetLimits.MAX_SCOPE_ITEMS] ids, a scope on a MANUAL budget or no scope on an AUTO one.
 */
internal fun BudgetEdit.validated(mode: CountingMode): BudgetEdit {
    val checkedName = Validation.requireName(name, LedgerLimits.MAX_NAME_LENGTH)
    Validation.requireAmount(limit)
    requireThreshold(alertThresholdBps)
    when (mode) {
        CountingMode.AUTO -> if (scope == null) throw LedgerError.InvalidRange()
        CountingMode.MANUAL -> if (scope != null) throw LedgerError.InvalidRange()
    }
    scope?.let { requireScopeSize(it) }
    return copy(name = checkedName)
}

/**
 * This budget with [edit] applied: the name, the threshold and, for an AUTO budget, the scope (and its
 * kind). The limit is not a budget field (it is a [BudgetRevision]) and the period and mode never change.
 * [edit] must already be validated for this budget's mode.
 */
internal fun Budget.applying(edit: BudgetEdit): Budget {
    val renamed = copy(name = edit.name, alertThresholdBps = edit.alertThresholdBps)
    val scope = edit.scope ?: return renamed
    return renamed.copy(scopeKind = scope.kind, categoryIds = scope.categoryIds, tagIds = scope.tagIds)
}
