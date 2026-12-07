package dev.imagh.pft.app.ui.budgets

import dev.imagh.pft.app.ui.transactions.NameLookups
import dev.imagh.pft.budget.BudgetProgressService
import dev.imagh.pft.budget.BudgetService
import dev.imagh.pft.ledger.query.RecordNames
import dev.imagh.pft.ledger.settings.SettingsService

/**
 * What the budget detail's ViewModel reads and writes through, in one holder so the ViewModel stays at four
 * constructor parameters (detekt allows six; plan §2.2 item 27: D4e added the history here, not to the
 * constructor).
 *
 * @property progress the figures, the counted entries and the past periods.
 * @property budgets the budget service: archive, unarchive and the Home pin.
 * @property settings the audited settings, read for the Home pin list (written only through [budgets]).
 * @property names every account, category and tag a row can point at, archived ones included.
 * @property recordNames the name of a category or tag **whatever its state**, so a deleted one the budget still
 *   covers is named.
 * @property history the audit rows of the budget and its revisions, with the names they point at.
 */
internal class BudgetDetailReads(
    val progress: BudgetProgressService,
    val budgets: BudgetService,
    val settings: SettingsService,
    val names: suspend () -> NameLookups,
    val recordNames: RecordNames,
    val history: BudgetHistorySource,
)
