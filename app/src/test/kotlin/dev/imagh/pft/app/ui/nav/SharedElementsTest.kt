@file:OptIn(ExperimentalSharedTransitionApi::class)

package dev.imagh.pft.app.ui.nav

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftMotion
import io.kotest.matchers.shouldBe
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * `sharedContainer`, `SharedElementHost` and `SharedScreen` (slice C C6). Two screens that carry the same key are one
 * element whose bounds move from the first screen's to the second's, with `PftMotion.gentleBounds`; the same screens
 * with a null key, with no host and screen around them, or with reduced motion on, just switch.
 *
 * A shared element's layout stays at its final place while it is drawn moving (and a bitmap of the window cannot be
 * made mid-transition under Robolectric), so the test watches what the transition is *asked* to animate: the two
 * rectangles handed to `LocalSharedBoundsTransform`, which the app leaves at the gentle spring. A 60dp square on the
 * first screen and a 300dp one on the second.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h800dp-mdpi")
class SharedElementsTest {
    @get:Rule
    val compose = HostedComposeRule()

    private var second by mutableStateOf(false)
    private val animated = mutableListOf<Pair<Rect, Rect>>()

    private val watcher =
        BoundsTransform { initial, target ->
            animated += initial to target
            PftMotion.gentleBounds
        }

    private fun reduceMotion() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    }

    private fun show(
        key: String?,
        hosted: Boolean = true,
    ) {
        compose.setContent {
            val screens: @Composable () -> Unit = {
                AnimatedContent(
                    second,
                    transitionSpec = { (PftMotion.containerEnter togetherWith PftMotion.containerExit).using(null) },
                    label = "test",
                ) { showSecond ->
                    val side = if (showSecond) 300.dp else 60.dp
                    // The modifier reads the screen around it, so it is built inside SharedScreen, not before it.
                    val box: @Composable () -> Unit = { Box(Modifier.sharedContainer(key).size(side)) }
                    if (hosted) SharedScreen { box() } else box()
                }
            }
            CompositionLocalProvider(LocalSharedBoundsTransform provides watcher) {
                if (hosted) SharedElementHost { screens() } else screens()
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
    }

    private fun open() {
        second = true
        repeat(10) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        }
    }

    @Test
    fun `two screens with the same key are one element that animates from the first bounds to the second`() {
        show("k")

        open()

        val (initial, target) = animated.first()
        assertEquals(60f, initial.width, 0.5f)
        assertEquals(300f, target.width, 0.5f)
    }

    @Test
    fun `different keys on the two screens are not one element`() {
        compose.setContent {
            CompositionLocalProvider(LocalSharedBoundsTransform provides watcher) {
                SharedElementHost {
                    AnimatedContent(second, label = "test") { showSecond ->
                        SharedScreen { Box(Modifier.sharedContainer(if (showSecond) "b" else "a").size(60.dp)) }
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false

        open()

        animated shouldBe emptyList()
    }

    @Test
    fun `a null key is no shared element`() {
        show(null)

        open()

        animated shouldBe emptyList()
    }

    @Test
    fun `without a host and a screen around it the key does nothing`() {
        show("k", hosted = false)

        open()

        animated shouldBe emptyList()
    }

    @Test
    fun `with reduced motion the same key is skipped`() {
        reduceMotion()
        show("k")

        open()

        animated shouldBe emptyList()
    }

    @Test
    fun `the app's own transform is the gentle spring whatever the bounds`() {
        var spec: FiniteAnimationSpec<Rect>? = null
        compose.setContent {
            spec = LocalSharedBoundsTransform.current.transform(Rect(0f, 0f, 1f, 1f), Rect(0f, 0f, 9f, 9f))
        }
        compose.waitForIdle()

        spec shouldBe PftMotion.gentleBounds
    }
}
