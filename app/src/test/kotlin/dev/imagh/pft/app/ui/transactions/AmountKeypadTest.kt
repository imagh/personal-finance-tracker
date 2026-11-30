package dev.imagh.pft.app.ui.transactions

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.down
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.up
import androidx.compose.ui.unit.Density
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.app.ui.transactions.KeypadKey.Backspace
import dev.imagh.pft.app.ui.transactions.KeypadKey.Digit
import dev.imagh.pft.app.ui.transactions.KeypadKey.Point
import io.kotest.matchers.shouldBe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * [AmountKeypad] as drawn (slice C C6, Q5): the twelve keys, each named for a screen reader, each a button of at
 * least 48dp, laid out 3 by 4, reporting its key on a tap with a haptic tick, and shrinking while pressed. What a
 * key does to the text is `AmountKeypadInputTest`; the form around it is `TransactionAmountKeypadTest`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
class AmountKeypadTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val keys = mutableListOf<KeypadKey>()
    private val ticks = mutableListOf<HapticFeedbackType>()
    private var density = 1f

    private val recorder =
        object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                ticks += hapticFeedbackType
            }
        }

    private fun show(fontScale: Float = 1f) {
        compose.setContent {
            density = LocalDensity.current.density
            CompositionLocalProvider(
                LocalHapticFeedback provides recorder,
                LocalDensity provides Density(LocalDensity.current.density, fontScale),
            ) {
                PftTheme(ThemePrefs(dynamicColor = false)) { AmountKeypad(onKey = { keys += it }) }
            }
        }
        compose.waitForIdle()
    }

    private val spoken =
        listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "Decimal point", "0", "Backspace")

    private fun key(name: String) = compose.onNodeWithContentDescription(name)

    @Test
    fun `there are twelve keys, each one button that speaks its own name once`() {
        show()

        spoken.forEach { name ->
            compose.onAllNodesWithContentDescription(name).assertCountEquals(1)
            key(name).assertHasClickAction()
            key(name).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Role) shouldBe Role.Button
        }
        // The visible digit is the node's description, not a second node: no bare text nodes are left.
        compose.onAllNodesWithText("5").assertCountEquals(0)
    }

    @Test
    fun `each key is at least 48dp across and tall`() {
        show()

        spoken.forEach { name -> assertTarget(name, key(name)) }
    }

    @Test
    fun `at font scale 2 each key is still at least 48dp across and tall`() {
        show(fontScale = 2f)

        spoken.forEach { name -> assertTarget(name, key(name)) }
    }

    private fun assertTarget(
        name: String,
        node: SemanticsNodeInteraction,
    ) {
        val touch = node.fetchSemanticsNode().touchBoundsInRoot
        assertTrue(
            "$name was ${touch.width / density} x ${touch.height / density}dp",
            touch.width / density >= 48f && touch.height / density >= 48f,
        )
    }

    @Test
    fun `the keys sit in a 3 by 4 grid in dial-pad order`() {
        show()
        val grid =
            listOf(
                listOf("1", "2", "3"),
                listOf("4", "5", "6"),
                listOf("7", "8", "9"),
                listOf("Decimal point", "0", "Backspace"),
            )

        val centres = grid.map { row -> row.map { key(it).fetchSemanticsNode().boundsInRoot.center } }

        centres.forEach { row ->
            row.map { it.y }.distinct().size shouldBe 1
            assertTrue(row[0].x < row[1].x && row[1].x < row[2].x)
        }
        centres.map { it[0].y }.zipWithNext().forEach { (above, below) -> assertTrue(above < below) }
        // The columns line up.
        (0..2).forEach { column -> centres.map { it[column].x }.distinct().size shouldBe 1 }
    }

    @Test
    fun `tapping each key reports that key, in order`() {
        show()

        spoken.forEach { key(it).performClick() }

        keys shouldBe
            listOf<KeypadKey>(
                Digit(1),
                Digit(2),
                Digit(3),
                Digit(4),
                Digit(5),
                Digit(6),
                Digit(7),
                Digit(8),
                Digit(9),
                Point,
                Digit(0),
                Backspace,
            )
    }

    @Test
    fun `every tap gives one light haptic tick`() {
        show()

        key("5").performClick()
        key("Backspace").performClick()

        ticks shouldBe listOf(HapticFeedbackType.TextHandleMove, HapticFeedbackType.TextHandleMove)
    }

    @Test
    fun `a key shrinks while it is held and returns on release`() {
        show()
        compose.mainClock.autoAdvance = false
        val before = key("5").fetchSemanticsNode().boundsInRoot.width

        key("5").performTouchInput { down(center) }
        repeat(60) { compose.mainClock.advanceTimeByFrame() }
        val held = key("5").fetchSemanticsNode().boundsInRoot.width
        key("5").performTouchInput { up() }
        repeat(60) { compose.mainClock.advanceTimeByFrame() }
        val after = key("5").fetchSemanticsNode().boundsInRoot.width

        assertEquals(before * 0.97f, held, 0.5f)
        assertEquals(before, after, 0.5f)
    }
}
