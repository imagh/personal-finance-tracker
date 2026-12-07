package dev.imagh.pft.app.ui.nav

import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.ui.budgets.BudgetDetailNavigation
import dev.imagh.pft.app.ui.budgets.BudgetDetailRoute
import dev.imagh.pft.app.ui.budgets.BudgetEditNavigation
import dev.imagh.pft.app.ui.budgets.BudgetEditRoute
import dev.imagh.pft.app.ui.budgets.BudgetsNavigation
import dev.imagh.pft.app.ui.budgets.BudgetsRoute
import dev.imagh.pft.app.ui.transactions.Returned
import java.time.Clock

/**
 * The Budgets tab's screens (plan BD13): the list is the tab's root; the form (D4c) and the detail (D4d) are pushed
 * from it. A row opens the detail, which opens the transaction detail (a child of `MAIN`) and the form for its budget.
 *
 * The detail takes the budget's `id` (untrusted text, judged by its ViewModel). If the budget is unknown, deleted or
 * malformed it pops after leaving the same flag the form uses, and the list says "That budget no longer exists". A
 * transaction deleted from its detail returns here with its id in this entry's saved state ([TRANSACTION_DELETED]),
 * and the screen offers Undo.
 *
 * The form takes an optional `id` argument (none: create) and pops on save. The argument is untrusted text: if it
 * is unknown, deleted or malformed the form pops too, after leaving a flag on the list entry's saved state, and the
 * list says "That budget no longer exists".
 */
internal fun NavGraphBuilder.budgetRoutes(
    navController: NavController,
    services: AppServices,
    clock: () -> Clock,
) {
    composable(Routes.BUDGETS) { entry ->
        val notFound by entry.savedStateHandle
            .getStateFlow(BUDGET_NOT_FOUND, false)
            .collectAsStateWithLifecycle()
        BudgetsRoute(
            services,
            clock,
            BudgetsNavigation(
                add = { navController.navigate(Routes.budgetEdit()) },
                edit = { navController.navigate(Routes.budgetEdit(it.value)) },
                open = { navController.navigate(Routes.budgetDetail(it.value)) },
            ),
            notFound = notFound,
            onNotFoundShown = { entry.savedStateHandle[BUDGET_NOT_FOUND] = false },
        )
    }
    budgetDetailRoute(navController, services, clock)
    budgetEditRoute(navController, services, clock)
}

/** The budget detail (plan D4d): see [budgetRoutes]. */
private fun NavGraphBuilder.budgetDetailRoute(
    navController: NavController,
    services: AppServices,
    clock: () -> Clock,
) {
    composable(
        Routes.BUDGET_DETAIL,
        arguments =
            listOf(
                navArgument(Routes.ARG_ID) {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
    ) { entry ->
        val missing by entry.savedStateHandle
            .getStateFlow(TRANSACTION_NOT_FOUND, false)
            .collectAsStateWithLifecycle()
        val deleted by entry.savedStateHandle
            .getStateFlow<String?>(TRANSACTION_DELETED, null)
            .collectAsStateWithLifecycle()
        BudgetDetailRoute(
            services,
            clock,
            BudgetDetailNavigation(
                onBack = { navController.popBackStack() },
                onEdit = { navController.navigate(Routes.budgetEdit(it)) },
                onOpenTransaction = { navController.navigate(Routes.transactionDetail(it)) },
                onNotFound = {
                    navController.previousBackStackEntry?.savedStateHandle?.set(BUDGET_NOT_FOUND, true)
                    navController.popBackStack()
                },
                onArchived = { navController.popBackStack() },
            ),
            Returned(
                notFound = missing,
                onNotFoundShown = { entry.savedStateHandle[TRANSACTION_NOT_FOUND] = false },
                deleted = deleted,
                onDeletedHandled = { entry.savedStateHandle[TRANSACTION_DELETED] = null },
            ),
        )
    }
}

/** The budget form (plan D4c): see [budgetRoutes]. */
private fun NavGraphBuilder.budgetEditRoute(
    navController: NavController,
    services: AppServices,
    clock: () -> Clock,
) {
    composable(
        Routes.BUDGET_EDIT,
        arguments =
            listOf(
                navArgument(Routes.ARG_ID) {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
    ) { entry ->
        BudgetEditRoute(
            services,
            clock,
            // Untrusted: only compared as text against stored ids, never trusted to be one.
            budgetId = entry.arguments?.getString(Routes.ARG_ID),
            navigation =
                BudgetEditNavigation(
                    done = { navController.popBackStack() },
                    notFound = {
                        navController.previousBackStackEntry?.savedStateHandle?.set(BUDGET_NOT_FOUND, true)
                        navController.popBackStack()
                    },
                    back = { navController.popBackStack() },
                ),
        )
    }
}

/** The saved-state flag the budget form leaves on the list entry when its budget does not exist. */
private const val BUDGET_NOT_FOUND = "budget_not_found"
