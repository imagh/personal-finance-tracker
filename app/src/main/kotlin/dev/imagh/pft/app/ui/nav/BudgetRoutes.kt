package dev.imagh.pft.app.ui.nav

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.ui.budgets.BudgetsRoute
import java.time.Clock

/**
 * The Budgets tab's screens (plan BD13). Slice D adds them one step at a time: this step has the list, the tab's
 * root; the form (D4c) and the detail (D4d) join the same graph.
 */
internal fun NavGraphBuilder.budgetRoutes(
    services: AppServices,
    clock: () -> Clock,
) {
    composable(Routes.BUDGETS) { BudgetsRoute(services, clock) }
}
