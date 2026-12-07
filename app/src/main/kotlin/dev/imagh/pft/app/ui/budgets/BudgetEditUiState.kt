package dev.imagh.pft.app.ui.budgets

import dev.imagh.pft.app.ui.common.FieldError
import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.budget.BudgetLimits
import dev.imagh.pft.budget.CountingMode
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.category.CategoryLists
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.tag.TagLists
import java.time.LocalDate

/**
 * What the scope pickers offer: every expense category and every tag, archived ones included (an archived one is
 * drawn only where the budget already has it).
 *
 * @property categories the expense categories, active and archived, in core's order.
 * @property tags the tags, active and archived, in core's order.
 */
data class BudgetEditChoices(
    val categories: CategoryLists = CategoryLists(emptyList(), emptyList()),
    val tags: TagLists = TagLists(emptyList(), emptyList()),
)

/**
 * Everything the budget form shows (plan BD12).
 *
 * @property editing true when an existing budget is edited, false when one is created. Editing shows the name, the
 *   limit, the alert level and (for an AUTO budget) the scope only: the period, its dates and the counting mode
 *   are fixed once created (plan Q1, BD15).
 * @property loaded false until the choices (and the budget being edited) have been read, so nothing is drawn and
 *   no "not found" is said before the answer is known.
 * @property notFound true when the budget asked for does not exist, was deleted, or the id was not an id at all
 *   (an untrusted navigation argument); the route then leaves the screen.
 * @property name the budget's name as typed, with its error.
 * @property limit the limit for each period as typed ("Limit"), with its error. Editing it from the shown period on
 *   adds a limit revision (plan BD6).
 * @property periodType how time is cut into periods (create only); "Every month" by default.
 * @property startsOn the "Starts on" date (create only): the anchor every period is counted from. Null until
 *   [loaded]. Defaults by [periodType] ([defaultStart]) until the user picks one ([startsOnEdited]).
 * @property startsOnEdited true once the user has picked "Starts on", so a later change of type keeps it.
 * @property endsOn the "Ends on" date: set only for [PeriodType.CUSTOM] (Fixed dates), null for every other type.
 * @property endsError why [endsOn] is refused (before [startsOn]), or null.
 * @property counting how the budget counts (create only): by category (AUTO) or by assignment (MANUAL).
 * @property scopeChosen for an AUTO budget, false for "All spending" and true for "Choose" (the categories and tags
 *   below). Always false for MANUAL.
 * @property categoryIds the categories chosen; empty for MANUAL and not saved unless [scopeChosen].
 * @property tagIds the tags chosen; same rules as [categoryIds].
 * @property scopeError why the scope is refused ("Choose" with nothing chosen, or more than
 *   [BudgetLimits.MAX_SCOPE_ITEMS] items), or null.
 * @property alertAt the alert level as typed: a whole percent from 1 to 100, ASCII digits only; 80 by default.
 * @property choices what the scope pickers offer.
 * @property today the day the defaults were worked out for (the clock's zone); null until [loaded].
 * @property saving true from a valid Save until the save finishes; the screen disables Save.
 * @property saved true once the budget is saved; the route then leaves the screen.
 * @property saveFailed true after an unexpected failure to save: the screen shows a fixed "try again" message,
 *   cleared by editing a field or submitting again; the typed text is kept.
 */
data class BudgetEditUiState(
    val editing: Boolean = false,
    val loaded: Boolean = false,
    val notFound: Boolean = false,
    val name: FieldState = FieldState(),
    val limit: FieldState = FieldState(),
    val periodType: PeriodType = PeriodType.MONTHLY,
    val startsOn: LocalDate? = null,
    val startsOnEdited: Boolean = false,
    val endsOn: LocalDate? = null,
    val endsError: FieldError? = null,
    val counting: CountingMode = CountingMode.AUTO,
    val scopeChosen: Boolean = false,
    val categoryIds: Set<CategoryId> = emptySet(),
    val tagIds: Set<TagId> = emptySet(),
    val scopeError: FieldError? = null,
    val alertAt: FieldState = FieldState(DEFAULT_ALERT_TEXT),
    val choices: BudgetEditChoices = BudgetEditChoices(),
    val today: LocalDate? = null,
    val saving: Boolean = false,
    val saved: Boolean = false,
    val saveFailed: Boolean = false,
) {
    internal companion object {
        /** The alert level a new budget starts with, in whole percent (core's default is the same 80%). */
        const val DEFAULT_ALERT_TEXT = "80"
    }
}

/**
 * One edit of the form, the single entry point of [BudgetEditViewModel.onChange] (a form this wide would
 * otherwise pass detekt's function limit with one handler per field). A change to a field fixed once created is
 * ignored while editing.
 */
sealed interface BudgetEditChange {
    /** The name field was edited to [text]. */
    data class Name(
        val text: String,
    ) : BudgetEditChange

    /** The limit field was edited to [text]. */
    data class Limit(
        val text: String,
    ) : BudgetEditChange

    /** The alert-at field was edited to [text]. */
    data class AlertAt(
        val text: String,
    ) : BudgetEditChange

    /** A period type was chosen. */
    data class Period(
        val type: PeriodType,
    ) : BudgetEditChange

    /** "Starts on" was picked. */
    data class StartsOn(
        val date: LocalDate,
    ) : BudgetEditChange

    /** "Ends on" was picked (Fixed dates only). */
    data class EndsOn(
        val date: LocalDate,
    ) : BudgetEditChange

    /** By category or "I'll add them" was chosen. */
    data class Counting(
        val mode: CountingMode,
    ) : BudgetEditChange

    /** "All spending" (false) or "Choose" (true) was chosen. */
    data class ScopeChosen(
        val chosen: Boolean,
    ) : BudgetEditChange

    /** The chosen categories changed to [ids]. */
    data class Categories(
        val ids: Set<CategoryId>,
    ) : BudgetEditChange

    /** The chosen tags changed to [ids]. */
    data class Tags(
        val ids: Set<TagId>,
    ) : BudgetEditChange
}
