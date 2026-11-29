package dev.imagh.pft.app.ui.search

import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.imagh.pft.R
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.ui.transactions.DeletedTransactionUndo
import dev.imagh.pft.app.ui.transactions.Returned
import dev.imagh.pft.ledger.query.LedgerEntry
import java.time.Clock

/**
 * The search wired to its [SearchViewModel]: the only place that touches the ViewModel. `LifecycleResumeEffect` reads
 * the current query again whenever the screen resumes (back from the detail or its form), so an edit or delete made
 * there shows; the first resume after creation has no text and so reads nothing.
 *
 * - **Not found.** When the detail was opened for a transaction that no longer exists, the caller sets
 *   [Returned.notFound] and this shows "That transaction no longer exists", then calls [Returned.onNotFoundShown].
 * - **Undo (C5a).** When the detail deleted a transaction the caller sets [Returned.deleted] to its id and this offers
 *   Undo ([DeletedTransactionUndo]); Undo restores it through the ViewModel and the results are read again.
 *
 * @param services the open object graph the ViewModel is built over.
 * @param clock gives the clock for each read ("now" and the user's zone).
 * @param navigation where Back and a row tap go.
 * @param returned what the detail left for this screen: a not-found message and a delete to offer Undo for.
 */
@Composable
internal fun SearchRoute(
    services: AppServices,
    clock: () -> Clock,
    navigation: SearchNavigation,
    returned: Returned,
    modifier: Modifier = Modifier,
) {
    val factory = remember(services) { SearchViewModel.factory(services, clock) }
    val viewModel: SearchViewModel = viewModel(factory = factory)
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
    val open = remember { { entry: LedgerEntry -> latest.onOpen(entry) } }
    SearchScreen(
        state,
        viewModel::onQueryChange,
        onBack = { latest.onBack() },
        modifier = modifier,
        onOpen = open,
        snackbarHost = { SnackbarHost(snackbars) },
    )
}
