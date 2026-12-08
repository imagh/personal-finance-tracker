package dev.imagh.pft.app.ui.recurring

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
import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.app.ui.common.checkAmount
import dev.imagh.pft.app.ui.common.positive
import dev.imagh.pft.app.ui.transactions.RUPEE_SIGN
import dev.imagh.pft.ledger.category.Category
import dev.imagh.pft.ledger.category.CategoryKind
import dev.imagh.pft.ledger.category.CategoryService
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.tx.TransactionRunner
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.money.PaiseFormat
import dev.imagh.pft.recurring.ConfirmAdjust
import dev.imagh.pft.recurring.DueItem
import dev.imagh.pft.recurring.RecurringCatchUp
import dev.imagh.pft.recurring.RecurringLists
import dev.imagh.pft.recurring.RecurringOverview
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
import java.time.ZoneId

/**
 * Everything the Recurring screen shows. Nothing is drawn until [loaded].
 *
 * @property loaded false until the first read finishes, so the screen does not flash an empty state.
 * @property today the day the lists were read for (the clock's zone), which decides each row's chip.
 * @property lists the waiting dates, the active rules and the inactive ones, in core's order (plan ED13).
 * @property categories the expense and income categories by id, archived ones included, for the rows' glyphs. A
 *   rule whose category is not in here is drawn with the generic symbol.
 * @property sheet the open confirm sheet, or null.
 * @property failedAction the action that failed unexpectedly and has not been shown yet; the screen shows the
 *   action's fixed "Couldn't ... Try again." message and calls [RecurringViewModel.failureShown].
 */
internal data class RecurringUiState(
    val loaded: Boolean = false,
    val today: LocalDate = NO_DAY,
    val lists: RecurringLists = RecurringLists(emptyList(), emptyList(), emptyList()),
    val categories: Map<CategoryId, Category> = emptyMap(),
    val sheet: ConfirmSheetState? = null,
    val failedAction: EntityAction? = null,
)

/** The day an unloaded state stands on; nothing draws it. */
private val NO_DAY: LocalDate = LocalDate.ofEpochDay(0)

/**
 * The Recurring screen's state and its two actions, confirm and skip a waiting date (plan ED15, ED16). It reads
 * through core only ([RecurringOverview.lists]); it writes only through [RecurringCatchUp.confirm] and
 * [RecurringCatchUp.skip], which are one audited transaction each, so a failed action leaves nothing behind.
 *
 * - **Read on demand.** It reads on construction and when the screen asks: [onResume] skips only the first resume
 *   after construction, which the read made on construction already covers (a second read at start queued behind
 *   it and, in tests, outlived the database); the screen also calls [reload] when the foreground catch-up's run
 *   counter ticks (ED14). Nothing observes the database. "Now" and the zone come from [clock], asked once at the
 *   start of each read and each action. The lists and the categories are read in one transaction, so they agree.
 * - **One at a time.** Reads and actions run one after another (a [Mutex]), so a read that started before an
 *   action never overwrites the list with older data.
 * - **The sheet.** [openSheet] fills [ConfirmSheetState] from the rule (for an automatic date the ledger refused,
 *   it first reads why, so the sheet never flashes a Confirm it cannot honour). [onSheetChange] edits the amount
 *   or the day; the amount is checked by the shared amount rule when [confirm] is called. [confirm] and [skip] set
 *   [ConfirmSheetState.working] **synchronously**, and ignore a call while it is set, so a double tap is one
 *   write; the sheet cannot be edited or dismissed while it is.
 * - **How a refusal lands.** A malformed amount is shown under the field and nothing is written. A refusal of the
 *   ledger is read as a stale screen, not an error: the date was handled elsewhere or the rule is gone (the sheet
 *   closes and the lists are read again), or a record the rule uses can no longer be used (the sheet shows the
 *   reasons in place of Confirm). Any other exception leaves the sheet and what was typed as they were, sets
 *   [RecurringUiState.failedAction] (a fixed message, never exception text) and logs one enum-only
 *   `entity_action_failed` event with [EntityKind.RECURRING_RULE]. A cancellation is rethrown.
 * - **Not logged.** The rule's name, its amount and its dates are shown, never logged (CLAUDE.md §3.7).
 *
 * @param overview the reads: the three lists, and a rule's detail for the unusable records.
 * @param catchUp confirm and skip.
 * @param categories the category service, for the rows' glyphs.
 * @param runner runs the lists and the categories as one read.
 * @param clock gives the clock for each read and action: its instant is "now" and its zone is the user's.
 */
