package dev.imagh.pft.budget

import dev.imagh.pft.ledger.entity.EntityMeta
import dev.imagh.pft.ledger.entity.LedgerEntity
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.ids.BudgetRevisionId
import dev.imagh.pft.money.Paise
import java.time.LocalDate

/**
 * The limit of a [Budget] from a date on (plan BD6, B-4): the limit for a period is the revision with
 * the greatest [effectiveFrom] on or before the period's start, so editing the limit never rewrites
 * a past period.
 *
 * Its id is `NameBasedId.of("budget-revision", budgetId, effectiveFrom)`, so there is at most one
 * revision per budget and date and a second edit in the same period **updates** it. Written only by
 * [BudgetService]; never tombstoned (deleting a budget leaves its revisions as they are).
 *
 * @param budgetId the budget it belongs to.
 * @param effectiveFrom the first day it applies: the budget's anchor for revision 1, else the start of
 *   the period the edit was made in.
 * @param limitAmount the limit for a period, positive paise (named as its audit column).
 */
data class BudgetRevision(
    override val meta: EntityMeta<BudgetRevisionId>,
    val budgetId: BudgetId,
    val effectiveFrom: LocalDate,
    val limitAmount: Paise,
) : LedgerEntity<BudgetRevisionId, BudgetRevision> {
    override val auditType = "budget_revision"

    override fun auditFields(): Map<String, String?> =
        mapOf(
            "budget_id" to budgetId.value,
            "effective_from" to effectiveFrom.toString(),
            "limit_amount" to limitAmount.value.toString(),
        )

    override fun withMeta(meta: EntityMeta<BudgetRevisionId>) = copy(meta = meta)
}
