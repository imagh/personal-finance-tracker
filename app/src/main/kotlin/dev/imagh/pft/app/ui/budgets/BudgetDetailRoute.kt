package dev.imagh.pft.app.ui.budgets

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
import dev.imagh.pft.app.ui.common.failureRes
import dev.imagh.pft.app.ui.transactions.DeletedTransactionUndo
import dev.imagh.pft.app.ui.transactions.Returned
import dev.imagh.pft.budget.BudgetSettingKeys
import java.time.Clock

/**
 * The budget detail wired to its [BudgetDetailViewModel]: the only place that touches the ViewModel.
 *
 * - **Reload on resume.** `LifecycleResumeEffect` asks the ViewModel to read again whenever the screen resumes (it
 *   skips the first, which the read on creation covers), which is how an edit made in the form, or a transaction
 *   changed from its detail, shows on return.
 * - **Undo.** A transaction deleted from its detail returns here with its id in [returned]; the screen offers "Undo"
 *   ([DeletedTransactionUndo]), and Undo restores it through the ViewModel. The id is untrusted text and is never
 *   logged. A transaction that no longer exists shows "That transaction no longer exists".
 * - **Messages** are fixed texts on the scaffold's snackbar host: a failed action ("Couldn't ... Try again.") and a
 *   refused seventh pin ("Up to 6 budgets on Home").
 * - **Leaving.** A budget that does not exist, or one that was just archived, returns to the list.
 *
 * @param services the open object graph the ViewModel is built over.
 * @param clock gives the clock for each read.
 * @param navigation where the screen goes.
 * @param returned what the transaction detail left for this screen: a not-found message and a delete to offer Undo for.
 */
@Composable
internal fun BudgetDetailRoute(
    services: AppServices,
    clock: () -> Clock,
    navigation: BudgetDetailNavigation,
    returned: Returned,
    modifier: Modifier = Modifier,
) {
    val factory = remember(services) { BudgetDetailViewModel.factory(services, clock) }
    val viewModel: BudgetDetailViewModel = viewModel(factory = factory)
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbars = remember { SnackbarHostState() }
    val latest by rememberUpdatedState(navigation)

    LifecycleResumeEffect(viewModel) {
        viewModel.onResume()
        onPauseOrDispose {}
    }
    LaunchedEffect(state.notFound) { if (state.notFound) latest.onNotFound() }
    LaunchedEffect(state.left) { if (state.left) latest.onArchived() }

    DetailMessages(state, viewModel, returned, snackbars)

    val id =
        state.detail
            ?.budget
            ?.meta
            ?.id
            ?.value
    val actions =
        remember(viewModel, id) {
            BudgetDetailActions(
                onBack = { latest.onBack() },
                onStep = viewModel::show,
                onArchive = viewModel::archive,
                onUnarchive = viewModel::unarchive,
                onShowOnHome = viewModel::setShownOnHome,
                onEdit = id?.let { budgetId -> { latest.onEdit(budgetId) } },
                onOpenTransaction = { latest.onOpenTransaction(it) },
            )
        }
    Box(modifier.fillMaxSize()) { BudgetDetailScreen(state, actions, snackbars) }
}

/**
 * The fixed messages and the Undo on the detail's snackbar host: a failed action, a refused seventh pin, a transaction
 * that no longer exists and the Undo of a transaction deleted from its detail. Each is shown once and then cleared.
 */
@Composable
private fun DetailMessages(
    state: BudgetDetailUiState,
    viewModel: BudgetDetailViewModel,
    returned: Returned,
    snackbars: SnackbarHostState,
) {
    val failed = state.failedAction
    val failureText = failed?.let { stringResource(it.failureRes()) }
    LaunchedEffect(failed) {
        if (failureText != null) {
            snackbars.showSnackbar(failureText)
            viewModel.failureShown()
        }
    }
    val refusedText = stringResource(R.string.budget_detail_home_full, BudgetSettingKeys.MAX_HOME_BUDGETS)
    LaunchedEffect(state.pinRefused) {
        if (state.pinRefused) {
            snackbars.showSnackbar(refusedText)
            viewModel.failureShown()
        }
    }
    val goneText = stringResource(R.string.transactions_not_found)
    LaunchedEffect(returned.notFound) {
        if (returned.notFound) {
            snackbars.showSnackbar(goneText)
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
}
