package dev.imagh.pft.app.ui.nav

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.ui.home.HomeNavigation
import dev.imagh.pft.app.ui.home.HomeRoute
import java.time.Clock

/**
 * Home, the Home tab's root (slice C D7, CR D9). A quick action opens the transaction form as a new entry of its
 * type, a recent row opens it for editing (the same form and id as on the Transactions tab), and "See all" selects
 * the Transactions tab. If the form finds its id unknown, deleted, itemised or malformed it pops after leaving a
 * flag on this entry's saved state, and Home says "That transaction no longer exists".
 *
 * @param actions the header actions the debug build adds (its design-catalogue button); release passes none.
 */
internal fun NavGraphBuilder.homeTabRoot(
    navController: NavController,
    services: AppServices,
    clock: () -> Clock,
    actions: @Composable RowScope.() -> Unit,
) {
    composable(Routes.HOME) { entry ->
        val notFound by entry.savedStateHandle
            .getStateFlow(TRANSACTION_NOT_FOUND, false)
            .collectAsStateWithLifecycle()
        HomeRoute(
            services,
            clock,
            HomeNavigation(
                onAdd = { navController.navigate(Routes.transactionEdit(type = it)) },
                onOpen = { navController.navigate(Routes.transactionEdit(id = idOf(it))) },
                onSeeAll = { navController.showThisMonthOnTransactions() },
            ),
            notFound = notFound,
            onNotFoundShown = { entry.savedStateHandle[TRANSACTION_NOT_FOUND] = false },
            actions = actions,
        )
    }
}

/**
 * Selects the Transactions tab on this month. The tab keeps the month it was left on (its saved stack, [selectTab]),
 * and "See all" promises this month's list, so a stack saved by an earlier visit is dropped first and the tab starts
 * fresh. Nothing is lost by it: the tab's stack holds only its root screen, because the bar (the only way to leave a
 * tab) is hidden on every screen pushed over it.
 */
internal fun NavController.showThisMonthOnTransactions() {
    clearBackStack(Tab.TRANSACTIONS.graph)
    selectTab(Tab.TRANSACTIONS)
}
