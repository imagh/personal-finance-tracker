package dev.imagh.pft.app.ui.common

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A snackbar on an `EntityListScreen` under the floating tab bar (slice D D4b). The add button lifts the snackbar
 * clear of the bar; a list with **no** add button (the Budgets tab until its form exists) has nothing to lift it, so
 * the screen has to make the room itself, or the Undo action would sit behind the bar.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
class EntityListSnackbarClearanceTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val clearance = 120.dp
    private var density = 1f

    private fun show(add: RowAction?) {
        compose.setContent {
            density = LocalDensity.current.density
            val snackbars = remember { SnackbarHostState() }
            LaunchedEffect(Unit) { snackbars.showSnackbar("Budget deleted", duration = SnackbarDuration.Indefinite) }
            PftTheme(ThemePrefs(dynamicColor = false)) {
                CompositionLocalProvider(LocalTabBarClearance provides clearance) {
                    EntityListScreen(
                        title = "Budgets",
                        active = listOf(EntityRow(key = "a", title = "Groceries")),
                        archived = emptyList(),
                        emptyMessage = "No budgets yet",
                        snackbarHost = { SnackbarHost(snackbars) },
                        onBack = null,
                        add = add,
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private fun assertSnackbarAboveBar() {
        val bottom =
            compose
                .onNodeWithText("Budget deleted")
                .fetchSemanticsNode()
                .boundsInRoot.bottom
        val barTop = (851f - clearance.value) * density
        assertTrue("the snackbar ends at $bottom, under the bar that starts at $barTop", bottom <= barTop)
    }

    @Test
    fun `with an add button the snackbar sits above the tab bar's clearance`() {
        show(add = RowAction("Add") {})

        assertSnackbarAboveBar()
    }

    @Test
    fun `without an add button the snackbar still sits above the tab bar's clearance`() {
        show(add = null)

        assertSnackbarAboveBar()
    }
}
