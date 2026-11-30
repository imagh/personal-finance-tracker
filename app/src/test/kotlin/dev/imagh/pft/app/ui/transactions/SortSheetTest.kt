package dev.imagh.pft.app.ui.transactions

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.query.TransactionSort
import dev.imagh.pft.ledger.query.TransactionSort.Key
import io.kotest.matchers.shouldBe
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The sort sheet (slice C C5d): the five keys as one single-choice group, the direction control, and what Apply,
 * Clear and a dismissal hand back. The sheet works on a draft: nothing reaches the caller until Apply.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h2400dp-xxhdpi")
class SortSheetTest {
    @get:Rule
    val compose = HostedComposeRule()

    private var open by mutableStateOf(true)
    private val applied = mutableListOf<TransactionSort>()
    private var dismissals = 0

    private fun show(initial: TransactionSort = TransactionSort.DEFAULT) {
        val content: @Composable () -> Unit = {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                if (open) {
                    SortSheet(
                        initial = initial,
                        onApply = { applied += it },
                        onDismiss = {
                            dismissals++
                            open = false
                        },
                    )
                }
            }
        }
        compose.setContent(content)
    }

    private fun tap(text: String) = compose.onNodeWithText(text).performClick()

    private fun apply() {
        tap("Apply")
        compose.waitForIdle()
    }

    private val isGroup = SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup)
    private val keyLabels = listOf("Date", "Date added", "Date updated", "Amount", "Title")

    @Test
    fun `the title is a heading and the sheet opens on Date newest first`() {
        show()

        compose
            .onNode(SemanticsMatcher.expectValue(SemanticsProperties.Heading, Unit) and hasText("Sort"))
            .assertExists()
        compose.onNodeWithText("Date").assertIsSelected()
        compose.onNodeWithText("Descending").assertIsSelected()
        compose.onNodeWithText("Ascending").assertIsNotSelected()
    }

    @Test
    fun `the keys are five radio buttons in one selectable group, in the order written`() {
        show()

        val group = compose.onNode(isGroup and hasAnyDescendant(hasText("Date added")))
        val names =
            group.fetchSemanticsNode().children.map {
                it.config
                    .getOrNull(SemanticsProperties.Text)
                    ?.first()
                    ?.text
            }
        names shouldBe keyLabels
        compose
            .onAllNodes(isSelectable() and hasAnyAncestor(isGroup and hasAnyDescendant(hasText("Date added"))))
            .fetchSemanticsNodes()
            .map { it.config.getOrNull(SemanticsProperties.Role) } shouldBe List(5) { Role.RadioButton }
    }

    @Test
    fun `choosing a key selects only it`() {
        show()

        tap("Amount")

        for (label in keyLabels) {
            val node = compose.onNodeWithText(label)
            if (label == "Amount") node.assertIsSelected() else node.assertIsNotSelected()
        }
    }

    @Test
    fun `each key and direction is handed over on Apply`() {
        show()
        tap("Date updated")
        tap("Ascending")
        apply()

        applied shouldBe listOf(TransactionSort(Key.UPDATED, descending = false))
    }

    @Test
    fun `every key maps to its own core key`() {
        val expected =
            mapOf(
                "Date" to Key.OCCURRED,
                "Date added" to Key.CREATED,
                "Date updated" to Key.UPDATED,
                "Amount" to Key.AMOUNT,
                "Title" to Key.TITLE,
            )
        show(TransactionSort(Key.AMOUNT))
        for ((label, key) in expected) {
            tap(label)
            compose.onNodeWithText("Apply").performClick()
            compose.waitForIdle()
            applied.last().key shouldBe key
            // The sheet closed on Apply; bring it back for the next key.
            open = true
            compose.waitForIdle()
        }
    }

    @Test
    fun `the sheet opens on the current sort`() {
        show(TransactionSort(Key.TITLE, descending = false))

        compose.onNodeWithText("Title").assertIsSelected()
        compose.onNodeWithText("Ascending").assertIsSelected()
        compose.onNodeWithText("Descending").assertIsNotSelected()
    }

    @Test
    fun `Clear goes back to Date newest first and leaves the sheet open`() {
        show(TransactionSort(Key.AMOUNT, descending = false))

        tap("Clear")

        compose.onNodeWithText("Date").assertIsSelected()
        compose.onNodeWithText("Descending").assertIsSelected()
        applied shouldBe emptyList()
        dismissals shouldBe 0
        apply()
        applied shouldBe listOf(TransactionSort.DEFAULT)
    }

    @Test
    fun `Apply closes the sheet once even on a quick double tap`() {
        show()
        tap("Amount")

        // Held clock: the sheet is still sliding out when the second tap lands, as with a quick double tap.
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Apply").performClick()
        compose.onNodeWithText("Apply").performClick()
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        applied.size shouldBe 1
        dismissals shouldBe 1
        compose.onAllNodesWithText("Apply").assertCountEquals(0)
    }

    @Test
    fun `dismissing without Apply hands over nothing`() {
        show()
        tap("Amount")

        Espresso.pressBack()
        compose.waitForIdle()

        applied shouldBe emptyList()
        dismissals shouldBe 1
    }
}
