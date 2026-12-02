package dev.imagh.pft.budget

import dev.imagh.pft.budget.period.BudgetPeriod
import dev.imagh.pft.money.Paise

/**
 * How one budget stands in one period (plan BD7, BD8). Every amount is exact paise; the only percentage is
 * [usedBps], which is for display (a bar) and never decides anything.
 *
 * @param period the period these figures are for.
 * @param limit the limit that applied to the period (its revision, B-4): above zero.
 * @param spent the sum of what the period's counted entries count, verified and unverified together.
 * @param verified the part of [spent] from verified transactions.
 * @param unverified the part of [spent] from transactions not yet verified (B-3); [verified] plus
 *   [unverified] is [spent].
 * @param remaining [limit] minus [spent]; negative when over.
 * @param usedBps [spent] as basis points of [limit], floored and capped at [BudgetLimits.MAX_USED_BPS].
 * @param thresholdAmount the alert threshold as an amount: the budget's threshold share of [limit], rounded
 *   up to a whole paisa.
 * @param status UNDER, AT_THRESHOLD or OVER, by comparing paise.
 * @param dailyPace what can be spent each remaining day to stay within the limit, counting today, or null
 *   when it does not apply (see [DailyPace]).
 */
data class BudgetProgress(
    val period: BudgetPeriod,
    val limit: Paise,
    val spent: Paise,
    val verified: Paise,
    val unverified: Paise,
    val remaining: Paise,
    val usedBps: Int,
    val thresholdAmount: Paise,
    val status: BudgetStatus,
    val dailyPace: Paise?,
)
