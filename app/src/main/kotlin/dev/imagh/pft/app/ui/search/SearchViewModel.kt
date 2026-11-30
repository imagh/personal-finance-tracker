package dev.imagh.pft.app.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.ui.transactions.DayEntries
import dev.imagh.pft.app.ui.transactions.NameLookups
import dev.imagh.pft.app.ui.transactions.TransactionUndo
import dev.imagh.pft.app.ui.transactions.UndoNotice
import dev.imagh.pft.app.ui.transactions.groupedByDay
import dev.imagh.pft.ledger.query.TransactionFilter
import dev.imagh.pft.ledger.query.TransactionQueries
import dev.imagh.pft.ledger.validation.LedgerLimits
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate

/**
 * Everything the search screen shows.
 *
 * @property today the current day in the clock's zone, for "Today" and "Yesterday".
 * @property query the text in the field, exactly as typed except that it is cut to
 *   [LedgerLimits.MAX_SEARCH_TEXT_LENGTH] characters.
 * @property days the matches grouped by day, newest day first (core's order); empty for an empty query, while the
 *   first search of a query is still to run, and for no matches.
 * @property searched true once a search for a non-empty query has been read, so "No matches" never shows for text
 *   that has not been searched (an empty query, or one still waiting out the typing delay).
 * @property truncated true when more than [LedgerLimits.MAX_SEARCH_RESULTS] entries match and [days] holds the first
 *   of them.
 * @property names the account, category and tag names the rows use.
 * @property notice why the last Undo did not bring a deleted transaction back, until the screen has shown it.
 */
internal data class SearchUiState(
    val today: LocalDate,
    val query: String = "",
    val days: List<DayEntries> = emptyList(),
    val searched: Boolean = false,
    val truncated: Boolean = false,
    val names: NameLookups = NameLookups(emptyMap(), emptyMap(), emptyMap()),
    val notice: UndoNotice? = null,
)

/**
 * The search screen's state (slice C D5, D6, D7): the text the person typed and the entries it finds, across every
 * month. It reads through core only (`TransactionQueries.search`, the lists of the account, category and tag services
 * for names).
 *
 * - **Untrusted text.** The typed text is the one untrusted input. It is cut to
 *   [LedgerLimits.MAX_SEARCH_TEXT_LENGTH] characters (core's own bound, which `TransactionFilter` would refuse above),
 *   handed to core as `TransactionFilter.text` and **nothing else is done to it here**: core's `SearchText` turns it
 *   into quoted words and the data layer binds them as parameters, so no search syntax in it has any effect.
 *   A query with no word in it (punctuation) is searched and finds nothing, never everything.
 * - **Empty shows nothing.** A blank query is not searched: it shows no rows and no message, and a pending search is
 *   cancelled, so clearing the field never leaves older results behind.
 * - **Typing delay.** A non-blank query is searched [DEBOUNCE_MILLIS] ms after the **last** keystroke; each keystroke
 *   cancels the wait (and a read still running) and starts a new one. Results from an older text are never shown for
 *   a newer one: a cancelled read publishes nothing.
 * - **Read on resume.** The screen resumes after the detail or its edit form; [onResume] reads the same query again
 *   at once, so an edit or delete made there shows.
 * - **Undo (C5a).** A delete made on the detail is offered for Undo here; [restore] brings it back through
 *   [TransactionUndo] (a refusal or failure becomes [SearchUiState.notice]) and searches again.
 * - **Not logged.** Neither the text nor what it found is logged or shown in an error. A read that throws is not
 *   caught (like the Transactions tab): it fails loudly rather than show made-up results.
 *
 * @param queries core's reads; `search` is the only one used.
 * @param names reads the names a row draws (`NameLookups.read` over the three services).
 * @param undo restores a deleted transaction.
 * @param clock gives the clock for each read: its instant is "now" and its zone is the user's.
 */
internal class SearchViewModel(
    private val queries: TransactionQueries,
    private val names: suspend () -> NameLookups,
    private val undo: TransactionUndo,
    private val clock: () -> Clock,
) : ViewModel() {
    private val mutableState = MutableStateFlow(SearchUiState(LocalDate.now(clock())))

    /** The screen's state. */
    val state: StateFlow<SearchUiState> = mutableState.asStateFlow()

    /** The wait or read for the current text, cancelled by the next keystroke. Main thread only. */
    private var pending: Job? = null

    /**
     * The field now holds [text] (untrusted). It is kept cut to [LedgerLimits.MAX_SEARCH_TEXT_LENGTH] characters; a
     * blank text clears the results at once and cancels any search that was waiting, any other text is searched
     * after [DEBOUNCE_MILLIS] ms of quiet.
     */
    fun onQueryChange(text: String) {
        val query = text.take(LedgerLimits.MAX_SEARCH_TEXT_LENGTH)
        pending?.cancel()
        if (query.isBlank()) {
            pending = null
            mutableState.update { it.copy(query = query, days = emptyList(), searched = false, truncated = false) }
        } else {
            mutableState.update { it.copy(query = query) }
            search(DEBOUNCE_MILLIS)
        }
    }

    /** The screen resumed: searches the current text again at once (nothing for a blank one). */
    fun onResume() {
        if (mutableState.value.query.isNotBlank()) search(0)
    }

    /**
     * Brings the deleted transaction [id] back (the Undo the detail's delete offered) and searches again. [id] is
     * untrusted text. If core refuses or the write fails, [SearchUiState.notice] says so; nothing else changes.
     */
    fun restore(id: String) {
        viewModelScope.launch {
            val notice = undo.restore(id)
            mutableState.update { it.copy(notice = notice) }
            onResume()
        }
    }

    /** The screen showed the notice. */
    fun noticeShown() = mutableState.update { it.copy(notice = null) }

    /** Waits [waitMillis], then reads the current text; replaces whatever was pending. */
    private fun search(waitMillis: Long) {
        pending?.cancel()
        pending =
            viewModelScope.launch {
                if (waitMillis > 0) delay(waitMillis)
                val query = mutableState.value.query
                val now = clock()
                val page = queries.search(TransactionFilter(text = query), now.zone)
                val rowNames = names()
                mutableState.update {
                    it.copy(
                        today = LocalDate.now(now),
                        days = page.entries.groupedByDay(now.zone),
                        searched = true,
                        truncated = page.truncated,
                        names = rowNames,
                    )
                }
            }
    }

    companion object {
        /** How long the text must be left alone before it is searched. */
        const val DEBOUNCE_MILLIS = 300L

        /** A factory that builds the ViewModel over [services] and [clock] (there is no DI framework). */
        fun factory(
            services: AppServices,
            clock: () -> Clock,
        ): ViewModelProvider.Factory =
            viewModelFactory {
                initializer {
                    SearchViewModel(
                        services.transactionQueries,
                        { NameLookups.read(services.accounts, services.categories, services.tags) },
                        TransactionUndo(services.transactions),
                        clock,
                    )
                }
            }
    }
}
