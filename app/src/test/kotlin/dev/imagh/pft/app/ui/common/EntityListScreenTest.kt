package dev.imagh.pft.app.ui.common

import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftSymbol
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.money.Paise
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
 * `EntityListScreen` (plan §3.2 D11, step B2a): active rows in order, a collapsed "Archived (n)"
 * section, the empty state with its action, the add FAB, each row's overflow menu and the indent. It
 * renders fake rows through the real scaffold; what is asserted is what is on screen and what a tap
 * does to the consumer's state, never that a callback was reached.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
class EntityListScreenTest {
    @get:Rule
    val compose = HostedComposeRule()

    private var density = 1f

    private companion object {
        val CLEARANCE = 120.dp
        const val WINDOW_HEIGHT = 851f
    }

    /** What the consumer saw: the labels of the actions invoked, and the Back and add taps. */
    private val invoked = mutableListOf<String>()

    private fun row(
        title: String,
        actions: List<String> = emptyList(),
        indent: Boolean = false,
    ) = EntityRow(
        key = title,
        title = title,
        supporting = "About $title",
        indent = indent,
        actions = actions.map { label -> RowAction(label) { invoked += "$label $title" } },
    )

    private fun show(
        active: List<EntityRow> = emptyList(),
        archived: List<EntityRow> = emptyList(),
        add: RowAction? = RowAction("Add account") { invoked += "add" },
        loaded: Boolean = true,
        header: (@Composable () -> Unit)? = null,
        onBack: (() -> Unit)? = { invoked += "back" },
        tabBarClearance: Dp = 0.dp,
        fontScale: Float = 1f,
    ) {
        compose.setContent {
            density = LocalDensity.current.density
            val snackbars = remember { SnackbarHostState() }
            PftTheme(ThemePrefs(dynamicColor = false)) {
                CompositionLocalProvider(
                    LocalTabBarClearance provides tabBarClearance,
                    LocalDensity provides Density(LocalDensity.current.density, fontScale),
                ) {
                    EntityListScreen(
                        title = "Accounts",
                        active = active,
                        archived = archived,
                        emptyMessage = "No accounts yet",
                        snackbarHost = { SnackbarHost(snackbars) },
                        onBack = onBack,
                        add = add,
                        loaded = loaded,
                        header = header,
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private fun SemanticsNodeInteraction.bounds(): Rect = fetchSemanticsNode().boundsInRoot

    private fun menuItems(): List<String> =
        compose
            .onAllNodes(hasAnyAncestor(isPopup()) and hasClickAction())
            .fetchSemanticsNodes()
            .map { node ->
                node.config
                    .getOrNull(SemanticsProperties.Text)
                    .orEmpty()
                    .joinToString("") { it.text }
            }

    @Test
    fun `active rows render in the order given, each with its title and supporting text`() {
        show(active = listOf(row("Everyday"), row("Savings"), row("Wallet")))

        val tops = listOf("Everyday", "Savings", "Wallet").map { compose.onNodeWithText(it).bounds().top }
        assertTrue("rows are not in order: $tops", tops == tops.sorted() && tops.toSet().size == 3)
        compose.onNodeWithText("About Savings").assertIsDisplayed()
    }

    @Test
    fun `archived rows sit under a collapsed Archived header that expands on tap and collapses again`() {
        show(active = listOf(row("Everyday")), archived = listOf(row("Old card"), row("Old wallet")))

        compose.onNodeWithText("Archived (2)").assertIsDisplayed()
        compose.onAllNodesWithText("Old card").assertCountEquals(0)

        compose.onNodeWithText("Archived (2)").performClick()
        compose.onNodeWithText("Old card").assertIsDisplayed()
        compose.onNodeWithText("Old wallet").assertIsDisplayed()
        val headerTop = compose.onNodeWithText("Archived (2)").bounds().top
        assertTrue(compose.onNodeWithText("Old card").bounds().top > headerTop)

        compose.onNodeWithText("Archived (2)").performClick()
        compose.onAllNodesWithText("Old card").assertCountEquals(0)
    }

    @Test
    fun `the Archived header says whether it is expanded`() {
        show(archived = listOf(row("Old card")))

        fun state() =
            compose
                .onNodeWithText("Archived (1)")
                .fetchSemanticsNode()
                .config
                .getOrNull(SemanticsProperties.StateDescription)

        state() shouldBe "Collapsed"
        compose.onNodeWithText("Archived (1)").performClick()
        state() shouldBe "Expanded"
    }

    @Test
    fun `while not loaded, neither the rows nor the empty state show, but the header and Back do`() {
        show(active = listOf(row("Everyday")), archived = listOf(row("Old card")), loaded = false)

        compose.onAllNodesWithText("Everyday").assertCountEquals(0)
        compose.onAllNodesWithText("Archived", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("No accounts yet").assertCountEquals(0)
        compose.onNodeWithContentDescription("Back").assertIsDisplayed()
    }

    @Test
    fun `while not loaded, an empty list does not flash the empty message`() {
        show(loaded = false)

        compose.onAllNodesWithText("No accounts yet").assertCountEquals(0)
        compose.onAllNodesWithText("Add account").assertCountEquals(0) // the empty state's button
    }

    @Test
    fun `a header slot shows above the rows`() {
        show(active = listOf(row("Everyday")), header = { Text("Kind switch") })

        val header = compose.onNodeWithText("Kind switch")
        header.assertIsDisplayed()
        assertTrue(header.bounds().bottom <= compose.onNodeWithText("Everyday").bounds().top)
    }

    @Test
    fun `a header slot shows before the first load and above the empty state`() {
        show(loaded = false, header = { Text("Kind switch") })
        compose.onNodeWithText("Kind switch").assertIsDisplayed()
        compose.onAllNodesWithText("No accounts yet").assertCountEquals(0)
    }

    @Test
    fun `a header slot stays above the empty state`() {
        show(header = { Text("Kind switch") })

        assertTrue(
            compose.onNodeWithText("Kind switch").bounds().bottom <=
                compose.onNodeWithText("No accounts yet").bounds().top,
        )
    }

    @Test
    fun `with archived rows only there is no empty state, just the header`() {
        show(archived = listOf(row("Old card")))

        compose.onAllNodesWithText("No accounts yet").assertCountEquals(0)
        compose.onNodeWithText("Archived (1)").assertIsDisplayed()
    }

    @Test
    fun `with no rows at all the empty message and its action show, and the action adds`() {
        show()

        compose.onNodeWithText("No accounts yet").assertIsDisplayed()
        compose.onNodeWithText("Add account").performClick()
        invoked shouldBe listOf("add")
        compose.onAllNodesWithText("Archived", substring = true).assertCountEquals(0)
    }

    @Test
    fun `the floating action button is labelled with the add label and adds`() {
        show(active = listOf(row("Everyday")))

        compose.onNodeWithContentDescription("Add account").assertIsDisplayed().performClick()
        invoked shouldBe listOf("add")
    }

    @Test
    fun `without an add action there is no floating action button and the empty state has no button`() {
        show(add = null)

        compose.onNodeWithText("No accounts yet").assertIsDisplayed()
        compose.onAllNodesWithContentDescription("Add account").assertCountEquals(0)
        compose.onAllNodesWithText("Add account").assertCountEquals(0)
    }

    @Test
    fun `a tab-root list has no Back button, because it is given no onBack`() {
        show(active = listOf(row("Everyday")), onBack = null)

        compose.onAllNodesWithContentDescription("Back").assertCountEquals(0)
        compose.onNodeWithText("Everyday").assertIsDisplayed()
    }

    @Test
    fun `the add button sits above the tab bar's clearance`() {
        show(active = listOf(row("Everyday")), tabBarClearance = CLEARANCE)

        val bottom = compose.onNodeWithContentDescription("Add account").bounds().bottom
        val barTop = (WINDOW_HEIGHT - CLEARANCE.value) * density
        assertTrue("the add button ends at $bottom, under the bar that starts at $barTop", bottom <= barTop)
    }

    @Test
    fun `without a tab bar the add button sits lower, in the clearance's place`() {
        show(active = listOf(row("Everyday")))

        val bottom = compose.onNodeWithContentDescription("Add account").bounds().bottom
        val barTop = (WINDOW_HEIGHT - CLEARANCE.value) * density
        assertTrue("the add button ends at $bottom, expected below $barTop", bottom > barTop)
    }

    @Test
    fun `with an add button the last row of a long list scrolls clear of the tab bar's clearance`() {
        assertLastRowClearsBar(RowAction("Add account") {})
    }

    @Test
    fun `without an add button the last row of a long list still scrolls clear of the clearance`() {
        assertLastRowClearsBar(add = null)
    }

    private fun assertLastRowClearsBar(add: RowAction?) {
        show(active = (1..30).map { row("Account $it") }, add = add, tabBarClearance = CLEARANCE)
        // Items: the one section, then the space below it; scrolling to the space brings the list to its end.
        compose.onNodeWithTag(HeaderTags.LIST).performScrollToIndex(1)
        compose.waitForIdle()

        val bottom = compose.onNodeWithText("Account 30").bounds().bottom
        val barTop = (WINDOW_HEIGHT - CLEARANCE.value) * density
        assertTrue("the last row ends at $bottom, under the bar that starts at $barTop", bottom <= barTop)
    }

    @Test
    fun `Back is a labelled header button and goes back`() {
        show()

        compose.onNodeWithContentDescription("Back").performClick()
        invoked shouldBe listOf("back")
    }

    @Test
    fun `a row's overflow menu lists exactly its actions and invokes the chosen one`() {
        show(active = listOf(row("Everyday", actions = listOf("Archive", "Delete")), row("Savings")))

        compose.onNodeWithContentDescription("Actions for Everyday").performClick()
        menuItems() shouldBe listOf("Archive", "Delete")

        compose.onNodeWithText("Delete").performClick()
        invoked shouldBe listOf("Delete Everyday")
        menuItems() shouldBe emptyList()
    }

    @Test
    fun `a row with no actions has no overflow button`() {
        show(active = listOf(row("Everyday", actions = listOf("Archive")), row("Savings")))

        compose.onAllNodesWithContentDescription("Actions for Everyday").assertCountEquals(1)
        compose.onAllNodesWithContentDescription("Actions for Savings").assertCountEquals(0)
    }

    @Test
    fun `an archived row's menu works after the section is expanded`() {
        show(archived = listOf(row("Old card", actions = listOf("Unarchive"))))

        compose.onNodeWithText("Archived (1)").performClick()
        compose.onNodeWithContentDescription("Actions for Old card").performClick()
        compose.onNodeWithText("Unarchive").performClick()
        invoked shouldBe listOf("Unarchive Old card")
    }

    @Test
    fun `an indented row starts further from the start edge than its parent by the indent step`() {
        show(active = listOf(row("Food"), row("Groceries", indent = true)))

        // The title text's own node: a row's merged node spans the whole row, padding included.
        fun titleLeft(title: String) = compose.onNodeWithText(title, useUnmergedTree = true).bounds().left
        val step = titleLeft("Groceries") - titleLeft("Food")
        // The indent is the 24dp spacing step.
        assertTrue("indent was ${step / density}dp", Math.abs(step - 24f * density) < 1f)
    }

    @Test
    fun `a row's glyph is described by the row's own label, not by repeating the title`() {
        compose.setContent {
            val snackbars = remember { SnackbarHostState() }
            PftTheme(ThemePrefs(dynamicColor = false)) {
                EntityListScreen(
                    title = "Accounts",
                    active =
                        listOf(
                            EntityRow(
                                key = "a",
                                title = "Everyday",
                                glyph = RowGlyph(GlyphSource.Symbol(PftSymbol.ACCOUNT_BALANCE), "blue", "Bank"),
                            ),
                        ),
                    archived = emptyList(),
                    emptyMessage = "No accounts yet",
                    snackbarHost = { SnackbarHost(snackbars) },
                    onBack = {},
                )
            }
        }

        compose.onAllNodesWithContentDescription("Bank").assertCountEquals(1)
        compose.onNodeWithText("Everyday").assertIsDisplayed()
    }

    @Test
    fun `a row glyph with no label is decorative, so the title is the only thing that speaks the name`() {
        compose.setContent {
            val snackbars = remember { SnackbarHostState() }
            PftTheme(ThemePrefs(dynamicColor = false)) {
                EntityListScreen(
                    title = "Categories",
                    active =
                        listOf(
                            EntityRow(
                                key = "a",
                                title = "Groceries",
                                glyph = RowGlyph(GlyphSource.Symbol(PftSymbol.ACCOUNT_BALANCE), "coral", null),
                            ),
                        ),
                    archived = emptyList(),
                    emptyMessage = "No categories yet",
                    snackbarHost = { SnackbarHost(snackbars) },
                    onBack = {},
                )
            }
        }

        // Unmerged tree: the badge is not an image and has no description.
        compose.onAllNodesWithContentDescription("Groceries", useUnmergedTree = true).assertCountEquals(0)
        val images =
            compose
                .onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Image), useUnmergedTree = true)
                .fetchSemanticsNodes()
                .flatMap { it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }
        assertEquals(listOf("Back"), images)
        compose.onNodeWithText("Groceries").assertIsDisplayed()
    }

    // --- the progress meter slot (D4a, BD10) ---------------------------------------------------

    private val meterLabel = "64% used, 7% unverified, alert at 80%"

    private fun meterRow(
        title: String,
        supporting: String? = "of ₹8,000.00 · ₹2,880.00 left",
        trailing: RowAmount? = null,
        onClick: (() -> Unit)? = null,
        progress: ProgressMeterModel? = ProgressMeterModel(6_400, 700, 8_000, MoneyTone.Positive, meterLabel),
    ) = EntityRow(
        key = title,
        title = title,
        supporting = supporting,
        onClick = onClick,
        trailing = trailing,
        progress = progress,
    )

    private fun meterBounds(): Rect = compose.onNodeWithTag(ProgressMeterTags.ROOT, true).bounds()

    @Test
    fun `a row with progress draws the meter under its supporting line`() {
        show(active = listOf(meterRow("Groceries")))

        val supporting = compose.onNodeWithText("of ₹8,000.00 · ₹2,880.00 left", useUnmergedTree = true).bounds()
        val meter = meterBounds()
        assertTrue(
            "meter ${meter.top} is not under the supporting line's bottom ${supporting.bottom}",
            meter.top >= supporting.bottom,
        )
        assertEquals("meter and supporting text share the start edge", supporting.left, meter.left, 1f)
    }

    @Test
    fun `a row with progress speaks the label once, whether the row is tappable or not`() {
        show(active = listOf(meterRow("Groceries"), meterRow("Dining", onClick = {})))

        compose.onAllNodesWithContentDescription(meterLabel, useUnmergedTree = true).assertCountEquals(2)
        val spoken =
            compose
                .onAllNodes(SemanticsMatcher("says the label") { it.contentDescriptions().contains(meterLabel) })
                .fetchSemanticsNodes()
        assertEquals("one merged node per row", 2, spoken.size)
        spoken.forEach { node ->
            assertEquals(1, node.contentDescriptions().count { it == meterLabel })
        }
    }

    private fun SemanticsNode.contentDescriptions() = config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()

    @Test
    fun `the row's own text does not repeat the label`() {
        show(active = listOf(meterRow("Groceries", onClick = {})))

        compose.onAllNodesWithText(meterLabel, substring = true, useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun `a row without progress is unchanged, with no meter, and shorter than the same row with one`() {
        show(active = listOf(meterRow("Groceries", progress = null), meterRow("Dining")))

        compose.onAllNodesWithTag(ProgressMeterTags.ROOT, useUnmergedTree = true).assertCountEquals(1)
        val rows = compose.onAllNodesWithTag(GroupedSectionTags.ROW)
        val without = rows[0].bounds().height
        val with = rows[1].bounds().height
        assertTrue("row with a meter ($with) is not taller than without ($without)", with > without)
        assertTrue("the meter belongs to the second row", meterBounds().top >= rows[1].bounds().top)
    }

    @Test
    fun `a row with progress but no supporting line still draws the meter`() {
        show(active = listOf(meterRow("Groceries", supporting = null)))

        compose.onAllNodesWithTag(ProgressMeterTags.ROOT, useUnmergedTree = true).assertCountEquals(1)
        assertTrue(meterBounds().top >= compose.onNodeWithText("Groceries", useUnmergedTree = true).bounds().bottom)
    }

    @Test
    fun `at 200 percent text the meter sits under the stacked figure`() {
        show(
            active =
                listOf(
                    meterRow(
                        "Groceries",
                        trailing = RowAmount(Paise(288_000), MoneySemantic.Budget(BudgetState.UNDER)),
                    ),
                ),
            fontScale = 2f,
        )

        val figure = compose.onNodeWithContentDescription("Under budget, ₹2,880.00").bounds()
        assertTrue(
            "meter ${meterBounds().top} is above the figure's bottom ${figure.bottom}",
            meterBounds().top >= figure.bottom,
        )
        compose.onAllNodesWithContentDescription(meterLabel, useUnmergedTree = true).assertCountEquals(1)
    }

    @Test
    fun `a progress meter fills the row's text column and never passes the row`() {
        show(active = listOf(meterRow("Groceries")))

        val row = compose.onAllNodesWithTag(GroupedSectionTags.ROW)[0].bounds()
        val meter = meterBounds()
        assertTrue("meter ${meter.right} passes the row's end ${row.right}", meter.right <= row.right)
        assertTrue("meter starts at ${meter.left} before the row's ${row.left}", meter.left >= row.left)
    }
}
