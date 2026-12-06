package dev.imagh.pft.app.ui.budgets

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.log.EntityAction
import dev.imagh.pft.app.log.EntityKind
import dev.imagh.pft.app.log.LogEvent
import dev.imagh.pft.app.log.SafeLog
import dev.imagh.pft.app.ui.nav.Routes
import dev.imagh.pft.app.ui.transactions.NameLookups
import dev.imagh.pft.app.ui.transactions.TransactionUndo
import dev.imagh.pft.app.ui.transactions.groupedByDay
import dev.imagh.pft.budget.Budget
import dev.imagh.pft.budget.BudgetLimits
import dev.imagh.pft.budget.BudgetSettingKeys
import dev.imagh.pft.budget.period.BudgetPeriod
import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodCalculator
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.query.RecordNames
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

/** The saved-state key of the shown period's start (ISO text). Untrusted when read back. */
internal const val PERIOD_KEY = "period"

/**
 * One budget's detail (plan BD11, BD17, D4d): the figures of one period, what counts in it, the period stepper,
 * the past periods, the Home pin and archive or unarchive.
 *
 * - **Untrusted inputs.** The budget id (a navigation argument) and the shown period (the saved state, which a
 *   restore or a deep link could have changed) are read as plain text and judged here. An id that is blank,
 *   unknown or deleted ends in [BudgetDetailUiState.notFound]. A period is shown only if it parses and is a
 *   **start of this budget's own periods** that is not in the future; anything else, and every value for a fixed
 *   range or a no-end budget (one period), shows the current period (`PeriodCalculator.shown`). Core's
 *   `BudgetProgressService.detail` refuses a period that is not the budget's own, so it is never handed one.
 * - **One read per refresh, at start and when asked.** The detail, the past periods, the names, the pin list and
 *   the history (the audit rows of the budget and its revisions) are read on construction, after every step and
 *   action, and when the screen resumes ([onResume] skips only the first resume, which the read made on
 *   construction already covers: a second read at start queued behind it, and in tests outlived the database).
 *   "Now" and the zone come from [clock], asked once per read. A read that throws (a budget with no limit for its
 *   period, which core refuses) is **not** caught: it fails loudly rather than showing a made-up zero.
 * - **One at a time.** Reads, steps and actions run one after another (a [Mutex]).
 * - **Stepping** ([show]) moves only inside the stepper's ends (`canPrevious`, `canNext`): at the first period
 *   there is nothing before, and the current period is the last. The shown start is kept in the saved state, so
 *   a recreated screen comes back to it.
 * - **Failures.** A [LedgerError] (the budget was deleted or archived from another path, or the pin list is
 *   full) is a stale screen: it is read again, and a seventh pin shows [BudgetDetailUiState.pinRefused]. Any
 *   other exception leaves the screen as it was, sets [BudgetDetailUiState.failedAction] (a fixed message, never
 *   the exception text) and logs one enum-only `entity_action_failed` event. A cancellation is rethrown.
 * - **Undo of a transaction delete.** The transaction detail deletes and returns here; [restore] brings it back
 *   through [TransactionUndo] (the id is untrusted text and is **never logged**: a refusal or failure becomes
 *   [BudgetDetailUiState.notice]) and reads again.
 *
 * @param savedState the navigation argument `id` and the saved period.
 * @param reads the services it reads and writes through.
 * @param undo restores a deleted transaction.
 * @param clock gives the clock for each read: its instant is "now" and its zone is the user's.
 */
