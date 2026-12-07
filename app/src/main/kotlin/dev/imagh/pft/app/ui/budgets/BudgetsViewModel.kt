package dev.imagh.pft.app.ui.budgets

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.log.EntityAction
import dev.imagh.pft.app.log.EntityKind
import dev.imagh.pft.app.log.LogEvent
import dev.imagh.pft.app.log.SafeLog
import dev.imagh.pft.budget.BudgetProgressService
import dev.imagh.pft.budget.BudgetService
import dev.imagh.pft.budget.BudgetSummary
import dev.imagh.pft.ledger.category.Category
import dev.imagh.pft.ledger.category.CategoryKind
import dev.imagh.pft.ledger.category.CategoryService
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.validation.LedgerError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.LocalDate

/**
 * Everything the Budgets list shows.
 *
 * @property active the active budgets, each with its figures for the period shown on [today]; overall budgets
 *   first, then by name ignoring case (core's order).
 * @property archived the archived budgets in the same order, each with its own figures (kept for history).
 * @property categories the expense categories by id, archived ones included, for the glyph of a budget over one
 *   category. A budget's category that is not in here is drawn with the budget symbol.
 * @property today the day the figures were read for (the clock's zone), which decides each row's "days left"; null
 *   until [loaded].
 * @property loaded false until the first read finishes, so the screen does not flash "No budgets yet".
 * @property undo the budget whose delete can still be undone, or null. Only the latest delete is offered. Never
 *   shown or logged: it only identifies the offer.
 * @property failedAction the action that failed unexpectedly and has not been shown yet; the screen shows a fixed
 *   "Couldn't ... Try again." message and calls [BudgetsViewModel.failureShown].
 */
data class BudgetsUiState(
    val active: List<BudgetSummary> = emptyList(),
    val archived: List<BudgetSummary> = emptyList(),
    val categories: Map<CategoryId, Category> = emptyMap(),
    val today: LocalDate? = null,
    val loaded: Boolean = false,
    val undo: BudgetId? = null,
    val failedAction: EntityAction? = null,
)

/**
 * The Budgets list's state and actions (plan BD9, BD10): archive, unarchive, delete and its undo.
 *
 * - **One read per refresh.** [BudgetProgressService.overview] (active and archived together, so one spending
 *   read) and the expense categories are read on construction, after every action and whenever the screen asks
 *   ([reload], when it resumes); nothing observes the database. "Now" and the zone come from [clock], asked once at
 *   the start of each read, so a midnight rollover or a zone change shows on the next read. A read that throws (a
 *   budget with no limit, which core refuses) is not caught: it fails loudly rather than showing a made-up list.
 * - **One at a time.** Actions and reads run one after another (a [Mutex]), so a read that started before an action
 *   never overwrites the list with older data.
 * - **Failures (as the accounts list).** A [LedgerError] (the budget was deleted or never existed, from another
 *   path, or a restore whose name was taken meanwhile) is a stale list, not an error: the list is refreshed. Any
 *   other exception leaves the list as it was, sets [BudgetsUiState.failedAction] (a fixed message, never exception
 *   text) and logs one enum-only `entity_action_failed` event with [EntityKind.BUDGET]. A cancellation is rethrown.
 *   Every action is one audited transaction, so a failed one leaves nothing behind and can be retried.
 * - **Undo.** A successful [delete] offers [BudgetsUiState.undo]; [undo] restores that budget (an audited RESTORE)
 *   and clears the offer, as does [dismissUndo]. The screen offers Delete on archived rows only.
 *
 * @param budgets the budget service (audited writes).
 * @param progress the read side: each budget's figures.
 * @param categories the category service, for the expense categories' glyphs.
 * @param clock gives the clock for each read: its instant is "now" and its zone is the user's.
 */
class BudgetsViewModel(
    private val budgets: BudgetService,
    private val progress: BudgetProgressService,
    private val categories: CategoryService,
    private val clock: () -> Clock,
) : ViewModel() {
    private val mutableState = MutableStateFlow(BudgetsUiState())
    private val serial = Mutex()

    /** The screen's state. */
    val state: StateFlow<BudgetsUiState> = mutableState.asStateFlow()

    init {
        reload()
    }

    /** Reads the list again (the screen calls this when it resumes, after an edit elsewhere). */
    fun reload() {
        viewModelScope.launch { serial.withLock { refresh() } }
    }

    /** Archives [id]; it moves to the archived section. */
    fun archive(id: BudgetId) = perform(EntityAction.ARCHIVE) { budgets.archive(id) }

    /** Makes the archived budget [id] active again. */
    fun unarchive(id: BudgetId) = perform(EntityAction.UNARCHIVE) { budgets.unarchive(id) }

    /** Deletes [id] (a tombstone) and offers to undo it. */
    fun delete(id: BudgetId) = perform(EntityAction.DELETE, offerUndoFor = id) { budgets.delete(id) }

    /** Restores the budget whose delete is on offer; does nothing without an offer. */
    fun undo() {
        val id = mutableState.value.undo ?: return
        perform(EntityAction.RESTORE, consumesOffer = true) { budgets.restore(id) }
    }

    /** The offer ended without Undo (timeout, swipe, or the screen went away): the delete stands. */
    fun dismissUndo() = mutableState.update { it.copy(undo = null) }

    /** The screen showed the failure message. */
    fun failureShown() = mutableState.update { it.copy(failedAction = null) }

    private suspend fun refresh(offerUndoFor: BudgetId? = null) {
        val now = clock()
        val today = LocalDate.now(now)
        val summaries = progress.overview(today, now.zone, includeArchived = true)
        val expense = categories.lists(CategoryKind.EXPENSE)
        val (archived, active) = summaries.partition { it.budget.meta.isArchived }
        mutableState.update {
            it.copy(
                active = active,
                archived = archived,
                categories = (expense.active + expense.archived).associateBy { category -> category.meta.id },
                today = today,
                loaded = true,
                undo = offerUndoFor ?: it.undo,
            )
        }
    }

    private fun perform(
        action: EntityAction,
        offerUndoFor: BudgetId? = null,
        consumesOffer: Boolean = false,
        write: suspend () -> Unit,
    ) {
        viewModelScope.launch {
            serial.withLock {
                var offer: BudgetId? = null
                try {
                    write()
                    offer = offerUndoFor
                } catch (_: LedgerError) {
                    // The budget is gone or was never there (changed elsewhere): the refresh below shows the truth.
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Deliberately broad: whatever went wrong, the user can retry, and the write is one
                    // transaction so nothing partial exists. The exception is dropped on purpose: logs and
                    // screens must not carry its text (SEC-5).
                    SafeLog.event(LogEvent.EntityActionFailed(EntityKind.BUDGET, action))
                    mutableState.update {
                        it.copy(failedAction = action, undo = if (consumesOffer) null else it.undo)
                    }
                    return@withLock
                }
                refresh(offer)
                if (consumesOffer) mutableState.update { it.copy(undo = null) }
            }
        }
    }

    companion object {
        /** A factory that builds the ViewModel over [services] and [clock] (there is no DI framework). */
        fun factory(
            services: AppServices,
            clock: () -> Clock,
        ): ViewModelProvider.Factory =
            viewModelFactory {
                initializer { BudgetsViewModel(services.budgets, services.budgetProgress, services.categories, clock) }
            }
    }
}
