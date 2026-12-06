package dev.imagh.pft.app.ui.nav

import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.ui.budgets.BudgetEditNavigation
import dev.imagh.pft.app.ui.budgets.BudgetEditRoute
import dev.imagh.pft.app.ui.budgets.BudgetsNavigation
import dev.imagh.pft.app.ui.budgets.BudgetsRoute
import java.time.Clock

/**
 * The Budgets tab's screens (plan BD13). Slice D adds them one step at a time: the list is the tab's root and the
 * form (D4c) is pushed from it; the detail (D4d) joins the same graph.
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
            ),
            notFound = notFound,
            onNotFoundShown = { entry.savedStateHandle[BUDGET_NOT_FOUND] = false },
        )
    }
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