internal class BudgetDetailViewModel(
    private val savedState: SavedStateHandle,
    private val reads: BudgetDetailReads,
    private val undo: TransactionUndo,
    private val clock: () -> Clock,
) : ViewModel() {
    private val mutableState = MutableStateFlow(BudgetDetailUiState())
    private val serial = Mutex()

    /** The budget's id, from the navigation argument: untrusted text, blank means none. */
    private val budgetId: BudgetId? =
        (savedState.get<Any>(Routes.ARG_ID) as? String)?.takeIf { it.isNotBlank() }?.let(::BudgetId)

    /** True until the first [onResume]: the read made on construction stands in for it. */
    private var creationReadCoversResume = true

    /** The screen's state; [BudgetDetailUiState.loaded] is false until the first read has finished. */
    val state: StateFlow<BudgetDetailUiState> = mutableState.asStateFlow()

    init {
        viewModelScope.launch { serial.withLock { load() } }
    }

    /**
     * The screen resumed: reads again, **except for the first resume after creation**, which the read made on
     * construction already covers. Main thread only.
     */
    fun onResume() {
        if (creationReadCoversResume) {
            creationReadCoversResume = false
        } else {
            viewModelScope.launch { serial.withLock { load() } }
        }
    }

    /**
     * Moves to another period. [PeriodStep.Previous] and [PeriodStep.Next] do nothing at the stepper's ends (and
     * for a fixed-range or no-end budget, which has one period); [PeriodStep.Open] shows the period that starts
     * on a date if it is one of the budget's, else the current one.
     */
    fun show(step: PeriodStep) {
        viewModelScope.launch {
            serial.withLock {
                val detail = mutableState.value.detail ?: return@withLock
                val schedule = detail.budget.schedule
                val shown = detail.progress.period
                val start =
                    when (step) {
                        PeriodStep.Previous ->
                            PeriodCalculator.previous(schedule, shown)?.start.takeIf { detail.canPrevious }
                        PeriodStep.Next -> PeriodCalculator.next(schedule, shown)?.start.takeIf { detail.canNext }
                        is PeriodStep.Open -> step.start.takeIf { schedule.type.repeats }
                    } ?: return@withLock
                savedState[PERIOD_KEY] = start.toString()
                load()
            }
        }
    }

    /** Archives the budget (its Home pin goes with it) and leaves the screen. */
    fun archive() = perform(EntityAction.ARCHIVE, leaves = true) { id -> reads.budgets.archive(id) }

    /** Makes the archived budget active again; the screen reads it again and stays. */
    fun unarchive() = perform(EntityAction.UNARCHIVE) { id -> reads.budgets.unarchive(id) }

    /** Shows the budget on Home ([shown] true: at the end of the pins) or removes it from there. */
    fun setShownOnHome(shown: Boolean) =
        perform(EntityAction.PIN_TO_HOME) { id -> reads.budgets.setShownOnHome(id, shown) }

    /**
     * Brings the transaction [id] back (the Undo that the transaction detail's delete offered) and reads again.
     * [id] is untrusted text. If core refuses or the write fails, [BudgetDetailUiState.notice] says so and nothing
     * else changes; the id is never logged.
     */
    fun restore(id: String) {
        viewModelScope.launch {
            serial.withLock {
                val notice = undo.restore(id)
                mutableState.update { it.copy(notice = notice) }
                load()
            }
        }
    }

    /** The screen showed the Undo notice. */
    fun noticeShown() = mutableState.update { it.copy(notice = null) }

    /** The screen showed the failure or refusal message. */
    fun failureShown() = mutableState.update { it.copy(failedAction = null, pinRefused = false) }

    private fun perform(
        action: EntityAction,
        leaves: Boolean = false,
        write: suspend (BudgetId) -> Unit,
    ) {
        val id = budgetId ?: return
        viewModelScope.launch {
            serial.withLock {
                try {
                    write(id)
                    if (leaves) {
                        mutableState.update { it.copy(left = true) }
                        return@withLock
                    }
                } catch (_: LedgerError.InvalidRange) {
                    // The only range an action has is the pin limit: a seventh pin. Say so; nothing was written.
                    mutableState.update { it.copy(pinRefused = action == EntityAction.PIN_TO_HOME) }
                } catch (_: LedgerError) {
                    // The budget is gone or changed elsewhere: the read below shows the truth.
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Deliberately broad: whatever went wrong, the user can retry, and the write is one
                    // transaction so nothing partial exists. The exception is dropped on purpose: logs and
                    // screens must not carry its text (SEC-5).
                    SafeLog.event(LogEvent.EntityActionFailed(EntityKind.BUDGET, action))
                    mutableState.update { it.copy(failedAction = action) }
                    return@withLock
                }
                load()
            }
        }
    }

    /** Reads everything for the period in the saved state (normalised) and publishes it in one update. */
    private suspend fun load() {
        val now = clock()
        val today = LocalDate.now(now)
        val withLimit = budgetId?.let { reads.budgets.get(it, today) }
        if (budgetId == null || withLimit == null) {
            mutableState.update { it.copy(loaded = true, notFound = true, detail = null) }
            return
        }
        val schedule = withLimit.budget.schedule
        val period = shownPeriod(schedule, savedState.savedPeriod(), today)
        // Only a repeating budget has a period to remember; a stale value for any other is dropped.
        if (schedule.type.repeats) {
            savedState[PERIOD_KEY] = period.start.toString()
        } else {
            savedState.remove<String>(PERIOD_KEY)
        }
        val detail =
            try {
                reads.progress.detail(budgetId, period, today, now.zone)
            } catch (_: LedgerError) {
                // Deleted between the lookup above and this read: the same answer as not found.
                mutableState.update { it.copy(loaded = true, notFound = true, detail = null) }
                return
            }
        val past = reads.progress.history(budgetId, period, BudgetLimits.HISTORY_PERIODS, now.zone)
        val names = reads.names()
        val pins = BudgetSettingKeys.parseHomeIds(reads.settings.get(BudgetSettingKeys.HOME_BUDGET_IDS))
        val pinned = budgetId in pins
        val covers = coverNames(detail.budget, names, reads.recordNames)
        val history = reads.history.read(budgetId)
        mutableState.update {
            it.copy(
                loaded = true,
                notFound = false,
                detail = detail,
                today = today,
                past = past,
                days = detail.entries.map { counted -> counted.entry }.groupedByDay(now.zone),
                counted = detail.entries.associate { counted -> counted.entry.transaction.meta.id to counted.counted },
                names = names,
                covers = covers,
                history = history,
                zone = now.zone,
                pinned = pinned,
                homeFull = !pinned && pins.size >= BudgetSettingKeys.MAX_HOME_BUDGETS,
            )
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
                    BudgetDetailViewModel(
                        createSavedStateHandle(),
                        BudgetDetailReads(
                            progress = services.budgetProgress,
                            budgets = services.budgets,
                            settings = services.settings,
                            names = { NameLookups.read(services.accounts, services.categories, services.tags) },
                            recordNames = services.recordNames,
                            history =
                                BudgetHistorySource(services.auditQueries, services.identity, services.recordNames),
                        ),
                        TransactionUndo(services.transactions),
                        clock,
                    )
                }
            }
    }
}

