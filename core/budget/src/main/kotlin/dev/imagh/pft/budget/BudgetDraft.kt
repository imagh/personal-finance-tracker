package dev.imagh.pft.budget

import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.ledger.validation.LedgerLimits
import dev.imagh.pft.ledger.validation.Validation
import dev.imagh.pft.money.Paise

/**
 * What the user entered for a new budget, **untrusted until [BudgetService.create] has validated it**.
 *
 * @param name required; trimmed and length-checked, unique among live budgets.
 * @param schedule when its periods start (its dates are already validated by [BudgetSchedule]).
 * @param limit the limit for each period, positive and at most the ledger's maximum amount.
 * @param counting AUTO with a scope (empty means overall) or MANUAL.
 * @param alertThresholdBps the alert threshold in basis points, 1 to 10,000.
 */
data class BudgetDraft(
    val name: String,
    val schedule: BudgetSchedule,
    val limit: Paise,
    val counting: BudgetCounting = BudgetCounting.Auto(),
    val alertThresholdBps: Int = BudgetLimits.DEFAULT_ALERT_THRESHOLD_BPS,
)

/**
 * This draft with the name trimmed and everything checked: what [BudgetService] writes.
 *
 * @throws LedgerError.BlankName / [LedgerError.NameTooLong] for the name.
 * @throws LedgerError.AmountNotPositive / [LedgerError.AmountTooLarge] for the limit.
 * @throws LedgerError.InvalidRange for a threshold outside 1 to 10,000 or a scope of more than
 *   [BudgetLimits.MAX_SCOPE_ITEMS] ids.
 */
internal fun BudgetDraft.validated(): BudgetDraft {
    val checkedName = Validation.requireName(name, LedgerLimits.MAX_NAME_LENGTH)
    Validation.requireAmount(limit)
    requireThreshold(alertThresholdBps)
    counting.scope?.let { requireScopeSize(it) }
    return copy(name = checkedName)
}

/** @throws LedgerError.InvalidRange unless [bps] is in 1 to 10,000. */
internal fun requireThreshold(bps: Int) {
    if (bps !in BudgetLimits.MIN_ALERT_THRESHOLD_BPS..BudgetLimits.MAX_ALERT_THRESHOLD_BPS) {
        throw LedgerError.InvalidRange()
    }
}

/** @throws LedgerError.InvalidRange if [scope] names more than [BudgetLimits.MAX_SCOPE_ITEMS] ids in total. */
internal fun requireScopeSize(scope: BudgetScope) {
    if (scope.size > BudgetLimits.MAX_SCOPE_ITEMS) throw LedgerError.InvalidRange()
}
