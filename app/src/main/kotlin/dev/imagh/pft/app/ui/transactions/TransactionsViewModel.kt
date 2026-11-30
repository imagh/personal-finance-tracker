package dev.imagh.pft.app.ui.transactions

import android.os.Bundle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.ledger.query.LedgerEntry
import dev.imagh.pft.ledger.query.MonthSpan
import dev.imagh.pft.ledger.query.Totals
import dev.imagh.pft.ledger.query.TransactionQueries
import dev.imagh.pft.ledger.query.TransactionSort
import dev.imagh.pft.money.Paise
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeParseException

/** The years the app reads months in: core's filter bound, so a month's epoch milliseconds cannot overflow. */
private const val MIN_YEAR = 1
private const val MAX_YEAR = 9999
private val YEARS = MIN_YEAR..MAX_YEAR

/**
 * Everything the Transactions tab shows.
 *
 * @property month the selected month.
 * @property span the months the strip lists: the span of the live entries and this month, widened to include
 *   [month] (a month past today is allowed).
 * @property today the current day in the clock's zone, for "Today" and "Yesterday".
 * @property days the month's days with entries, newest first (core's order); empty for a month with no entries.
 * @property totals the month's expense and income, for the banner; the net is derived.
 * @property names the account, category and tag names the rows use.
 * @property loaded false until [month]'s entries have been read, so neither the rows nor "No transactions"
 *   show for the wrong month.
 * @property sort the order of the month's rows; the default is the payment date, newest first.
 * @property flat the month's entries in [sort] order, **only** when [sort] is not grouped by day (then [days] is
 *   empty); empty under a date sort.
 * @property notice why the last Undo did not bring a deleted transaction back, until the screen has shown it.
 */
internal data class TransactionsUiState(
    val month: YearMonth,
    val span: MonthSpan,
    val today: LocalDate,
    val days: List<DayEntries> = emptyList(),
    val totals: Totals = Totals(Paise.ZERO, Paise.ZERO),
    val names: NameLookups = NameLookups(emptyMap(), emptyMap(), emptyMap()),
    val loaded: Boolean = false,
    val notice: UndoNotice? = null,
    val filter: FilterState = FilterState(),
    val options: FilterOptions = FilterOptions(),
    val amountCeilingRupees: Long = 100L,
    val sort: TransactionSort = TransactionSort.DEFAULT,
    val flat: List<LedgerEntry> = emptyList(),
)

/**
 * The Transactions tab's state and month selection (slice C D5, D7): which month is shown, its entries
 * grouped by day with day totals, the banner totals and the months the strip lists. It reads through
 * core only (`TransactionQueries`, and the lists of the account, category and tag services for names),
 * and derives nothing a core read already knows: the banner totals are the month page's totals, a day's
 * net is core's `Totals.of` over that day's entries.
 *
 * - **Read on demand (D2).** The tab reads on construction, after a month change, and when asked
 *   ([reload]; the screen calls [onResume], which skips only the first resume after construction), so nothing
 *   observes the database. Reads run one after another
 *   (a [Mutex]); each reads the month selected **when it runs**, so a quick second tap is never shown as
 *   the first. A read that throws (a stored row core refuses) is not caught: it fails loudly, like
 *   `AccountsViewModel`, rather than show made-up money.
 * - **Zone and "now".** [clock] is asked for on every read, so a device zone change while the app runs
 *   shows up on the next read; its zone chooses today, this month, which month an instant is in and which day.
 * - **The chosen month** lives in [savedState], so it survives rotation and a tab switch (the tab's
 *   back stack entry, and so this ViewModel, is kept). Until the user chooses one the tab shows this
 *   month, which rolls over with the calendar. A stored value that does not read as a month in years 1 to
 *   9999 is ignored (fail closed to this month).
 * - **Filter (C5c).** The chosen [FilterState] is kept in [savedState] too (a `Bundle`, read as untrusted). It
 *   survives a tab switch and month changes, is not persisted past the process and has no audit entry. [applyFilter]
 *   saves it and reads again; every read passes it to core, so the list, the banner and each day's net follow it.
 *   A category, account or person that no longer exists is dropped from it on the read.
 * - **Sort (C5d).** The chosen [TransactionSort] is kept in [savedState] beside the filter (a `Bundle` read as
 *   untrusted: an unknown key name gives the default order), is not persisted past the process and has no audit entry.
 *   [applySort] saves it and reads again, passing it to core. Only the payment-date sort ([groupsByDay]) groups by day
 *   ([TransactionsUiState.days]); any other key gives one flat list ([TransactionsUiState.flat]). Sorting never changes
 *   the totals.
 * - **Undo (C5a).** The detail deletes; the Undo is offered here, and [restore] brings the transaction back through
 *   [TransactionUndo] (a refusal or failure becomes [TransactionsUiState.notice]) and reads again.
 * - **Not logged.** Nothing about the entries (names, amounts, counts) is logged or shown in an error.
 *
 * @param savedState where the chosen month is kept.
 * @param queries the month list, totals and month span.
 * @param names reads the names a row draws: every account, category and tag, archived ones included
 *   (`NameLookups.read` over the three services; a function so the constructor stays small).
 * @param undo restores a deleted transaction.
 * @param clock gives the clock for each read: its instant is "now" and its zone is the user's.
 */
