package dev.imagh.pft.app.ui.transactions

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.imagh.pft.R
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.ui.common.CollapsingHeaderScaffold
import dev.imagh.pft.app.ui.common.DayGroup
import dev.imagh.pft.app.ui.common.EmptyState
import dev.imagh.pft.app.ui.common.GroupedSection
import dev.imagh.pft.app.ui.common.HeaderIconButton
import dev.imagh.pft.app.ui.common.HeaderPeriod
import dev.imagh.pft.app.ui.common.HeaderStyle
import dev.imagh.pft.app.ui.common.LocalTabBarClearance
import dev.imagh.pft.app.ui.common.RowAction
import dev.imagh.pft.app.ui.common.TransactionRow
import dev.imagh.pft.app.ui.common.periodSwipe
import dev.imagh.pft.app.ui.nav.SharedElements
import dev.imagh.pft.app.ui.nav.sharedContainer
import dev.imagh.pft.app.ui.theme.PftSymbol
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.animatedItem
import dev.imagh.pft.ledger.query.LedgerEntry
import dev.imagh.pft.ledger.query.TransactionSort
import java.time.Clock
import java.time.YearMonth

/**
 * The Transactions tab's root (slice C C4a), drawn from [state] alone: a `Standard` "Transactions" header
 * over a month strip, the totals banner for the selected month, and one [DayGroup] per day with entries,
 * newest day first, each with its net total. A month with no entries says so under the banner.
 *
 * - **Loading.** Until [TransactionsUiState.loaded] only the strip shows, so neither the previous month's
 *   rows and totals nor the empty message appear under the new month.
 * - **Swipe.** A sideways swipe anywhere on the list steps the month (toward the end of the line: the
 *   previous one), the same gesture as the dashboard header; the strip scrolls on its own drag.
 * - **Rows and add.** With [onOpen] a row is a button that opens that entry's detail (C5a); with [add] the "+"
 *   floating button opens a new transaction. Either left null draws nothing for it, because a control with
 *   nowhere to go is never drawn.
 * - **Search (C5b).** With [onSearch] a Search icon button sits at the header's end (a header action: icon only,
 *   labelled for TalkBack); left null the header has no actions, because a control with nowhere to go is never drawn.
 * - **Filters (C5c).** With [filters] the overflow menu opens the filters sheet ([FilterSheet]); while a filter is
 *   active one chip per filter shows under the strip ([ActiveFilterChips]), the banner and day totals are the filtered
 *   ones (the ViewModel reads them so), and an empty month says "No transactions match these filters".
 * - **Motion (C6).** The "+" is the shared element the new-transaction form grows from ([SharedElements.ADD]), a
 *   row is the one its detail grows from (its [TransactionRowModel.sharedKey]), and a day (or the flat list) fades
 *   and slides when it is inserted, removed or moved by an insert or removal above it; none of it with reduced
 *   motion on.
 * - **Tab bar.** `LocalTabBarClearance` lifts the add button and adds the bar's height below the last row (and
 *   room for the button), so neither the bar nor the button covers a row.
 *
 * @param state what to show.
 * @param onSelectMonth called with the month the strip's user tapped.
 * @param onPreviousMonth called for a swipe toward the end of the line.
 * @param onNextMonth called for a swipe toward the start of the line.
 * @param add the add action (its label is the spoken label of the "+"), or null for no button.
 * @param onOpen called with the entry whose row was tapped, or null for rows that are not tappable.
 * @param onSearch called for the header's Search button (C5b), or null for no button.
 * @param filters what the filter controls call (C5c), or null for none: with it the header has a "More options" button
 *   whose menu holds "Filters", the sheet it opens, and the chips row under the strip;
 *   left null none of them is drawn, because a control with nowhere to go is never drawn.
 * @param onSort called with the sheet's draft when Apply is tapped (C5d), or null for no Sort: with it the overflow
 *   menu holds "Sort" and opens [SortSheet] on [TransactionsUiState.sort]. A sort other than by payment date draws
 *   [TransactionsUiState.flat], one list with no day headers.
 * @param snackbarHost the host the route shows its messages on.
 */
