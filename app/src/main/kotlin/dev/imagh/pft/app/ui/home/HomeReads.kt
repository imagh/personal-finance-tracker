package dev.imagh.pft.app.ui.home

import dev.imagh.pft.budget.BudgetProgressService
import dev.imagh.pft.ledger.query.TransactionQueries
import dev.imagh.pft.ledger.settings.SettingsService

/**
 * What [HomeViewModel] reads through, in one plain holder so the ViewModel stays at six constructor parameters
 * (detekt's `LongParameterList` flags seven; plan D4f, §2.2 item 27). A holder, not an interface: it has no second
 * implementation, and tests build it over the real services.
 *
 * @property transactions this month's totals and the newest entries.
 * @property budgets the pinned budgets' cards (`homeCards`).
 * @property settings the audited settings, read for the pin list
 *   ([dev.imagh.pft.budget.BudgetSettingKeys.HOME_BUDGET_IDS]).
 */
internal class HomeReads(
    val transactions: TransactionQueries,
    val budgets: BudgetProgressService,
    val settings: SettingsService,
)
