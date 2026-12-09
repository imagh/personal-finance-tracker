package dev.imagh.pft.app.ui.nav

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.ui.recurring.RecurringNavigation
import dev.imagh.pft.app.ui.recurring.RecurringRoute
import kotlinx.coroutines.flow.StateFlow
import java.time.Clock

/**
 * The Recurring screens (slice E, plan ED15). They are direct children of `MAIN`, beside the transaction detail, so
 * both More and Home can push them and the tab bar is hidden on them. This step registers the **list**
 * ([Routes.RECURRING]); the create form, a rule's detail and the edit form are registered by E4c and E4d, and the list
 * already navigates to them: its add button goes to [Routes.recurringEdit] with no id, a row's tap to
 * [Routes.recurringDetail] and a blocked sheet's "Edit rule" to [Routes.recurringEdit] with the rule's id. Until those
 * destinations exist those three actions have nothing to open.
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
}