@Composable
internal fun TransactionsScreen(
    state: TransactionsUiState,
    onSelectMonth: (YearMonth) -> Unit,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    modifier: Modifier = Modifier,
    add: RowAction? = null,
    onOpen: ((LedgerEntry) -> Unit)? = null,
    onSearch: (() -> Unit)? = null,
    filters: FilterActions? = null,
    onSort: ((TransactionSort) -> Unit)? = null,
    snackbarHost: @Composable () -> Unit = {},
) {
    val spacing = PftTheme.spacing
    val barClearance = LocalTabBarClearance.current
    val texts = rowTexts()
    val months = remember(state.span) { monthsIn(state.span) }
    val swipe = remember(onPreviousMonth, onNextMonth) { HeaderPeriod(onPreviousMonth, onNextMonth) }
    var sheetOpen by rememberSaveable { mutableStateOf(false) }
    var sortOpen by rememberSaveable { mutableStateOf(false) }
    Box {
        CollapsingHeaderScaffold(
            title = stringResource(R.string.transactions_title),
            modifier = modifier.periodSwipe(swipe),
            style = HeaderStyle.Standard,
            actions = {
                HeaderActions(onSearch, filters, onSort != null, { sheetOpen = true }) { sortOpen = true }
            },
            floatingActionButton = {
                if (add != null) {
                    FloatingActionButton(
                        onClick = add.onClick,
                        modifier = Modifier.padding(bottom = barClearance).sharedContainer(SharedElements.ADD),
                    ) {
                        Icon(painterResource(PftSymbol.ADD.res), contentDescription = add.label)
                    }
                }
            },
            snackbarHost = snackbarHost,
        ) {
            item(key = STRIP_KEY) { MonthStrip(months, state.month, onSelectMonth) }
            if (filters != null && state.filter.isActive) item(key = CHIPS_KEY) { FilterChipsRow(state, filters) }
            if (state.loaded) {
                item(key = BANNER_KEY) { TotalsBanner(state.totals, Modifier.padding(top = spacing.sm)) }
                if (state.days.isEmpty() && state.flat.isEmpty()) {
                    item(key = EMPTY_KEY) { EmptyState(stringResource(emptyText(state.filter))) }
                }
                entryRows(state, texts, onOpen)
            }
            // Room below the last row for the add button and the tab bar (zero, so no item, where neither is).
            val roomBelow = (if (add != null) spacing.huge + spacing.huge else 0.dp) + barClearance
            if (roomBelow > 0.dp) item(key = CLEARANCE_KEY) { Spacer(Modifier.height(roomBelow)) }
        }
        if (filters != null && sheetOpen) {
            FilterSheet(
                initial = state.filter,
                options = state.options,
                amountCeilingRupees = state.amountCeilingRupees,
                onApply = filters.onApply,
                onDismiss = { sheetOpen = false },
            )
        }
        if (onSort != null && sortOpen) {
            SortSheet(initial = state.sort, onApply = onSort, onDismiss = { sortOpen = false })
        }
    }
}

/**
 * The month's rows: one [DayGroup] per day under a date sort, or one flat list with no day headers under any other (a
 * day heading over a list ordered by amount or title would mean nothing and the rows would not fall under it).
 */
private fun LazyListScope.entryRows(
    state: TransactionsUiState,
    texts: RowTexts,
    onOpen: ((LedgerEntry) -> Unit)?,
) {
    fun rowsOf(entries: List<LedgerEntry>) =
        entries.map { entry ->
            TransactionRowMapper.toModel(entry, state.names, texts, onClick = onOpen?.let { { it(entry) } })
        }
    items(state.days, key = { it.day.toString() }) { day ->
        val rows = remember(day, state.names, texts, onOpen) { rowsOf(day.entries) }
        DayGroup(day.day, state.today, rows, animatedItem(), total = day.net)
    }
    if (state.flat.isNotEmpty()) {
        item(key = FLAT_KEY) {
            val rows = remember(state.flat, state.names, texts, onOpen) { rowsOf(state.flat) }
            GroupedSection(animatedItem().padding(top = PftTheme.spacing.md)) {
                rows.forEach { model -> row { TransactionRow(model) } }
            }
        }
    }
}

/** What an empty month says: that nothing matches while a filter is on, that it has no entries otherwise. */
private fun emptyText(filter: FilterState): Int =
    if (filter.isActive) R.string.transactions_empty_filtered else R.string.transactions_empty

/**
 * The header's actions: Search (C5b) and the overflow menu with Filters (C5c) and Sort (C5d), each only with somewhere
 * to go; the overflow button shows only when one of its items does.
 */
@Composable
private fun RowScope.HeaderActions(
    onSearch: (() -> Unit)?,
    filters: FilterActions?,
    canSort: Boolean,
    onOpenFilters: () -> Unit,
    onOpenSort: () -> Unit,
) {
    if (onSearch == null && filters == null && !canSort) return
    Spacer(Modifier.weight(1f))
    if (onSearch != null) HeaderIconButton(PftSymbol.SEARCH, stringResource(R.string.transactions_search), onSearch)
    if (filters != null || canSort) {
        var menuOpen by rememberSaveable { mutableStateOf(false) }
        Box {
            HeaderIconButton(
                PftSymbol.OVERFLOW,
                stringResource(R.string.transactions_more_options),
                onClick = { menuOpen = true },
            )
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                if (filters != null) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.filter_menu_filters)) },
                        onClick = {
                            menuOpen = false
                            onOpenFilters()
                        },
                    )
                }
                if (canSort) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.sort_menu_sort)) },
                        onClick = {
                            menuOpen = false
                            onOpenSort()
                        },
                    )
                }
            }
        }
    }
}

