package dev.imagh.pft.app.ui.common

import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.core.view.drawToBitmap
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.BrandColors
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * [ProgressMeter] drawn on the brand card (`onCard = true`, plan D4f): from the real draw pass, the fill is `onCard`
 * whatever the tone (the money colours do not clear on the blue, so the tone is the page's words, never the bar's
 * colour) and the empty track is `onCard` at [CARD_TRACK_ALPHA] over the card. The ordinary meter's tones are
 * `ProgressMeterTest`'s.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
class ProgressMeterOnCardTest {
    @get:Rule
    val compose = HostedComposeRule()

    private var view: View? = null
    private var brand: BrandColors? = null
    private var tone by mutableStateOf(MoneyTone.Neutral)

    private fun show() {
        compose.setContent {
            view = LocalView.current
            PftTheme(ThemePrefs(dynamicColor = false)) {
                brand = PftTheme.brand
                Box(
                    Modifier
                        .background(PftTheme.brand.cardMid)
                        .padding(16.dp)
                        .width(300.dp)
                        .testTag("host"),
                ) {
                    ProgressMeter(ProgressMeterModel(4_000, 0, 8_000, tone, "40% used"), onCard = true)
                }
            }
        }
        compose.waitForIdle()
    }

    private fun pixelAt(
        xFraction: Float,
        yPx: Float,
        left: Float,
        width: Float,
    ): Color {
        var argb = 0
        compose.runOnUiThread {
            argb = view!!.drawToBitmap().getPixel((left + width * xFraction).toInt(), yPx.toInt())
        }
        return Color(argb)
    }

    private fun assertColour(
        message: String,
        expected: Color,
        actual: Color,
    ) = assertTrue(
        "$message: expected $expected, was $actual",
        abs(expected.red - actual.red) + abs(expected.green - actual.green) + abs(expected.blue - actual.blue) <=
            TOLERANCE,
    )

    @Test
    fun `the fill is onCard and the empty track onCard at its alpha, for every tone`() {
        show()
        for (next in MoneyTone.entries) {
            compose.runOnUiThread { tone = next }
            compose.waitForIdle()
            val track = compose.onNodeWithTag(ProgressMeterTags.TRACK, useUnmergedTree = true)
            val bounds = track.fetchSemanticsNode().boundsInRoot
            val onCard = checkNotNull(brand).onCard
            val emptyTrack = onCard.copy(alpha = CARD_TRACK_ALPHA).compositeOver(checkNotNull(brand).cardMid)

            assertColour("$next fill", onCard, pixelAt(0.2f, bounds.center.y, bounds.left, bounds.width))
            assertColour("$next track", emptyTrack, pixelAt(0.9f, bounds.center.y, bounds.left, bounds.width))
        }
    }

    private companion object {
        const val TOLERANCE = 0.03f
    }
}
