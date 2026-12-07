package dev.imagh.pft.app.ui.budgets

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.log.EntityKind
import dev.imagh.pft.app.ui.common.FieldError
import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.app.ui.common.SaveOutcome
import dev.imagh.pft.app.ui.common.launchSave
import dev.imagh.pft.budget.Budget
import dev.imagh.pft.budget.BudgetCounting
import dev.imagh.pft.budget.BudgetDraft
import dev.imagh.pft.budget.BudgetEdit
import dev.imagh.pft.budget.BudgetService
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.category.CategoryKind
import dev.imagh.pft.ledger.category.CategoryService
import dev.imagh.pft.ledger.tag.TagService
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.money.PaiseFormat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate

/**
 * Creates or edits one budget (plan D4c, BD5, BD12). Its save shape is [launchSave], shared with the account and
 * category forms.
 *
 * - **Validation is core's.** Each field goes through core's own rule where one exists (the name through
 *   `Validation.requireName`, the limit through `PaiseParser` and a positive check, the alert level as a whole
 *   percent in ASCII digits stored in basis points) and every invalid field shows its own fixed error at once;
 *   `BudgetService` validates again on save. The form never logs or shows what was typed.
 * - **Create** offers the name, limit, period type, "Starts on", "Ends on" (Fixed dates only), counting mode,
 *   scope (AUTO only) and alert level. "Starts on" opens on a default that follows the type and **re-defaults when
 *   the type changes only while the user has not picked a date** (a picked date is kept). **Switching away from
 *   Fixed dates drops "Ends on"** and **choosing MANUAL drops the scope**, so a No end or manual draft never
 *   carries them.
 * - **Edit** reads the budget on construction (live budgets, archived ones included) and prefills the name, the
 *   limit of the shown period, the alert level and the scope. **The period, its dates and the counting mode are
 *   fixed once created** (plan Q1): changes to them are ignored, and the edit carries none of them. The id is an
 *   untrusted navigation argument, compared as text with the stored ids; an unknown, deleted or malformed one ends
 *   in [BudgetEditUiState.notFound]. An alert level stored in a basis-point value that is not a whole percent is
 *   saved as stored while its text is untouched, so an edit of the name cannot silently round it.
 * - **One save.** [submit] sets [BudgetEditUiState.saving] before it launches the save and ignores calls while
 *   saving, once saved, before the form has loaded, and after not-found. It must be called on the main thread (the
 *   UI does), which makes the check-then-set atomic.
 * - **Refusals and failures.** A name another budget has is shown under the name field and nothing is logged. A
 *   budget deleted after the form loaded ends in not-found with nothing logged. Any other failure saves nothing,
 *   resets saving, shows a fixed message, keeps the typed text and logs one enum-only `entity_save_failed` event.
 *   A scope reference that was deleted while the form was open is reported by core as not found and therefore also
 *   ends the form (a stale screen; nothing is saved).
 * - **Reading** is not caught: a corrupt row fails loudly, as on the list.
 *
 * @param budgets the budget service.
 * @param categories the category service, for the scope's expense categories.
 * @param tags the tag service, for the scope's tags.
 * @param clock gives the clock for "today" and the zone; asked once when the form loads and once per save.
 * @param budgetId the id of the budget to edit as it arrived (untrusted text), or null to create.
 */
