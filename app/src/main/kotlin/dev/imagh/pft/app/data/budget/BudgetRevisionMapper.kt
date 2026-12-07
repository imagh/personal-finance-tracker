package dev.imagh.pft.app.data.budget

import dev.imagh.pft.app.data.common.EntityMapper
import dev.imagh.pft.app.data.common.MetaMapper
import dev.imagh.pft.budget.BudgetRevision
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.ids.BudgetRevisionId
import dev.imagh.pft.money.Paise
import java.time.LocalDate
import java.time.format.DateTimeParseException

/**
 * Maps a core [BudgetRevision] to its [BudgetRevisionEntity] row and back. A stored revision is
 * untrusted on read: an unparsable `effective_from` or a non-positive `limit_amount` is a corrupt row,
 * so it **fails closed** with `IllegalStateException` naming the column, never the value (plan §4, BD6).
 */
object BudgetRevisionMapper : EntityMapper<BudgetRevision, BudgetRevisionEntity> {
    override fun toRow(model: BudgetRevision): BudgetRevisionEntity =
        BudgetRevisionEntity(
            meta = MetaMapper.toColumns(model.meta),
            budgetId = model.budgetId.value,
            effectiveFrom = model.effectiveFrom.toString(),
            limitAmount = model.limitAmount.value,
        )

    /**
     * The revision stored in [row].
     *
     * @throws IllegalStateException if `effective_from` does not parse or `limit_amount` is not positive.
     */
    override fun toModel(row: BudgetRevisionEntity): BudgetRevision {
        val effectiveFrom =
            try {
                LocalDate.parse(row.effectiveFrom)
            } catch (_: DateTimeParseException) {
                error("A budget revision row has an unparsable date in column effective_from")
            }
        check(row.limitAmount > 0) { "A budget revision row has a non-positive value in column limit_amount" }
        return BudgetRevision(
            meta = MetaMapper.toMeta(row.meta, ::BudgetRevisionId),
            budgetId = BudgetId(row.budgetId),
            effectiveFrom = effectiveFrom,
            limitAmount = Paise(row.limitAmount),
        )
    }
}