internal class RecurringViewModel(
    private val overview: RecurringOverview,
    private val catchUp: RecurringCatchUp,
    private val categories: CategoryService,
    private val runner: TransactionRunner,
    private val clock: () -> Clock,
) : ViewModel() {
    private val mutableState = MutableStateFlow(RecurringUiState())
    private val serial = Mutex()

    /** True until the first [onResume]: the read made on construction stands in for it. */
    private var creationReadCoversResume = true

    /** The screen's state. */
    val state: StateFlow<RecurringUiState> = mutableState.asStateFlow()

    init {
        reload()
    }

    /** Reads the lists again (the screen calls this when the foreground catch-up wrote something). */
    fun reload() {
        viewModelScope.launch { serial.withLock { refresh() } }
    }

    /**
     * The screen resumed: reads again, **except for the first resume after creation**, which the read made on
     * construction already covers. Main thread only.
     */
    fun onResume() {
        if (creationReadCoversResume) creationReadCoversResume = false else reload()
    }

    /**
     * Opens the confirm sheet for [item], one of [RecurringUiState.lists]'s waiting dates. An automatic date the
     * ledger refused first has its reasons read, so the sheet opens already without Confirm when its rule's records
     * are unusable.
     */
    fun openSheet(item: DueItem) {
        viewModelScope.launch {
            serial.withLock {
                val rule = item.rule
                val reasons =
                    if (item.blocked) {
                        blockedReasons(
                            overview,
                            rule.meta.id,
                            LocalDate.now(clock()),
                        )
                    } else {
                        emptySet()
                    }
                mutableState.update {
                    it.copy(
                        sheet =
                            ConfirmSheetState(
                                ruleId = rule.meta.id,
                                dueDate = item.dueDate,
                                name = rule.name,
                                type = rule.type,
                                amount = FieldState(PaiseFormat.format(rule.amount).removePrefix(RUPEE_SIGN)),
                                occurredOn = item.dueDate,
                                reasons = reasons,
                            ),
                    )
                }
            }
        }
    }

    /** Applies an edit to the open sheet; ignored with no sheet and while a confirm or skip is in flight. */
    fun onSheetChange(change: SheetChange) = mutableState.editSheet { it.with(change) }

    /** Closes the sheet; ignored while a confirm or skip is in flight. */
    fun dismissSheet() = mutableState.update { if (it.sheet?.working == true) it else it.copy(sheet = null) }

    /**
     * Accepts the open sheet's date as a verified transaction for the amount and day on the sheet. A malformed
     * amount is shown under the field and nothing is written; a sheet without Confirm, or one already working, is
     * ignored.
     */
    fun confirm() {
        val sheet = mutableState.value.sheet
        if (sheet == null || sheet.working || !sheet.canConfirm) return
        val checked = sheet.amount.checkAmount().positive()
        val amount = checked.value
        if (amount == null) {
            mutableState.editSheet { it.copy(amount = checked.state) }
        } else {
            perform(sheet, EntityAction.CONFIRM) { today, zone ->
                catchUp.confirm(sheet.ruleId, sheet.dueDate, ConfirmAdjust(amount, sheet.occurredOn), today, zone)
            }
        }
    }

    /** Declines the open sheet's date: no transaction is created. Ignored with no sheet or while one is in flight. */
    fun skip() {
        val sheet = mutableState.value.sheet ?: return
        if (sheet.working) return
        perform(sheet, EntityAction.SKIP) { today, _ -> catchUp.skip(sheet.ruleId, sheet.dueDate, today) }
    }

    /** The screen showed the failure message. */
    fun failureShown() = mutableState.update { it.copy(failedAction = null) }

    private suspend fun refresh() {
        val now = clock()
        val today = LocalDate.now(now)
        val read =
            runner.inTransaction {
                val lists = overview.lists(today)
                val expense = categories.lists(CategoryKind.EXPENSE)
                val income = categories.lists(CategoryKind.INCOME)
                lists to (expense.active + expense.archived + income.active + income.archived)
            }
        mutableState.update {
            it.copy(
                loaded = true,
                today = today,
                lists = read.first,
                categories = read.second.associateBy { category -> category.meta.id },
            )
        }
    }

    private fun perform(
        sheet: ConfirmSheetState,
        action: EntityAction,
        write: suspend (today: LocalDate, zone: ZoneId) -> Unit,
    ) {
        mutableState.setSheet { it.copy(working = true) }
        viewModelScope.launch {
            serial.withLock {
                val now = clock()
                val today = LocalDate.now(now)
                val verdict =
                    try {
                        write(today, now.zone)
                        Verdict.Done
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: LedgerError) {
                        verdictOf(error, overview, sheet.ruleId, today)
                    } catch (_: Exception) {
                        // Deliberately broad: whatever went wrong, the user can retry, and the write is one
                        // transaction so nothing partial exists. The exception is dropped on purpose: logs and
                        // screens must not carry its text (SEC-5).
                        Verdict.Failed
                    }
                when (verdict) {
                    Verdict.Done, Verdict.Stale -> {
                        mutableState.update { it.copy(sheet = null) }
                        refresh()
                    }
                    is Verdict.Blocked -> mutableState.setSheet { it.copy(reasons = verdict.reasons, working = false) }
                    Verdict.Failed -> {
                        SafeLog.event(LogEvent.EntityActionFailed(EntityKind.RECURRING_RULE, action))
                        mutableState.update { it.copy(sheet = it.sheet?.copy(working = false), failedAction = action) }
                    }
                }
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
                initializer {
                    RecurringViewModel(
                        services.recurringOverview,
                        services.recurringCatchUp,
                        services.categories,
                        services.runner,
                        clock,
                    )
                }
            }
    }
}

/** Applies [edit] to the open sheet, unless there is none or a confirm or skip is in flight. */
private fun MutableStateFlow<RecurringUiState>.editSheet(edit: (ConfirmSheetState) -> ConfirmSheetState) =
    update { state -> state.sheet?.takeUnless { it.working }?.let { state.copy(sheet = edit(it)) } ?: state }

/** Applies [edit] to the open sheet, if there is one, whatever it is doing. */
private fun MutableStateFlow<RecurringUiState>.setSheet(edit: (ConfirmSheetState) -> ConfirmSheetState) =
    update { state -> state.sheet?.let { state.copy(sheet = edit(it)) } ?: state }
