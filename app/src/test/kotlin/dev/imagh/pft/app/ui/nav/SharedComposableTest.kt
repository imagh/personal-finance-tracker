package dev.imagh.pft.app.ui.nav

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * `sharedComposable` (slice C C6) with the host's own transitions (`PftMotion.navEnter` and its siblings): an
 * ordinary destination slides in from the end and out toward it on Back; one whose `container` predicate holds fades
 * in and out without moving, because its shared element carries the movement.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h800dp-mdpi")
class SharedComposableTest {
    @get:Rule
    val compose = HostedComposeRule()

    private var controller: NavHostController? = null

    private fun show() {
        compose.setContent {
            val nav = rememberNavController()
            controller = nav
            SharedElementHost {
                NavHost(
                    nav,
                    startDestination = "start",
                    enterTransition = { PftMotion.navEnter },
                    exitTransition = { PftMotion.navExit },
                    popEnterTransition = { PftMotion.navPopEnter },
                    popExitTransition = { PftMotion.navPopExit },
                ) {
                    sharedComposable("start") { Screen("start") }
                    sharedComposable("plain") { Screen("plain") }
                    sharedComposable("container", container = { true }) { Screen("container") }
                    // The shape of the transaction form: it grows from a shared element only when opened with no id.
                    sharedComposable(
                        "form?id={id}",
                        arguments =
                            listOf(
                                navArgument("id") {
                                    type = NavType.StringType
                                    nullable = true
                                    defaultValue = null
                                },
                            ),
                        container = { it.arguments?.getString("id") == null },
                    ) { Screen("form") }
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
    }

    @Composable
    private fun Screen(tag: String) = Box(Modifier.fillMaxSize().testTag(tag))

    private fun frames(count: Int) =
        repeat(count) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        }

    private fun left(tag: String) =
        compose
            .onNodeWithTag(tag)
            .fetchSemanticsNode()
            .boundsInRoot.left

    @Test
    fun `an ordinary destination slides in from the end and slides out on Back`() {
        show()

        compose.runOnUiThread { controller!!.navigate("plain") }
        frames(12)
        val entering = left("plain")
        frames(80)
        compose.runOnUiThread { controller!!.popBackStack() }
        frames(12)
        val leaving = left("plain")

        assertTrue("entering from the end, was $entering", entering > 1f)
        assertTrue("leaving toward the end, was $leaving", leaving > 1f)
    }

    @Test
    fun `a container destination fades in and out without moving`() {
        show()

        compose.runOnUiThread { controller!!.navigate("container") }
        frames(12)
        val entering = left("container")
        frames(80)
        compose.runOnUiThread { controller!!.popBackStack() }
        frames(12)
        val leaving = left("container")

        assertEquals(0f, entering, 0.5f)
        assertEquals(0f, leaving, 0.5f)
    }

    @Test
    fun `a form opened with no id fades in and out without moving`() {
        show()

        compose.runOnUiThread { controller!!.navigate("form") }
        frames(12)
        val entering = left("form")
        frames(80)
        compose.runOnUiThread { controller!!.popBackStack() }
        frames(12)
        val leaving = left("form")

        assertEquals(0f, entering, 0.5f)
        assertEquals(0f, leaving, 0.5f)
    }

    @Test
    fun `the same form opened to edit an id slides in and out like any other screen`() {
        show()

        compose.runOnUiThread { controller!!.navigate("form?id=7") }
        frames(12)
        val entering = left("form")
        frames(80)
        compose.runOnUiThread { controller!!.popBackStack() }
        frames(12)
        val leaving = left("form")

        assertTrue("entering from the end, was $entering", entering > 1f)
        assertTrue("leaving toward the end, was $leaving", leaving > 1f)
    }
}
