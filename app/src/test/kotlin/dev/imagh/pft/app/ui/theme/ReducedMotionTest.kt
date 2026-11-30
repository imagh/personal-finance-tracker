package dev.imagh.pft.app.ui.theme

import android.content.Context
import android.provider.Settings
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.test.core.app.ApplicationProvider
import dev.imagh.pft.app.ui.HostedComposeRule
import io.kotest.matchers.shouldBe
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The reduced-motion signal ([PftMotion.reducedMotion], [rememberReducedMotion]): on exactly when the system
 * animator duration scale is 0 ("Remove animations"), off for any other scale and when the setting is absent.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ReducedMotionTest {
    @get:Rule
    val compose: ComposeContentTestRule = HostedComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun scale(value: Float) =
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, value)

    @Test
    fun `with no setting animations are on`() {
        PftMotion.reducedMotion(context) shouldBe false
    }

    @Test
    fun `a scale of zero is reduced motion`() {
        scale(0f)

        PftMotion.reducedMotion(context) shouldBe true
    }

    @Test
    fun `any other scale is not, including a slowed or a sped-up one`() {
        listOf(1f, 0.5f, 10f).forEach { value ->
            scale(value)
            PftMotion.reducedMotion(context) shouldBe false
        }
    }

    @Test
    fun `a screen reads the same answer`() {
        scale(0f)
        var seen: Boolean? = null

        compose.setContent { seen = rememberReducedMotion() }
        compose.waitForIdle()

        seen shouldBe true
    }

    @Test
    fun `a screen reads animations on when the scale is one`() {
        scale(1f)
        var seen: Boolean? = null

        compose.setContent { seen = rememberReducedMotion() }
        compose.waitForIdle()

        seen shouldBe false
    }
}
