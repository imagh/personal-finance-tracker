package dev.imagh.pft.app.ui.common

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import io.kotest.matchers.shouldBe
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * `AuditHistoryList` (slice C D10): already resolved history entries in one `GroupedSection`. Each entry is one
 * row that TalkBack speaks once, in the given order; an empty history draws no row at all.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
class AuditHistoryListTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val edited =
        HistoryEntry(
            title = "Edited",
            changes = listOf("Amount ₹200.00 → ₹250.00", "Item 2 · Category Groceries → Stationery"),
            byline = "by Akash on Pixel",
            time = "15 Nov 2026, 9:41 am",
        )
    private val created =
        HistoryEntry(
            title = "Created",
            changes = emptyList(),
            byline = "by Priya on Galaxy",
            time = "14 Nov 2026, 8:00 am",
        )

    private fun show(entries: List<HistoryEntry>) =
        compose.setContent { PftTheme(ThemePrefs(dynamicColor = false)) { AuditHistoryList(entries) } }

    @Test
    fun `every entry shows its title, each change, its byline and its time`() {
        show(listOf(edited, created))

        listOf(
            "Edited",
            "Amount ₹200.00 → ₹250.00",
            "Item 2 · Category Groceries → Stationery",
            "by Akash on Pixel",
            "15 Nov 2026, 9:41 am",
            "Created",
            "by Priya on Galaxy",
        ).forEach { compose.onNodeWithText(it, useUnmergedTree = true).assertIsDisplayed() }
    }

    @Test
    fun `entries are rows of one section, one row each`() {
        show(listOf(edited, created))

        compose.onAllNodesWithTag(GroupedSectionTags.ROW).fetchSemanticsNodes().size shouldBe 2
    }

    @Test
    fun `each entry is spoken once, as a single description`() {
        show(listOf(edited, created))

        compose
            .onNodeWithContentDescription(
                "Edited, 15 Nov 2026, 9:41 am, by Akash on Pixel, " +
                    "Amount ₹200.00 → ₹250.00, Item 2 · Category Groceries → Stationery",
            ).assertIsDisplayed()
        compose.onNodeWithContentDescription("Created, 14 Nov 2026, 8:00 am, by Priya on Galaxy").assertIsDisplayed()
        // The text inside is hidden from the tree TalkBack walks, so nothing is read a second time.
        compose.onAllNodesWithText("Edited").fetchSemanticsNodes().size shouldBe 0
        compose.onAllNodesWithText("by Akash on Pixel").fetchSemanticsNodes().size shouldBe 0
    }

    @Test
    fun `an empty history draws no row`() {
        show(emptyList())

        compose.onAllNodesWithTag(GroupedSectionTags.ROW).fetchSemanticsNodes().size shouldBe 0
    }
}
