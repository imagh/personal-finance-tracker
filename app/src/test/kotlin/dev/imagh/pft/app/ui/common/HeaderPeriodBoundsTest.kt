package dev.imagh.pft.app.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The ends of a [HeaderPeriod] stepper (slice D D4d, plan BD11): `canPrevious` and `canNext` draw a chevron disabled
 * (spoken as disabled, a tap does nothing) and stop the swipe that way, while a period given no flags behaves as the
 * Transactions tab's months always did. A class of its own so `CollapsingHeaderScaffoldTest` stays under detekt's
 * size limit.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
class HeaderPeriodBoundsTest {
    @get:Rule
    val compose = HostedComposeRule()

    private class Steps(
        canPrevious: Boolean = true,
        canNext: Boolean = true,
    ) {
        var previous by mutableIntStateOf(0)
        var next by mutableIntStateOf(0)
        val period =
            HeaderPeriod(
                onPrevious = { previous++ },
                onNext = { next++ },
                canPrevious = canPrevious,
                canNext = canNext,
            )
    }

    private fun show(period: HeaderPeriod) {
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                CollapsingHeaderScaffold(
                    title = "Budgets",
                    style = HeaderStyle.Dashboard,
                    hero = { Text("₹48,250", Modifier.testTag("hero-text")) },
                    heroCaption = "spent this month",
                    period = period,
                ) {
                    items(60) { index ->
                        Box(Modifier.fillMaxWidth().height(56.dp).testTag("item-$index")) { Text("Row $index") }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun swipeHeaderLeft() {
        compose.onNodeWithTag(HeaderTags.HEADER).performTouchInput { swipeLeft() }
        compose.waitForIdle()
    }

    private fun swipeHeaderRight() {
        compose.onNodeWithTag(HeaderTags.HEADER).performTouchInput { swipeRight() }
        compose.waitForIdle()
    }

    @Test
    fun `canNext false draws the next chevron disabled and keeps the previous one enabled`() {
        show(Steps(canNext = false).period)

        compose.onNodeWithContentDescription("Next period").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Previous period").assertIsEnabled()
    }

    @Test
    fun `canPrevious false draws the previous chevron disabled and keeps the next one enabled`() {
        show(Steps(canPrevious = false).period)

        compose.onNodeWithContentDescription("Previous period").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Next period").assertIsEnabled()
    }

    @Test
    fun `a period given no flags enables both chevrons`() {
        show(HeaderPeriod(onPrevious = {}, onNext = {}))

        compose.onNodeWithContentDescription("Previous period").assertIsEnabled()
        compose.onNodeWithContentDescription("Next period").assertIsEnabled()
    }

    @Test
    fun `a disabled chevron does not step when tapped and its enabled twin still does`() {
        val steps = Steps(canNext = false)
        show(steps.period)

        compose.onNodeWithContentDescription("Next period").performClick()
        compose.onNodeWithContentDescription("Previous period").performClick()

        assertEquals(0, steps.next)
        assertEquals(1, steps.previous)
    }

    @Test
    fun `a left swipe does not call onNext when canNext is false but a right swipe still steps back`() {
        val steps = Steps(canNext = false)
        show(steps.period)

        swipeHeaderLeft()
        assertEquals(0, steps.next)
        swipeHeaderRight()
        assertEquals(1, steps.previous)
    }

    @Test
    fun `a right swipe does not call onPrevious when canPrevious is false but a left swipe still steps on`() {
        val steps = Steps(canPrevious = false)
        show(steps.period)

        swipeHeaderRight()
        assertEquals(0, steps.previous)
        swipeHeaderLeft()
        assertEquals(1, steps.next)
    }

    @Test
    fun `with no flags both swipes step, as the Transactions tab's months do`() {
        val steps = Steps()
        show(steps.period)

        swipeHeaderRight()
        swipeHeaderLeft()

        assertEquals(1, steps.previous)
        assertEquals(1, steps.next)
    }
}
