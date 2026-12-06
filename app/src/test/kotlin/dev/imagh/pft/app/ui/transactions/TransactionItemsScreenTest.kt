package dev.imagh.pft.app.ui.transactions

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.app.ui.transactions.EntryFixtures.dining
import dev.imagh.pft.app.ui.transactions.EntryFixtures.groceries
import dev.imagh.pft.app.ui.transactions.EntryFixtures.hdfc
import dev.imagh.pft.app.ui.transactions.EntryFixtures.names
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.validation.LedgerLimits
import io.kotest.matchers.shouldBe
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * The items editor as the form draws it (slice C C4c, IT C4b), from a hand-made state: the "Split into items" row,
 * each item's labelled fields and its remove button, the Remaining or Over-by line as a polite live region, the
 * disabled Add at the limit and Save while the items do not add up, and the 48dp targets. The flow with real data is
 * `TransactionItemsFlowTest`; pixels are `TransactionItemsScreenshotTest`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h4000dp-xxhdpi")
class TransactionItemsScreenTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val changes = mutableListOf<ItemsChange>()
    private var density = 1f

    private val plain =
        TransactionEditUiState(
            loaded = true,
            typeOptions = listOf(TransactionType.EXPENSE, TransactionType.INCOME, TransactionType.TRANSFER),
            amount = FieldState("2,000.00"),
            accountId = hdfc,
            date = LocalDate.of(2026, 11, 15),
            categoryId = groceries,
            names = names,
        )

    /** A split form of Rs 2,000 whose items are [amounts] (keys 10, 11, 12...; the first two have a category). */
    private fun split(vararg amounts: String) =
        plain.copy(
            categoryId = null,
            items =
                amounts.mapIndexed { index, text ->
                    val category = listOf(groceries, dining).getOrNull(index)
                    ItemState(10 + index, amount = FieldState(text), categoryId = category)
                },
            nextItemKey = 10 + amounts.size,
        )

    private fun show(
        state: TransactionEditUiState,
        wired: Boolean = true,
    ) {
        val actions =
            TransactionEditActions(
                {},
                { _, _ -> },
                {},
                TransactionPickActions({}, {}, {}, {}, {}),
                {},
                onItems = if (wired) { change -> changes += change } else null,
            )
        compose.setContent {
            density = LocalDensity.current.density
            PftTheme(ThemePrefs(dynamicColor = false)) { TransactionEditScreen(state, actions, onBack = {}) }
        }
        compose.waitForIdle()
    }

    private fun count(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().size

    private fun described(text: String) = compose.onAllNodesWithContentDescription(text)

    // --- The Split row

    @Test
    fun `the plain form offers Split into items with a 48dp target, and tapping it asks to split`() {
        show(plain)

        val (width, height) = touchHeightDp(compose.onNodeWithText("Split into items"))
        assertTrue("size was $width x $height", width >= 48f && height >= 48f)
        compose.onNodeWithText("Split into items").performClick()

        changes shouldBe listOf(ItemsChange.Split)
        count("Items") shouldBe 0
        count("Add item") shouldBe 0
    }

    @Test
    fun `without the editor wired there is no Split row`() {
        show(plain, wired = false)
        count("Split into items") shouldBe 0
    }

    @Test
    fun `a transfer has no Split row`() {
        show(plain.copy(type = TransactionType.TRANSFER, toAccountId = EntryFixtures.card))

        count("Split into items") shouldBe 0
    }

    // --- The items

    @Test
    fun `a split form shows the Items heading, one card per item and no single category or tags field`() {
        show(split("1,200", "300", "500"))

        compose.onNodeWithText("Items").assertExists()
        (1..3).forEach { number ->
            described("Remove item $number").assertCountEquals(1)
            count("Item $number") shouldBe 1
        }
        described("Item 1 category (optional), Groceries").assertCountEquals(1)
        described("Item 2 category (optional), Dining").assertCountEquals(1)
        described("Item 3 category (optional)").assertCountEquals(1)
        described("Item 3 tags (optional)").assertCountEquals(1)
        count("Split into items") shouldBe 0
        described("Category (optional)").assertCountEquals(0)
        described("Tags (optional)").assertCountEquals(0)
    }

    @Test
    fun `each item's remove button is labelled with its number and removes that item`() {
        show(split("1,200", "300", "500"))

        described("Remove item 2").assertCountEquals(1)
        compose.onNodeWithContentDescription("Remove item 2").performClick()

        changes shouldBe listOf(ItemsChange.Remove(11))
    }

    @Test
    fun `typing in an item's amount reports that item's key and the exact text`() {
        show(split("1,200", "", ""))

        compose.onNodeWithText("Item 2 amount").performTextReplacement("75.5")

        changes shouldBe listOf(ItemsChange.Amount(11, "75.5"))
    }

    @Test
    fun `an item shows its tags and note, and Fill remaining asks to fill that item`() {
        val state = split("1,200", "", "")
        show(
            state.copy(
                items =
                    state.items.mapIndexed { index, item ->
                        if (index == 1) {
                            item.copy(tagIds = setOf(TagId("t-b"), TagId("t-a")), note = FieldState("lunch"))
                        } else {
                            item
                        }
                    },
            ),
        )

        described("Item 2 tags (optional), bulk, Weekly").assertCountEquals(1)
        compose.onNodeWithText("lunch").assertExists()
        compose.onAllNodesWithText("Fill remaining")[1].performClick()

        changes shouldBe listOf(ItemsChange.Fill(11))
    }

    @Test
    fun `Fill remaining is disabled for an item when the others already take everything`() {
        show(split("1,200", "800", ""))

        compose.onAllNodesWithText("Fill remaining")[2].assertIsNotEnabled()
        compose.onAllNodesWithText("Fill remaining")[0].assertIsEnabled()
        compose.onAllNodesWithText("Fill remaining")[1].assertIsEnabled()
    }

    @Test
    fun `Fill remaining is enabled for an item when something is left for it`() {
        show(split("1,200", "", ""))

        (0..2).forEach { compose.onAllNodesWithText("Fill remaining")[it].assertIsEnabled() }
    }

    // --- Remaining or over by

    private fun liveRegion(text: String) =
        compose
            .onNodeWithText(text)
            .fetchSemanticsNode()
            .config
            .getOrNull(SemanticsProperties.LiveRegion)

    @Test
    fun `the Remaining line is one polite live region that says what is left`() {
        show(split("1,200", "300", ""))

        count("Remaining ₹500.00") shouldBe 1
        liveRegion("Remaining ₹500.00") shouldBe LiveRegionMode.Polite
    }

    @Test
    fun `an over-allocation reads Over by the non-negative figure, also as a polite live region`() {
        show(split("1,200", "900.50", ""))

        count("Over by ₹100.50") shouldBe 1
        liveRegion("Over by ₹100.50") shouldBe LiveRegionMode.Polite
        count("Remaining ₹-100.50") shouldBe 0
    }

    @Test
    fun `balanced items read Remaining zero`() {
        show(split("1,200", "800", ""))

        count("Remaining ₹0.00") shouldBe 1
    }

    @Test
    fun `without an amount the line asks for one, still as a polite live region`() {
        show(split("1,200", "", "").copy(amount = FieldState("")))

        count("Enter the amount first, then split it into items") shouldBe 1
        liveRegion("Enter the amount first, then split it into items") shouldBe LiveRegionMode.Polite
    }

    // --- Add and Save

    @Test
    fun `Add item is enabled below the limit and asks to add`() {
        show(split("1,200", "800"))

        compose.onNodeWithText("Add item").assertIsEnabled().performClick()

        changes shouldBe listOf(ItemsChange.Add)
        count("Up to ${LedgerLimits.MAX_LINES_PER_TRANSACTION} items") shouldBe 0
    }

    @Test
    fun `Add item is disabled at the limit, and the limit is said`() {
        show(split(*Array(LedgerLimits.MAX_LINES_PER_TRANSACTION) { "" }))

        // The 50 cards are lazy items: scroll to the end of the list first.
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Add item"))
        compose.onNodeWithText("Add item").assertIsNotEnabled()
        count("Up to ${LedgerLimits.MAX_LINES_PER_TRANSACTION} items") shouldBe 1
    }

    @Test
    fun `Save is disabled while the items do not add up`() {
        show(split("1,200", "300"))
        compose.onNodeWithText("Save").assertIsNotEnabled()
    }

    @Test
    fun `Save is enabled when the items add up exactly`() {
        show(split("1,200", "800"))
        compose.onNodeWithText("Save").assertIsEnabled()
    }

    @Test
    fun `Save of a plain form is enabled`() {
        show(plain)
        compose.onNodeWithText("Save").assertIsEnabled()
    }

    // --- Targets

    private fun touchHeightDp(node: SemanticsNodeInteraction): Pair<Float, Float> {
        val touch = node.fetchSemanticsNode().touchBoundsInRoot
        return touch.width / density to touch.height / density
    }

    @Test
    fun `remove, Fill remaining and Add item all have 48dp targets`() {
        show(split("1,200", "", ""))
        val nodes =
            listOf(
                compose.onNodeWithContentDescription("Remove item 3"),
                compose.onAllNodesWithText("Fill remaining")[2],
                compose.onNodeWithText("Add item"),
            )

        nodes.forEach { node ->
            val (width, height) = touchHeightDp(node)
            assertTrue("width was $width", width >= 48f)
            assertTrue("height was $height", height >= 48f)
        }
    }
}
