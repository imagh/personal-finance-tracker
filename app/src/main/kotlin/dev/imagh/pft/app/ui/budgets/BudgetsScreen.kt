package dev.imagh.pft.app.ui.budgets

import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.imagh.pft.R
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.ui.common.EntityListScreen
import dev.imagh.pft.app.ui.common.EntityRow
import dev.imagh.pft.app.ui.common.RowAction
import dev.imagh.pft.app.ui.common.UndoDeleteSnackbar
import dev.imagh.pft.app.ui.common.failureRes
import dev.imagh.pft.budget.BudgetSummary
import dev.imagh.pft.ledger.ids.BudgetId
import java.time.Clock

/**
 * The Budgets tab's root, drawn from [state] alone: the shared `EntityListScreen` over budget rows
 * ([BudgetRowMapper]). Each row is a glyph, the name (with an "Alert reached" or "Over" pill when the budget needs
 * attention), what was spent in the status tone, one supporting line, the meter and, when some spending is not yet
 * verified, its amount under the meter. Active budgets offer Archive; archived ones offer Unarchive and Delete (a
 * budget is archived before it can be deleted). A row is not tappable and there is no add button yet: the detail and
 * the form arrive with their own screens, and a control that does nothing is never drawn.
 *
 * @param state what to show; nothing is listed, and "No budgets yet" is not said, until [BudgetsUiState.loaded].
 * @param actions what each row action does.
 * @param snackbars the state behind the host this screen renders; the route shows the Undo and failure messages
 *   on it.
 */
@Composable
fun BudgetsScreen(
    state: BudgetsUiState,
    actions: BudgetsActions,
    snackbars: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    val texts = budgetTexts()
    val archive = stringResource(R.string.entity_action_archive)
    val unarchive = stringResource(R.string.entity_action_unarchive)
    val delete = stringResource(R.string.entity_action_delete)
    val today = state.today

    fun BudgetSummary.row(vararg menu: Pair<String, (BudgetId) -> Unit>): EntityRow? =
        today?.let {
            val category = BudgetRowMapper.singleCategoryId(budget)?.let(state.categories::get)
            toRow(
                today = it,
                texts = texts,
                category = category,
                onClick = null,
                actions = menu.map { (label, run) -> RowAction(label) { run(budget.meta.id) } },
            )
        }

    EntityListScreen(
        title = stringResource(R.string.budgets_title),
        active = state.active.mapNotNull { it.row(archive to actions.archive) },
        archived = state.archived.mapNotNull { it.row(unarchive to actions.unarchive, delete to actions.delete) },
        emptyMessage = stringResource(R.string.budgets_empty),
        snackbarHost = { SnackbarHost(snackbars) },
        onBack = null,
        modifier = modifier,
        loaded = state.loaded,
    )
}

/**
 * The Budgets list wired to its [BudgetsViewModel]: the only place that touches the ViewModel.
 *
 * - **Reload on resume.** `LifecycleResumeEffect` reads the list again whenever the screen resumes, which is how a
 *   change made on another screen shows up on return. The first resume follows the ViewModel's own start read; the
 *   service's single spending read per refresh keeps both cheap.
 * - **Undo.** A delete shows "Budget deleted" with Undo on the scaffold's snackbar host ([UndoDeleteSnackbar]). The
 *   offer ends, and the delete stands, when the snackbar times out or the screen is paused or left.
 * - **Failures** show a fixed "Couldn't ... Try again." snackbar and are then cleared.
 *
 * @param services the open object graph the budget services are taken from.
 * @param clock gives the clock for each read: its instant is "now" and its zone is the user's.
 */
@Composable
fun BudgetsRoute(
    services: AppServices,
    clock: () -> Clock,
    modifier: Modifier = Modifier,
) {
    val factory = remember(services) { BudgetsViewModel.factory(services, clock) }
    val viewModel: BudgetsViewModel = viewModel(factory = factory)
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbars = remember { SnackbarHostState() }

    LifecycleResumeEffect(viewModel) {
        viewModel.reload()
        onPauseOrDispose { viewModel.dismissUndo() }
    }
    UndoDeleteSnackbar(
        offer = state.undo,
        message = stringResource(R.string.budgets_deleted),
        host = snackbars,
        onUndo = viewModel::undo,
        onDismissed = viewModel::dismissUndo,
    )
    val failed = state.failedAction
    val failureText = failed?.let { stringResource(it.failureRes()) }
    LaunchedEffect(failed) {
        if (failureText != null) {
            snackbars.showSnackbar(failureText)
            viewModel.failureShown()
        }
    }

    val actions =
        remember(viewModel) {
            BudgetsActions(
                archive = viewModel::archive,
                unarchive = viewModel::unarchive,
                delete = viewModel::delete,
            )
        }
    BudgetsScreen(state, actions, snackbars, modifier)
}