/** The shown period's start from the saved state: untrusted text, null unless it is an ISO date. */
private fun SavedStateHandle.savedPeriod(): LocalDate? =
    (get<Any>(PERIOD_KEY) as? String)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

/**
 * The period to show for [schedule] on [today]: the one starting on [requested] if that is a start of one of the
 * schedule's own periods and not in the future, else the current one (`PeriodCalculator.shown`). A fixed-range or
 * no-end schedule has a single period, so [requested] never matters for it. [requested] is untrusted.
 */
private fun shownPeriod(
    schedule: BudgetSchedule,
    requested: LocalDate?,
    today: LocalDate,
): BudgetPeriod {
    val current = PeriodCalculator.shown(schedule, today)
    if (!schedule.type.repeats || requested == null) return current
    val own = PeriodCalculator.containing(schedule, requested)
    return if (own != null && own.start == requested && requested <= current.start) own else current
}

/**
 * The categories (by name) then the tags (by name) that [budget]'s scope names, each with its name: a live or archived
 * one from [lookups], a deleted one from [records] (marked deleted), one with no record at all as unknown.
 */
private suspend fun coverNames(
    budget: Budget,
    lookups: NameLookups,
    records: RecordNames,
): List<ScopeName> {
    val categories =
        budget.categoryIds.map { id ->
            lookups.categories[id]?.let { ScopeName(it.name, deleted = false) }
                ?: records.category(id)?.let { ScopeName(it, deleted = true) }
                ?: ScopeName(null, deleted = false)
        }
    val tags =
        budget.tagIds.map { id ->
            lookups.tags[id]?.let { ScopeName(it, deleted = false) }
                ?: records.tag(id)?.let { ScopeName(it, deleted = true) }
                ?: ScopeName(null, deleted = false)
        }
    return categories.sortedWith(SCOPE_NAME_ORDER) + tags.sortedWith(SCOPE_NAME_ORDER)
}

/** Names ignoring case, then exactly, then live before deleted; a record with no name last. A total order. */
private val SCOPE_NAME_ORDER: Comparator<ScopeName> =
    compareBy<ScopeName> { it.name == null }
        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name.orEmpty() }
        .thenBy { it.name.orEmpty() }
        .thenBy { it.deleted }