class BudgetEditViewModel(
    private val budgets: BudgetService,
    private val categories: CategoryService,
    private val tags: TagService,
    private val clock: () -> Clock,
    budgetId: String?,
) : ViewModel() {
    private val mutableState = MutableStateFlow(BudgetEditUiState(editing = budgetId != null))

    /** The screen's state. */
    val state: StateFlow<BudgetEditUiState> = mutableState.asStateFlow()

    /** The budget being edited, once read; null when creating. Main thread only. */
    private var original: Budget? = null

    /** The alert text the form was prefilled with, to tell an untouched level from an edited one. */
    private var prefilledAlert: String? = null

    init {
        viewModelScope.launch { load(budgetId) }
    }

    /** Applies [change] to the form; its field's error and any save-failed message clear (see [after]). */
    fun onChange(change: BudgetEditChange) = mutableState.update { it.after(change) }

    /**
     * Save was tapped: validates every field and, if all are valid, saves. Errors appear on the field(s) at fault;
     * nothing is saved then. Ignored while saving, once saved, before the form has loaded and when the budget is
     * not found.
     */
    fun submit() {
        val current = mutableState.value
        if (current.busy || current.closed) return
        val verdict = current.validated()
        val values = verdict.values
        if (values == null) {
            mutableState.value = verdict.state.copy(saveFailed = false)
            return
        }
        mutableState.value = verdict.state.copy(saving = true, saveFailed = false)
        val target = original
        val alertBps =
            target?.takeIf { current.alertAt.text == prefilledAlert }?.alertThresholdBps ?: values.alertBps
        viewModelScope.launchSave(EntityKind.BUDGET, ::finished, ::showRefusal) { write(target, values, alertBps) }
    }

    /** The audited write: an edit of [target], or a new budget when it is null. */
    private suspend fun write(
        target: Budget?,
        values: BudgetValues,
        alertBps: Int,
    ) {
        if (target != null) {
            val edit = BudgetEdit(values.name, values.limit, values.scope, alertBps)
            budgets.edit(target.meta.id, edit, LocalDate.now(clock()))
            return
        }
        // A valid new budget always has a schedule (`validated`); a missing one fails closed as a failed save.
        val schedule = checkNotNull(values.schedule)
        val counting = values.scope?.let { BudgetCounting.Auto(it) } ?: BudgetCounting.Manual
        budgets.create(BudgetDraft(values.name, schedule, values.limit, counting, alertBps))
    }

    /** Reads the choices (and the budget asked for) and prefills the form, or ends in not found. */
    private suspend fun load(rawId: String?) {
        val today = LocalDate.now(clock())
        val choices = BudgetEditChoices(categories.lists(CategoryKind.EXPENSE), tags.lists())
        if (rawId == null) {
            mutableState.update {
                it.copy(
                    loaded = true,
                    choices = choices,
                    today = today,
                    startsOn = PeriodType.MONTHLY.defaultStart(today),
                )
            }
            return
        }
        // Compared as text, never turned into an id first: the argument is untrusted.
        val lists = budgets.lists()
        val found = (lists.active + lists.archived).firstOrNull { it.meta.id.value == rawId }
        val withLimit = found?.let { budgets.get(it.meta.id, today) }
        if (withLimit == null) {
            mutableState.update { it.copy(loaded = true, notFound = true) }
            return
        }
        val budget = withLimit.budget
        original = budget
        val alertText = bpsToPercent(budget.alertThresholdBps).toString()
        prefilledAlert = alertText
        val scope = budget.scope
        mutableState.update {
            it.copy(
                loaded = true,
                name = FieldState(budget.name),
                limit = FieldState(PaiseFormat.format(withLimit.limit).removePrefix(RUPEE_SIGN)),
                periodType = budget.periodType,
                startsOn = budget.anchorDate,
                endsOn = budget.customEndDate,
                counting = budget.countingMode,
                scopeChosen = scope != null && !scope.isOverall,
                categoryIds = scope?.categoryIds.orEmpty(),
                tagIds = scope?.tagIds.orEmpty(),
                alertAt = FieldState(alertText),
                choices = choices,
                today = today,
            )
        }
    }

    /** The save ended as [outcome] (see [launchSave]); the failure has been logged by now. */
    private fun finished(outcome: SaveOutcome) =
        mutableState.update {
            when (outcome) {
                SaveOutcome.SAVED -> it.copy(saving = false, saved = true)
                // The budget (or a scope reference) vanished since the form loaded: a stale screen, not an error.
                SaveOutcome.VANISHED -> it.copy(saving = false, notFound = true)
                SaveOutcome.FAILED -> it.copy(saving = false, saveFailed = true)
            }
        }

    /**
     * Shows a rule that is about a field (a name another budget has) under it and ends the save without logging.
     * Returns false for any other rule: the form checked those already, so they are an unexpected failure.
     */
    private fun showRefusal(rule: LedgerError): Boolean {
        val error: FieldError = if (rule is LedgerError.DuplicateName) FieldError.Duplicate else return false
        mutableState.update { it.copy(name = it.name.copy(error = error), saving = false) }
        return true
    }

    companion object {
        /** The rupee sign [PaiseFormat] puts first; the form shows it as a prefix, not as text. */
        private const val RUPEE_SIGN = "₹"

        /**
         * A factory that builds the ViewModel over [services] and [clock] (there is no DI framework).
         *
         * @param budgetId the budget to edit as it arrived (untrusted), or null to create.
         */
        fun factory(
            services: AppServices,
            clock: () -> Clock,
            budgetId: String?,
        ): ViewModelProvider.Factory =
            viewModelFactory {
                initializer {
                    BudgetEditViewModel(services.budgets, services.categories, services.tags, clock, budgetId)
                }
            }
    }
}

/** The form cannot take a Save right now: a save is running, or it has not loaded yet. */
private val BudgetEditUiState.busy: Boolean get() = saving || !loaded

/** The form's work is over: it saved, or the budget is gone. */
private val BudgetEditUiState.closed: Boolean get() = saved || notFound
