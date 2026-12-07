package dev.imagh.pft.app.ui.budgets

import dev.imagh.pft.app.ui.common.HistoryNames
import dev.imagh.pft.app.ui.common.named
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.audit.AuditQueries
import dev.imagh.pft.ledger.identity.IdentityService
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.query.RecordNames

/**
 * The audit rows behind a budget's history and the names they need.
 *
 * @property entries the rows of the budget and its revisions, in no promised order; the mapper sorts them.
 * @property names the names the rows point at.
 */
internal class BudgetHistoryRead(
    val entries: List<AuditEntry>,
    val names: HistoryNames,
)

/**
 * Reads the audit trail of a budget and the names it needs: user and device through [IdentityService], a category
 * or tag through [RecordNames], which also names deleted ones. Reads only; nothing is logged.
 */
internal class BudgetHistorySource(
    private val audit: AuditQueries,
    private val identity: IdentityService,
    private val names: RecordNames,
) {
    /** The history rows of budget [id] and the names they point at. */
    suspend fun read(id: BudgetId): BudgetHistoryRead {
        val entries = audit.forBudget(id)
        val refs = BudgetHistoryMapper.referencedIds(entries)
        return BudgetHistoryRead(
            entries,
            HistoryNames(
                accounts = emptyMap(),
                categories = refs.categories.named { names.category(CategoryId(it)) },
                tags = refs.tags.named { names.tag(TagId(it)) },
                users = identity.users().associate { it.id to it.displayName },
                devices = refs.devices.mapNotNull { id -> identity.device(id)?.let { id to it.label } }.toMap(),
            ),
        )
    }
}
