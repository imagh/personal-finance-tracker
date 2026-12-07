package dev.imagh.pft.app.ui.budgets

import dev.imagh.pft.app.log.EntityAction
import dev.imagh.pft.app.ui.transactions.DayEntries
import dev.imagh.pft.app.ui.transactions.NameLookups
import dev.imagh.pft.app.ui.transactions.UndoNotice
import dev.imagh.pft.budget.BudgetDetail
import dev.imagh.pft.budget.PeriodProgress
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.money.Paise
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * A category or tag a budget covers, named for the "Covers" fact.
 *
 * @property name the record's name, or null when no record of that id exists any more (shown as "unknown").
 * @property deleted true when the record was deleted: its name is still shown, marked, because the budget still
 *   covers it (it can match nothing new).
 */
internal data class ScopeName(
    val name: String?,
    val deleted: Boolean,
)

/** Where the detail goes next in a repeating budget's periods. */
internal sealed interface PeriodStep {
    /** The period before the shown one. Ignored at the first. */
    data object Previous : PeriodStep

    /** The period after the shown one. Ignored at the current one. */
    data object Next : PeriodStep

    /** The period that starts on [start] (a row of "Past periods"); anything that is not one of the budget's periods
     * shows the current period instead. */
    data class Open(
        val start: LocalDate,
    ) : PeriodStep
}

/**
 * Everything the budget detail shows.
 *
 * @property loaded false until the first read finishes, so nothing flashes.
 * @property notFound true when the id names no live budget (unknown, deleted or malformed); the route leaves.
 * @property detail the budget's figures in the shown period, the counted entries and the stepper's ends.
 * @property today the day the figures were read for.
 * @property past the periods before the shown one, newest first (repeating budgets only), at most
 *   `BudgetLimits.HISTORY_PERIODS`.
 * @property days the counted expenses grouped by their day in the clock's zone, newest first.
 * @property counted what the budget counts of each listed expense; its values add up to the spend.
 * @property names the account, category and tag names the rows need.
 * @property covers the categories (by name) then the tags (by name) the scope names; empty for an overall or a
 *   manual budget.
 * @property history the audit rows behind the History section and the names they need; null before the first read.
 * @property zone the user's zone, for the history's times.
 * @property pinned whether the budget is on Home.
 * @property homeFull true when it is not on Home and six others are, so "Show on Home" is disabled.
 * @property left true after the budget was archived from here: the route returns to the list.
 * @property failedAction the action that failed unexpectedly, until the screen has shown its fixed message.
 * @property pinRefused true after a seventh pin was refused, until the screen has shown "Up to 6 budgets on Home".
 * @property notice why the last Undo of a transaction delete did not bring it back, until shown.
 */
internal data class BudgetDetailUiState(
    val loaded: Boolean = false,
    val notFound: Boolean = false,
    val detail: BudgetDetail? = null,
    val today: LocalDate? = null,
    val past: List<PeriodProgress> = emptyList(),
    val days: List<DayEntries> = emptyList(),
    val counted: Map<TransactionId, Paise> = emptyMap(),
    val names: NameLookups = NameLookups(emptyMap(), emptyMap(), emptyMap()),
    val covers: List<ScopeName> = emptyList(),
    val history: BudgetHistoryRead? = null,
    val zone: ZoneId = ZoneOffset.UTC,
    val pinned: Boolean = false,
    val homeFull: Boolean = false,
    val left: Boolean = false,
    val failedAction: EntityAction? = null,
    val pinRefused: Boolean = false,
    val notice: UndoNotice? = null,
)
