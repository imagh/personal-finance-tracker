package dev.imagh.pft.budget

import dev.imagh.pft.ledger.query.LedgerEntry
import dev.imagh.pft.money.Paise

/**
 * One expense that counts toward a budget in a period (plan BD8), with the part of it that counts.
 *
 * @param entry the expense with **all** its live lines, as the spending read returned it.
 * @param counted what this budget counts of it, always above zero: the whole amount for an overall or
 *   MANUAL budget, the sum of the matching lines for a scoped AUTO budget (so a Rs 2,000 expense can count
 *   Rs 1,200 here and Rs 2,000 in an overall budget).
 */
data class BudgetEntry(
    val entry: LedgerEntry.Single,
    val counted: Paise,
)