internal class TransactionsViewModel(
    private val savedState: SavedStateHandle,
    private val queries: TransactionQueries,
    private val names: suspend () -> NameLookups,
    private val options: suspend () -> FilterOptions,
    private val undo: TransactionUndo,
    private val clock: () -> Clock,
) : ViewModel() {
    private val serial = Mutex()

    /** True until the first [onResume]: the read made on construction stands in for it. */
    private var creationReadCoversResume = true
    private val mutableState: MutableStateFlow<TransactionsUiState>

    /** The screen's state; [TransactionsUiState.loaded] is false until the selected month has been read. */
    val state: StateFlow<TransactionsUiState>

    init {
        val first = clock()
        val today = LocalDate.now(first)
        val month = chosenMonth(savedState) ?: YearMonth.from(today)
        mutableState =
            MutableStateFlow(
                TransactionsUiState(
                    month,
                    MonthSpan(month, month),
                    today,
                    filter = chosenFilter(savedState),
                    sort = chosenSort(savedState),
                ),
            )
        state = mutableState.asStateFlow()
        reload()
    }

    /** Reads the selected month again (the screen calls this when it resumes, after an edit elsewhere). */
    fun reload() {
        viewModelScope.launch { serial.withLock { refresh() } }
    }

    /**
     * The screen resumed: reads the selected month again, **except for the first resume after creation**, which the
     * read made on construction already covers (a second one would queue behind it and read the same rows). Every
     * later resume reads, so a ViewModel kept across a tab switch shows what was written meanwhile. Main thread only.
     */
    fun onResume() {
        if (creationReadCoversResume) creationReadCoversResume = false else reload()
    }

    /**
     * Brings the deleted transaction [id] back (the Undo the detail's delete offered) and reads again. [id] is
     * untrusted text. If core refuses or the write fails, [TransactionsUiState.notice] says so; nothing else changes.
     */
    fun restore(id: String) {
        viewModelScope.launch {
            serial.withLock {
                val notice = undo.restore(id)
                mutableState.update { it.copy(notice = notice) }
                refresh()
            }
        }
    }

    /**
     * Shows only what [filter] allows and keeps it as the chosen one (it survives rotation and a tab switch). The
     * filter is [FilterState.normalised] first (text cut, range ordered), because the sheet is not the only thing that
     * can hand one over. The old rows are hidden at once ([TransactionsUiState.loaded] false) and the new ones read.
     */
    fun applyFilter(filter: FilterState) {
        val safe = filter.normalised()
        savedState[KEY_FILTER] = safe.toBundle()
        mutableState.update { it.copy(filter = safe, loaded = false) }
        reload()
    }

    /**
     * Orders the month by [sort] and keeps it as the chosen one (it survives rotation and a tab switch, like the
     * filter). The old rows are hidden at once ([TransactionsUiState.loaded] false) and the new ones read.
     */
    fun applySort(sort: TransactionSort) {
        savedState[KEY_SORT] = sort.toBundle()
        mutableState.update { it.copy(sort = sort, loaded = false) }
        reload()
    }

    /** The screen showed the notice. */
    fun noticeShown() = mutableState.update { it.copy(notice = null) }

    /**
     * Shows [month] and keeps it as the chosen one. A month outside years 1 to 9999 is ignored. The old rows are
     * hidden at once ([TransactionsUiState.loaded] false) and the new ones read.
     */
    fun selectMonth(month: YearMonth) {
        if (month.year !in YEARS) return
        savedState[KEY_MONTH] = month.toString()
        mutableState.update { it.copy(month = month, span = it.span.including(month), loaded = false) }
        reload()
    }

    /** Shows the month before the selected one. */
    fun previousMonth() = selectMonth(mutableState.value.month.minusMonths(1))

    /** Shows the month after the selected one; past today is allowed (an empty month). */
    fun nextMonth() = selectMonth(mutableState.value.month.plusMonths(1))

    private suspend fun refresh() {
        val now = clock()
        val zone = now.zone
        val today = LocalDate.now(now)
        val thisMonth = YearMonth.from(today)
        val month = chosenMonth(savedState) ?: thisMonth
        val rowNames = names()
        val choices = options()
        val chosen =
            chosenFilter(savedState).keeping(
                rowNames.categories.keys,
                rowNames.accounts.keys,
                choices.people
                    .map {
                        it.id
                    }.toSet(),
            )
        // A filter on something deleted since is dropped here, so nothing stays filtered out of sight.
        if (chosen != chosenFilter(savedState)) savedState[KEY_FILTER] = chosen.toBundle()
        val filter = chosen.toFilter()
        val sort = chosenSort(savedState)
        val page = queries.month(month, zone, filter, sort)
        // The slider's range is the whole month's, not the filtered one's, so it does not shrink under the user.
        val whole = if (chosen.isActive) queries.month(month, zone).entries else page.entries
        val span = MonthSpan.strip(queries.entryMonthSpan(zone), thisMonth).including(month)
        val scope = filter.categoryScope(rowNames.categories.values.toList())
        mutableState.update {
            TransactionsUiState(
                month = month,
                span = span,
                today = today,
                days = if (sort.groupsByDay) page.entries.groupedByDay(zone, filter, scope) else emptyList(),
                flat = if (sort.groupsByDay) emptyList() else page.entries,
                sort = sort,
                totals = page.totals,
                names = rowNames,
                loaded = true,
                notice = it.notice,
                filter = chosen,
                options = choices,
                amountCeilingRupees = amountCeilingRupees(whole),
            )
        }
    }

    companion object {
        /** The saved-state key of the chosen month, as ISO text (`2026-11`). */
        const val KEY_MONTH = "month"

        /** The saved-state key of the chosen filter (a bundle, [FilterState.toBundle]). */
        const val KEY_FILTER = "filter"

        /** The saved-state key of the chosen sort (a bundle, [TransactionSort.toBundle]). */
        const val KEY_SORT = "sort"

        /** A factory that builds the ViewModel over [services] and [clock] (there is no DI framework). */
        fun factory(
            services: AppServices,
            clock: () -> Clock,
        ): ViewModelProvider.Factory =
            viewModelFactory {
                initializer {
                    TransactionsViewModel(
                        createSavedStateHandle(),
                        services.transactionQueries,
                        { NameLookups.read(services.accounts, services.categories, services.tags) },
                        { FilterOptions.read(services.accounts, services.categories, services.identity) },
                        TransactionUndo(services.transactions),
                        clock,
                    )
                }
            }
    }
}

/** The month the user chose in [savedState], or null when none was chosen or what is stored is not a month. */
private fun chosenMonth(savedState: SavedStateHandle): YearMonth? {
    val stored = savedState.get<Any?>(TransactionsViewModel.KEY_MONTH) as? String
    val month =
        stored?.let {
            try {
                YearMonth.parse(it)
            } catch (_: DateTimeParseException) {
                // Stored text is untrusted like any input: not a month means this month, never a crash.
                null
            }
        }
    return month?.takeIf { it.year in YEARS }
}

/** The filter chosen in [savedState], or none when nothing is stored or what is stored is not one (untrusted). */
private fun chosenFilter(savedState: SavedStateHandle): FilterState =
    filterStateOf(savedState.get<Any?>(TransactionsViewModel.KEY_FILTER) as? Bundle)

/** The sort chosen in [savedState], or the default order when none or a non-sort is stored (untrusted). */
private fun chosenSort(savedState: SavedStateHandle): TransactionSort =
    sortOf(savedState.get<Any?>(TransactionsViewModel.KEY_SORT) as? Bundle)
