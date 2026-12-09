package dev.imagh.pft.app.ui.nav

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.ui.recurring.RecurringEditNavigation
import dev.imagh.pft.app.ui.recurring.RecurringEditRoute
import dev.imagh.pft.app.ui.recurring.RecurringNavigation
import dev.imagh.pft.app.ui.recurring.RecurringRoute
import kotlinx.coroutines.flow.StateFlow
import java.time.Clock

/**
 * The Recurring screens (slice E, plan ED15). They are direct children of `MAIN`, beside the transaction detail, so
 * both More and Home can push them and the tab bar is hidden on them. This registers the **list**
 * ([Routes.RECURRING]) and the **form** ([Routes.RECURRING_EDIT], with no id to create and a rule's id to edit); a
 * rule's detail is registered by E4d. The list navigates to them: its add button goes to [Routes.recurringEdit] with
 * no id, a row's tap to [Routes.recurringDetail] and a blocked sheet's "Edit rule" to [Routes.recurringEdit] with the
 * rule's id. Until the detail exists a row's tap has nothing to open.
 *
 * @param catchUpRuns the foreground catch-up's run counter, which the list reloads on (plan ED14).
 */
internal fun NavGraphBuilder.recurringRoutes(
    navController: NavController,
    services: AppServices,
    clock: () -> Clock,
    catchUpRuns: StateFlow<Int>,
) {
    composable(Routes.RECURRING) {
        RecurringRoute(
            services,
            clock,
            catchUpRuns,
            RecurringNavigation(
                back = { navController.popBackStack() },
                add = { navController.navigate(Routes.recurringEdit()) },
                open = { navController.navigate(Routes.recurringDetail(it.value)) },
                editRule = { navController.navigate(Routes.recurringEdit(it.value)) },
            ),
        )
    }
    composable(
        Routes.RECURRING_EDIT,
        arguments =
            listOf(
                navArgument(Routes.ARG_ID) {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
    ) { entry ->
        RecurringEditRoute(
            services,
            clock,
            // Untrusted: only compared as text against stored ids, never trusted to be one.
            ruleId = entry.arguments?.getString(Routes.ARG_ID),
            navigation =
                RecurringEditNavigation(
                    done = { navController.popBackStack() },
                    notFound = { navController.popBackStack() },
                    back = { navController.popBackStack() },
                ),
        )
    }
}