/** The chips row for the active filter: names come from the names the rows use and the people the sheet offers. */
@Composable
private fun FilterChipsRow(
    state: TransactionsUiState,
    filters: FilterActions,
) {
    val texts = filterTexts()
    val chips =
        remember(state.filter, state.names, state.options, texts) {
            val names =
                FilterNames(
                    categories = state.names.categories.mapValues { it.value.name },
                    accounts = state.names.accounts,
                    people = state.options.people.associate { it.id to it.displayName },
                )
            state.filter.chips(names, texts)
        }
    ActiveFilterChips(chips, filters.onRemove, filters.onClear)
}

/**
 * What the filter controls call (slice C C5c).
 *
 * @property onApply the sheet's Apply, with its draft.
 * @property onRemove a chip's X, with the filter it stands for.
 * @property onClear the chips row's all-clear X.
 */
internal class FilterActions(
    val onApply: (FilterState) -> Unit,
    val onRemove: (FilterKey) -> Unit,
    val onClear: () -> Unit,
)

private const val STRIP_KEY = "transactions-strip"
private const val BANNER_KEY = "transactions-banner"
private const val CHIPS_KEY = "transactions-filter-chips"
private const val FLAT_KEY = "transactions-flat"
private const val EMPTY_KEY = "transactions-empty"
private const val CLEARANCE_KEY = "transactions-clearance"

/**
 * Where the Transactions tab can go.
 *
 * @property onAdd opens a new transaction.
 * @property onOpen opens the detail of a tapped entry.
 * @property onSearch opens the search.
 */
internal class TransactionsNavigation(
    val onAdd: () -> Unit,
    val onOpen: (LedgerEntry) -> Unit,
    val onSearch: () -> Unit,
)

/**
 * The Transactions tab wired to its [TransactionsViewModel]: the only place that touches the ViewModel.
 * `LifecycleResumeEffect` reads the month again whenever the screen resumes (the same on-demand read as the
 * lists in slice B), which is how an entry written on another screen shows on return; the first resume after the
 * ViewModel is created is covered by its creation read ([TransactionsViewModel.onResume]).
 *
 * - **Add, open and search.** The "+" calls [TransactionsNavigation.onAdd]; a row tap calls
 *   [TransactionsNavigation.onOpen] with its entry; the header's Search calls [TransactionsNavigation.onSearch].
 * - **Not found.** When the detail was opened for a transaction that no longer exists, the caller sets
 *   [Returned.notFound] and this shows "That transaction no longer exists", then calls [Returned.onNotFoundShown].
 * - **Undo (C5a).** When the detail deleted a transaction the caller sets [Returned.deleted] to its id and this
 *   offers Undo ([DeletedTransactionUndo]); Undo restores it through the ViewModel and the list reads again.
 *
 * @param services the open object graph the ViewModel is built over.
 * @param clock gives the clock for each read ("now" and the user's zone).
 * @param navigation where the "+" and a row tap go.
 * @param returned what the detail left for this screen: a not-found message and a delete to offer Undo for.
 */
@Composable
internal fun TransactionsRoute(
    services: AppServices,
    clock: () -> Clock,
    navigation: TransactionsNavigation,
    returned: Returned,
    modifier: Modifier = Modifier,
) {
    val factory = remember(services) { TransactionsViewModel.factory(services, clock) }
    val viewModel: TransactionsViewModel = viewModel(factory = factory)
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbars = remember { SnackbarHostState() }
    LifecycleResumeEffect(viewModel) {
        viewModel.onResume()
        onPauseOrDispose {}
    }
    val notFoundText = stringResource(R.string.transactions_not_found)
    LaunchedEffect(returned.notFound) {
        if (returned.notFound) {
            snackbars.showSnackbar(notFoundText)
            returned.onNotFoundShown()
        }
    }
    DeletedTransactionUndo(
        returned = returned,
        notice = state.notice,
        host = snackbars,
        onUndo = viewModel::restore,
        onNoticeShown = viewModel::noticeShown,
    )
    val latest by rememberUpdatedState(navigation)
    val add = RowAction(stringResource(R.string.transactions_add)) { latest.onAdd() }
    val open = remember { { entry: LedgerEntry -> latest.onOpen(entry) } }
    val filters =
        remember(viewModel) {
            FilterActions(
                onApply = viewModel::applyFilter,
                onRemove = { key ->
                    viewModel.applyFilter(
                        viewModel.state.value.filter
                            .without(key),
                    )
                },
                onClear = { viewModel.applyFilter(FilterState()) },
            )
        }
    TransactionsScreen(
        state,
        viewModel::selectMonth,
        viewModel::previousMonth,
        viewModel::nextMonth,
        modifier,
        add = add,
        onOpen = open,
        onSearch = { latest.onSearch() },
        filters = filters,
        onSort = viewModel::applySort,
        snackbarHost = { SnackbarHost(snackbars) },
    )
}
