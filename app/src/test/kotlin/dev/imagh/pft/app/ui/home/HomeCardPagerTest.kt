package dev.imagh.pft.app.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.common.MoneyTone
import dev.imagh.pft.app.ui.common.ProgressMeterModel
import dev.imagh.pft.app.ui.common.ProgressMeterTags
import dev.imagh.pft.app.ui.common.assertShownInFull
import dev.imagh.pft.app.ui.common.layoutResult
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.money.Paise
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * [HomeCardPager] (plan D4f, BD17) as a screen reader and a finger meet it: each budget page is one node with one
 * description and a position, the pager's Next and Previous card actions move it, the dots say nothing, the pages are
 * all as tall as the tallest, and at 320dp and 200% font a page keeps its hero and its meter. Fake data only; pixels
 * are the goldens' job.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
class HomeCardPagerTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val opened = mutableListOf<BudgetId>()
    private var density = 1f
    private var budgets by
        mutableStateOf(listOf(page("b-1", "Groceries", "November"), page("b-2", "Goa trip", "no end")))

    private fun page(
        id: String,
        name: String,
        period: String,
        title: String = "$name · $period",
        standing: String = "₹2,900.00 left · 5 days left",
    ) = BudgetCardModel(
        budgetId = BudgetId(id),
        title = title,
        spent = Paise(510_000),
        limit = "of ₹8,000.00",
        meter = ProgressMeterModel(6_375, 0, 8_000, MoneyTone.Neutral, "63% used · alert at 80%"),
        standing = standing,
        description = "$name, $period: ₹5,100.00 of ₹8,000.00, 63%, ${standing.replace(" · ", ", ")}",
    )

    private val month = BalanceCardModel("Household · November", Paise(4_825_040), Paise(12_000_000))

    private fun show(
        fontScale: Float = 1f,
        widthDp: Int = 393,
    ) {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                PftTheme(ThemePrefs(dynamicColor = false)) {
                    density = LocalDensity.current.density
                    Box(Modifier.width(widthDp.dp)) { HomeCardPager(month, budgets, onOpenBudget = { opened += it }) }
                }
            }
        }
    }

    private fun pageNode(index: Int) = compose.onNodeWithTag(HomeCardTags.page(index))

    private fun SemanticsNode.actionLabels(): List<String> =
        config.getOrNull(SemanticsActions.CustomActions).orEmpty().map { it.label }

    private fun perform(
        index: Int,
        label: String,
    ) {
        val action =
            pageNode(index)
                .fetchSemanticsNode()
                .config[SemanticsActions.CustomActions]
                .single { it.label == label }
        compose.runOnUiThread { assertTrue(action.action()) }
        compose.waitForIdle()
    }

    @Test
    fun `a budget page is one node whose description says what it shows, and its parts are not read again`() {
        show()
        perform(0, "Next card")

        val spoken = "Groceries, November: ₹5,100.00 of ₹8,000.00, 63%, ₹2,900.00 left, 5 days left"
        pageNode(1).assert(hasContentDescription(spoken))
        // The parts of the page are cleared into that one description: not a node of their own for a screen reader.
        compose.onAllNodesWithText("Groceries · November").assertCountEquals(0)
        compose.onAllNodesWithText("₹2,900.00 left · 5 days left").assertCountEquals(0)
    }

    @Test
    fun `a budget page is a button that opens its own budget`() {
        show()
        perform(0, "Next card")

        assertEquals(Role.Button, pageNode(1).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Role))
        pageNode(1).performClick()

        assertEquals(listOf(BudgetId("b-1")), opened)
    }

    @Test
    fun `every page says where it is, the month card too`() {
        show()
        assertEquals("Card 1 of 3", pageNode(0).fetchSemanticsNode().config[SemanticsProperties.StateDescription])

        perform(0, "Next card")
        assertEquals("Card 2 of 3", pageNode(1).fetchSemanticsNode().config[SemanticsProperties.StateDescription])

        perform(1, "Next card")
        assertEquals("Card 3 of 3", pageNode(2).fetchSemanticsNode().config[SemanticsProperties.StateDescription])
    }

    @Test
    fun `Next card and Previous card move the pager, and only where there is somewhere to go`() {
        show()
        assertEquals(listOf("Next card"), pageNode(0).fetchSemanticsNode().actionLabels())
        pageNode(0).assertIsDisplayed()

        perform(0, "Next card")
        assertEquals(listOf("Next card", "Previous card"), pageNode(1).fetchSemanticsNode().actionLabels())
        pageNode(1).assertIsDisplayed()
        pageNode(0).assertIsNotDisplayed()

        perform(1, "Next card")
        assertEquals(listOf("Previous card"), pageNode(2).fetchSemanticsNode().actionLabels())
        pageNode(2).assertIsDisplayed()

        perform(2, "Previous card")
        pageNode(1).assertIsDisplayed()
        perform(1, "Previous card")
        pageNode(0).assertIsDisplayed()
    }

    @Test
    fun `the dots are decoration, they say nothing and have nothing under them`() {
        show()

        val dots = compose.onNodeWithTag(HomeCardTags.INDICATOR).fetchSemanticsNode()

        assertEquals(setOf("TestTag"), dots.config.map { it.key.name }.toSet())
        assertEquals(emptyList<SemanticsNode>(), dots.children)
    }

    @Test
    fun `the month page keeps its own words and is there once`() {
        show()

        compose.onAllNodesWithText("Household · November").assertCountEquals(1)
        compose.onAllNodesWithText("Spent this month").assertCountEquals(1)
    }

    @Test
    fun `every page is as tall as the tallest, whichever page is the tallest`() {
        val tall = "Goa trip · a title long enough to wrap onto several lines on a narrow card"
        budgets = listOf(page("b-1", "Groceries", "November"), page("b-2", "Goa trip", "x", title = tall))
        show(widthDp = 320)
        val pagerBottom =
            compose
                .onNodeWithTag(HomeCardTags.PAGER)
                .fetchSemanticsNode()
                .boundsInRoot.bottom
        val monthBottom = pageNode(0).fetchSemanticsNode().boundsInRoot.bottom

        perform(0, "Next card")
        val shortBottom = pageNode(1).fetchSemanticsNode().boundsInRoot.bottom
        perform(1, "Next card")
        val wrapped = pageNode(2).fetchSemanticsNode()

        // Every page ends where the pager ends, so each is as tall as the one that wraps (the tallest here).
        assertEquals("the month page", pagerBottom, monthBottom, 0.5f)
        assertEquals("a short budget page", pagerBottom, shortBottom, 0.5f)
        assertEquals("the budget page that wraps", pagerBottom, wrapped.boundsInRoot.bottom, 0.5f)
        // ...and that page's own text, which wraps, is whole inside it.
        val inPager = hasAnyAncestor(hasTestTag(HomeCardTags.PAGER))
        val title = compose.onNode(hasText(tall) and inPager, useUnmergedTree = true)
        val titleBottom = title.fetchSemanticsNode().boundsInRoot.bottom
        assertTrue("the wrapped title ends inside the pager", titleBottom <= pagerBottom)
        assertTrue("the title wrapped", title.fetchSemanticsNode().size.height > wrapped.size.height / 6)
    }

    @Test
    fun `the pager is exactly as tall as one page, not the tallest page plus the dots under it`() {
        show()
        val pager =
            compose
                .onNodeWithTag(HomeCardTags.PAGER)
                .fetchSemanticsNode()
                .size.height
        val onPage = pageNode(0).fetchSemanticsNode().size.height

        assertEquals(onPage, pager)
    }

    @Test
    fun `at 320dp and 200 percent font each page keeps its hero and its meter`() {
        show(fontScale = 2f, widthDp = 320)
        compose.onNode(hasText("₹1,20,000.00", substring = true)).assertIsDisplayed()

        perform(0, "Next card")

        // The page's parts are cleared for a screen reader but still drawn: look at the ones inside the pager.
        val inPager = hasAnyAncestor(hasTestTag(HomeCardTags.PAGER))
        val page = pageNode(1).fetchSemanticsNode().boundsInRoot
        val meter = compose.onNode(hasTestTag(ProgressMeterTags.ROOT) and inPager, useUnmergedTree = true)
        val hero = compose.onNode(hasText("₹5,100.00", substring = true) and inPager, useUnmergedTree = true)
        meter.assertIsDisplayed()
        val heroBounds = hero.fetchSemanticsNode().boundsInRoot
        val inside = heroBounds.left >= page.left && heroBounds.right <= page.right
        assertTrue("the hero is inside its page: $heroBounds in $page", inside)
        assertTrue("the meter is inside its page", meter.fetchSemanticsNode().boundsInRoot.bottom <= page.bottom)
        hero.fetchSemanticsNode().layoutResult().assertShownInFull("at 320dp and 200%")
    }
}
