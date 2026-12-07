package dev.imagh.pft.budget.period

import dev.imagh.pft.ledger.validation.LedgerError
import java.time.LocalDate

/**
 * When a budget's periods start (plan BD2). Pure calendar dates: there is no time zone here, so the same
 * schedule gives the same periods on every device.
 *
 * @param type how the time is cut into periods.
 * @param anchor the date the user picks as "Starts on"; every period of a repeating type is computed from it.
 * @param customEnd the last day of the range: set for [PeriodType.CUSTOM] and for no other type.
 * @throws LedgerError.InvalidRange if [customEnd] is missing for CUSTOM or given for another type
 *   (NONE included), if it is before [anchor], or if either date is outside years 1 to 9999 (the range
 *   a [dev.imagh.pft.ledger.query.TransactionFilter] accepts, so a period always converts to epoch
 *   milliseconds without overflow).
 */
data class BudgetSchedule(
    val type: PeriodType,
    val anchor: LocalDate,
    val customEnd: LocalDate? = null,
) {
    init {
        if (type == PeriodType.CUSTOM && customEnd == null) throw LedgerError.InvalidRange()
        if (type != PeriodType.CUSTOM && customEnd != null) throw LedgerError.InvalidRange()
        if (customEnd != null && customEnd < anchor) throw LedgerError.InvalidRange()
        if (anchor.year !in YEAR_RANGE) throw LedgerError.InvalidRange()
        if (customEnd != null && customEnd.year !in YEAR_RANGE) throw LedgerError.InvalidRange()
    }

    internal companion object {
        /** Years a schedule may use: 1 to 9999, as for `TransactionFilter`. */
        val YEAR_RANGE = 1..9999
    }
}
