package dev.imagh.pft.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.ui.transactions.DayEntries
import dev.imagh.pft.app.ui.transactions.NameLookups
import dev.imagh.pft.app.ui.transactions.groupedByDay
import dev.imagh.pft.ledger.identity.IdentityService
import dev.imagh.pft.ledger.query.LedgerEntry
import dev.imagh.pft.ledger.query.Totals
import dev.imagh.pft.ledger.query.TransactionQueries
import dev.imagh.pft.ledger.tx.TransactionRunner
import dev.imagh.pft.money.Paise
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.LocalDate
import java.time.YearMonth

/**
 * Everything Home shows. Nothing is drawn until [loaded]: one read fills every field (the greeting and the
 * name, the month's totals and the recent entries), so the screen never flashes a greeting with no card, an
 * empty list before its rows, or a "₹0.00" for a month that has spend.
 *
 * @property loaded false until the first read has finished.
 * @property userName the household member's name, once [loaded]. The phone's name is not here: it is the More
 *   tab's attribution line (plan D8).
 * @property greeting the part of the day the clock was in at the read.
 * @property month this month in the clock's zone (the card's title, and what "See all" opens).
 * @property today the current day in the clock's zone, for "Today" and "Yesterday".
 * @property totals this month's expense and income (core's `Totals`; transfers are in neither).
 * @property recent the newest entries in any month grouped by day, newest first. A day's `net` is not shown
 *   (Home's day headers have no totals; CR D6) and may cover only part of the day.
 * @property names the account, category and tag names the rows use.
 */
internal data class HomeUiState(
    val loaded: Boolean = false,
    val userName: String = "",
    val greeting: Greeting = Greeting.MORNING,
    val month: YearMonth = YearMonth.from(NO_DAY),
    val today: LocalDate = NO_DAY,
    val totals: Totals = Totals(Paise.ZERO, Paise.ZERO),
    val recent: List<DayEntries> = emptyList(),
    val names: NameLookups = NameLookups(emptyMap(), emptyMap(), emptyMap()),
)

/** The day an unloaded state stands on; nothing draws it. */
private val NO_DAY: LocalDate = LocalDate.ofEpochDay(0)

/** How many of the newest entries Home's recent list shows (plan C4d). */
private const val RECENT_COUNT = 5

/**
 * Home's data (plan C4d, CR D9): who is using the phone ([IdentityService.requireIdentity]), this month's totals
 * and the newest five entries of any month. It reads through core only: the totals are the month page's
 * [Totals] (no arithmetic here), the entries are `TransactionQueries.recent` and the names come from the
 * account, category and tag lists. Home is only reachable once an identity exists, so a missing identity is a
 * bug, not a user state: it is not caught (the same fail-closed stance as `MoreViewModel`), and neither is a
 * read that throws (a stored row core refuses): it fails loudly rather than show made-up money.
 *
 * - **One read fills everything.** [HomeUiState.loaded] turns true only when the identity, the totals, the
 *   entries and the names have all been read, in one state update, so nothing flashes. The reads run inside one
 *   [TransactionRunner.inTransaction], so they see one snapshot (the totals and the entries agree) and the read is
 *   one hop to the database, not a chain of them: a database closed meanwhile (a test's teardown) cannot catch it
 *   between two queries.
 * - **Read on demand (D2).** It reads on construction and when the screen resumes ([onResume] skips only the
 *   first resume after construction, which the read made on construction already covers: a second read at
 *   start queued behind it and, in tests, outlived the database). Reads run one after another (a [Mutex]).
 * - **Zone and "now".** [clock] is asked for **once per read, before anything else**, so a device zone change or
 *   a rollover past midnight shows on the next read. Its zone chooses this month, the day and the greeting.
 * - **Not logged.** The name, the amounts and the names of the entries are shown, never logged.
 *
 * @param identity the stored identity (the user's name).
 * @param queries the month totals and the recent entries.
 * @param names reads the names a row draws: every account, category and tag, archived ones included
 *   (`NameLookups.read` over the three services; a function so the constructor stays small).
 * @param runner runs the whole read as one transaction (see above).
 * @param clock gives the clock for each read: its instant is "now" and its zone is the user's.
 */
internal class HomeViewModel(
    private val identity: IdentityService,
    private val queries: TransactionQueries,
    private val names: suspend () -> NameLookups,
    private val runner: TransactionRunner,
    private val clock: () -> Clock,
) : ViewModel() {
    private val mutableState = MutableStateFlow(HomeUiState())
    private val serial = Mutex()

    /** True until the first [onResume]: the read made on construction stands in for it. */
    private var creationReadCoversResume = true

    /** The screen's state; [HomeUiState.loaded] is false until the first read has finished. */
    val state: StateFlow<HomeUiState> = mutableState.asStateFlow()

    init {
        reload()
    }

    /** Reads again (this month's totals, the newest entries and the name). */
    fun reload() {
        viewModelScope.launch { serial.withLock { refresh() } }
    }

    /**
     * The screen resumed: reads again, **except for the first resume after creation**, which the read made on
     * construction already covers. Every later resume reads, so a Home kept across a tab switch or a form shows
     * what was written meanwhile. Main thread only.
     */
    fun onResume() {
        if (creationReadCoversResume) creationReadCoversResume = false else reload()
    }

    private suspend fun refresh() {
        val now = clock()
        val zone = now.zone
        val today = LocalDate.now(now)
        val month = YearMonth.from(today)
        val read =
            runner.inTransaction {
                HomeRead(
                    userName = identity.requireIdentity().user.displayName,
                    totals = queries.month(month, zone).totals,
                    recent = queries.recent(RECENT_COUNT),
                    names = names(),
                )
            }
        mutableState.value =
            HomeUiState(
                loaded = true,
                userName = read.userName,
                greeting = greetingAt(now),
                month = month,
                today = today,
                totals = read.totals,
                recent = read.recent.groupedByDay(zone),
                names = read.names,
            )
    }

    /** What one read brings back, before it is grouped by day in the clock's zone. */
    private class HomeRead(
        val userName: String,
        val totals: Totals,
        val recent: List<LedgerEntry>,
        val names: NameLookups,
    )

    companion object {
        /** A factory that builds the ViewModel over [services] and [clock] (there is no DI framework). */
        fun factory(
            services: AppServices,
            clock: () -> Clock,
        ): ViewModelProvider.Factory =
            viewModelFactory {
                initializer {
                    HomeViewModel(
                        services.identity,
                        services.transactionQueries,
                        { NameLookups.read(services.accounts, services.categories, services.tags) },
                        services.runner,
                        clock,
                    )
                }
            }
    }
}
