package dev.imagh.pft.app.ui.nav

import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.ui.search.SearchNavigation
import dev.imagh.pft.app.ui.search.SearchRoute
import dev.imagh.pft.app.ui.transactions.Returned
import dev.imagh.pft.app.ui.transactions.routeId
import java.time.Clock

/**
 * The search, a direct child of `MAIN` so the tab bar is hidden on it (slice C D7); the Transactions tab's Search
 * action pushes it. Back pops to the tab; a row tap pushes that entry's detail, and Back from the detail returns here
 * with the text and results as they were (this entry's ViewModel is kept on the back stack).
 *
 * Like the tab root it is a screen the detail returns to, so it reads what the detail leaves in this entry's saved
 * state: [TRANSACTION_NOT_FOUND] (a "no longer exists" message) and [TRANSACTION_DELETED] (the id to offer Undo for).
 */
internal fun NavGraphBuilder.searchRoute(
    navController: NavController,
    services: AppServices,
    clock: () -> Clock,
) {
    sharedComposable(Routes.SEARCH) { entry ->
        val notFound by entry.savedStateHandle
            .getStateFlow(TRANSACTION_NOT_FOUND, false)
            .collectAsStateWithLifecycle()
        val deleted by entry.savedStateHandle
            .getStateFlow<String?>(TRANSACTION_DELETED, null)
            .collectAsStateWithLifecycle()
        SearchRoute(
            services,
            clock,
            SearchNavigation(
                onBack = { navController.popBackStack() },
                onOpen = { navController.navigate(Routes.transactionDetail(it.routeId())) },
            ),
            Returned(
                notFound = notFound,
                onNotFoundShown = { entry.savedStateHandle[TRANSACTION_NOT_FOUND] = false },
                deleted = deleted,
                onDeletedHandled = { entry.savedStateHandle[TRANSACTION_DELETED] = null },
            ),
        )
    }
}
