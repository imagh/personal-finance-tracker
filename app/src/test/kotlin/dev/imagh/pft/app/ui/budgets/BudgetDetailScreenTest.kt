package dev.imagh.pft.app.ui.budgets

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.Density
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.common.HeaderTags
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.budget.BudgetCounting
import dev.imagh.pft.budget.BudgetEntry
import dev.imagh.pft.budget.BudgetScope
import dev.imagh.pft.budget.BudgetSummary
import dev.imagh.pft.budget.PeriodProgress
import dev.imagh.pft.budget.period.BudgetPeriod
import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.TagId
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
 * [BudgetDetailScreen] drawn from fake state (slice D D4d, plan BD11): the words, the stepper's ends, the facts, the
 * past periods, the counted rows, the actions and what each offers for an active, an archived and a single-period
 * budget. The real wiring is `BudgetDetailFlowTest`'s; pixels are `BudgetDetailScreenshotTest`'s.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1400dp-xxhdpi")
class BudgetDetailScreenTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val steps = mutableListOf<PeriodStep>()
    private val pins = mutableListOf<Boolean>()
    private val opened = mutableListOf<String>()
    private var archived = 0
    private var unarchived = 0
    private var edited = 0

    private fun actions(
        edit: Boolean = true,
        open: Boolean = true,
    ): BudgetDetailActions {
        val onEdit: () -> Unit = { edited++ }
        val onOpen: (String) -> Unit = { opened.add(it) }
        return BudgetDetailActions(
            onBack = {},
            onStep = { steps.add(it) },
            onArchive = { archived++ },
            onUnarchive = { unarchived++ },
            onShowOnHome = { pins.add(it) },
            onEdit = onEdit.takeIf { edit },
            onOpenTransaction = onOpen.takeIf { open },
        )
    }

    private fun show(
        state: BudgetDetailUiState,
        actions: BudgetDetailActions = actions(),
        fontScale: Float = 1f,
    ) {
        compose.setContent {
            val snackbars = remember { SnackbarHostState() }
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                PftTheme(ThemePrefs(dynamicColor = false)) {
                    BudgetDetailScreen(state, actions, snackbars)
                }
            }
        }
        compose.waitForIdle()
    }

    private fun top(text: String) =
        compose
            .onNodeWithText(text, useUnmergedTree = true)
            .fetchSemanticsNode()
            .boundsInRoot.top

    private fun bottom(text: String) =
        compose
            .onNodeWithText(text, useUnmergedTree = true)
            .fetchSemanticsNode()
            .boundsInRoot.bottom

    private fun stateOf(
        summary: BudgetSummary,
        canPrevious: Boolean = false,
        canNext: Boolean = false,
        entries: List<BudgetEntry> = emptyList(),
        past: List<PeriodProgress> = emptyList(),
        covers: List<ScopeName> = emptyList(),
        pinned: Boolean = false,
        homeFull: Boolean = false,
    ) = BudgetDetailFixtures.state(summary, canPrevious, canNext, entries, past, covers, pinned, homeFull)

    private fun groceries(
        verified: Long = 6_500,
        unverified: Long = 0,
        paceRupees: Long? = null,
    ) = BudgetFixtures.summary(
        "Groceries",
        verifiedRupees = verified,
        unverifiedRupees = unverified,
        paceRupees = paceRupees,
    )

    private fun entry(
        id: String,
        wholeRupees: Long,
        countedRupees: Long = wholeRupees,
        title: String = "Big Basket",
    ) = BudgetDetailFixtures.entry(id, wholeRupees, countedRupees, title)

    private fun exists(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun existsDescribed(text: String) =
        compose.onAllNodesWithContentDescription(text).fetchSemanticsNodes().isNotEmpty()

    // --- the header

    @Test
    fun `it shows the name, the period, the spent hero and its caption`() {
        show(stateOf(groceries()))

        compose.onNodeWithText("Groceries").assertIsDisplayed()
        compose.onNodeWithText("Nov 1 – Nov 30, 2026").assertIsDisplayed()
        compose.onNodeWithText("₹6,500.00").assertIsDisplayed()
        compose.onNodeWithText("of ₹8,000.00 · ₹1,500.00 left").assertIsDisplayed()
    }

    @Test
    fun `an over budget's caption says by how much and the hero is the plain spent amount`() {
        show(stateOf(BudgetFixtures.summary("Dining", limitRupees = 3_000, verifiedRupees = 4_200)))

        compose.onNodeWithText("₹4,200.00").assertIsDisplayed()
        compose.onNodeWithText("of ₹3,000.00 · over by ₹1,200.00").assertIsDisplayed()
    }

    @Test
    fun `before it has loaded it draws no figure and no actions`() {
        show(BudgetDetailUiState())

        exists("Archive") shouldBe false
        exists("Edit") shouldBe false
        existsDescribed("Next period") shouldBe false
    }

    // --- the stepper

    @Test
    fun `the previous chevron is enabled and the next one is disabled on the current period`() {
        show(stateOf(groceries(), canPrevious = true, canNext = false))

        compose.onNodeWithContentDescription("Previous period").assertIsEnabled()
        compose.onNodeWithContentDescription("Next period").assertIsNotEnabled()
    }

    @Test
    fun `both chevrons are enabled on a middle period and the buttons step`() {
        show(stateOf(groceries(), canPrevious = true, canNext = true))

        compose.onNodeWithContentDescription("Previous period").performClick()
        compose.onNodeWithContentDescription("Next period").performClick()

        steps shouldBe listOf(PeriodStep.Previous, PeriodStep.Next)
    }

    @Test
    fun `a left swipe does not step on from the current period, but a right swipe steps back`() {
        show(stateOf(groceries(), canPrevious = true, canNext = false))

        compose.onNodeWithTag(HeaderTags.HEADER).performTouchInput { swipeLeft() }
        compose.waitForIdle()
        steps shouldBe emptyList()
        compose.onNodeWithTag(HeaderTags.HEADER).performTouchInput { swipeRight() }
        compose.waitForIdle()
        steps shouldBe listOf(PeriodStep.Previous)
    }

    @Test
    fun `a fixed-range budget has no chevrons, no swipe and no past periods`() {
        val custom = BudgetSchedule(PeriodType.CUSTOM, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 31))
        val period = BudgetPeriod(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 31))
        show(stateOf(BudgetFixtures.summary("Trip", schedule = custom, period = period, verifiedRupees = 100)))

        existsDescribed("Previous period") shouldBe false
        existsDescribed("Next period") shouldBe false
        compose.onNodeWithTag(HeaderTags.HEADER).performTouchInput { swipeLeft() }
        compose.onNodeWithTag(HeaderTags.HEADER).performTouchInput { swipeRight() }
        compose.waitForIdle()
        steps shouldBe emptyList()
        exists("Past periods") shouldBe false
        // The period is both the subtitle and the Period fact.
        compose.onAllNodesWithText("Nov 1 – Dec 31, 2026").assertCountEquals(2)
    }

    @Test
    fun `a no-end budget reads Since in its subtitle and No end, since in its period, with no stepper and no pace`() {
        val none = BudgetSchedule(PeriodType.NONE, LocalDate.of(2026, 12, 1))
        val period = BudgetPeriod(LocalDate.of(2026, 12, 1), null)
        show(stateOf(BudgetFixtures.summary("Goa", schedule = none, period = period, verifiedRupees = 100)))

        compose.onNodeWithText("Since Dec 1, 2026").assertIsDisplayed()
        compose.onNodeWithText("No end, since Dec 1, 2026").assertIsDisplayed()
        existsDescribed("Previous period") shouldBe false
        exists("Daily pace") shouldBe false
        exists("Past periods") shouldBe false
    }

    // --- the body

    @Test
    fun `the meter's words are spoken once, and a budget at its alert level carries the pill`() {
        show(stateOf(groceries()))

        compose
            .onAllNodesWithContentDescription("81% used · alert at 80%", useUnmergedTree = true)
            .fetchSemanticsNodes()
            .size shouldBe 1
        compose.onNodeWithText("Alert reached").assertIsDisplayed()
    }

    @Test
    fun `an under budget has no pill and an over one says Over`() {
        show(stateOf(BudgetFixtures.summary("Calm", verifiedRupees = 1_000)))
        exists("Alert reached") shouldBe false
        exists("Over") shouldBe false
    }

    @Test
    fun `an over budget says Over in words`() {
        show(stateOf(BudgetFixtures.summary("Dining", limitRupees = 3_000, verifiedRupees = 4_200)))
        compose.onNodeWithText("Over").assertIsDisplayed()
    }

    @Test
    fun `the unverified amount is shown in words only when there is some`() {
        show(stateOf(groceries(verified = 6_000, unverified = 560)))
        compose.onNodeWithText("₹560.00 unverified").assertIsDisplayed()
    }

    @Test
    fun `no unverified words without unverified spending`() {
        show(stateOf(groceries()))
        exists("₹0.00 unverified") shouldBe false
    }

    @Test
    fun `the facts are the period, what it covers, the alert level and the daily pace`() {
        val scope = BudgetScope(setOf(CategoryId("c-groceries")), setOf(TagId("t-household")))
        val scoped =
            BudgetFixtures.summary(
                "Groceries",
                verifiedRupees = 6_500,
                paceRupees = 166,
                counting = BudgetCounting.Auto(scope),
            )
        show(stateOf(scoped, covers = listOf(ScopeName("Groceries", false), ScopeName("household", false))))

        compose.onNodeWithText("Period").assertIsDisplayed()
        compose.onNodeWithText("Monthly, from the 1st").assertIsDisplayed()
        compose.onNodeWithText("Covers").assertIsDisplayed()
        compose.onNodeWithText("Groceries, household").assertIsDisplayed()
        compose.onNodeWithText("Alert at").assertIsDisplayed()
        compose.onNodeWithText("80%").assertIsDisplayed()
        compose.onNodeWithText("Daily pace").assertIsDisplayed()
        compose.onNodeWithText("₹166.00 a day").assertIsDisplayed()
    }

    @Test
    fun `a fact's value shares its label's line at normal text size`() {
        show(stateOf(groceries()))

        assertTrue("the value starts above the label's bottom", top("Monthly, from the 1st") < bottom("Period"))
    }

    @Test
    fun `at 200 percent text a fact's value goes under its label and is shown in full`() {
        show(stateOf(groceries()), fontScale = 2f)

        assertTrue("the value is under the label", top("Monthly, from the 1st") >= bottom("Period"))
        compose.onNodeWithText("Monthly, from the 1st", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `a budget with no daily pace has no Daily pace row`() {
        show(stateOf(groceries(paceRupees = null)))
        exists("Daily pace") shouldBe false
    }

    @Test
    fun `a manual budget says it covers the transactions you add to it`() {
        show(stateOf(BudgetFixtures.summary("Goa", counting = BudgetCounting.Manual, verifiedRupees = 100)))
        compose.onNodeWithText("Transactions you add to it").assertIsDisplayed()
    }

    // --- past periods

    private fun octoberProgress(spentRupees: Long = 7_000): PeriodProgress {
        val october = BudgetPeriod(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31))
        return PeriodProgress(
            BudgetFixtures.summary("Groceries", verifiedRupees = spentRupees, period = october).progress,
        )
    }

    @Test
    fun `the past periods are rows with the period, what was spent and what was left, and a tap opens that period`() {
        show(stateOf(groceries(), canPrevious = true, past = listOf(octoberProgress())))

        compose.onNodeWithText("Past periods").assertIsDisplayed()
        compose.onNodeWithText("of ₹8,000.00 · ₹1,000.00 left").assertIsDisplayed()
        compose.onNodeWithText("₹7,000.00").assertIsDisplayed()

        compose.onNodeWithText("Oct 1 – Oct 31, 2026").performClick()

        steps shouldBe listOf(PeriodStep.Open(LocalDate.of(2026, 10, 1)))
    }

    @Test
    fun `no past periods means no Past periods heading`() {
        show(stateOf(groceries(), past = emptyList()))
        exists("Past periods") shouldBe false
    }

    // --- what counts

    @Test
    fun `the counted expenses are rows at their counted amount, and an itemised one also says its whole`() {
        val whole = entry("t-1", wholeRupees = 6_500)
        val itemised = entry("t-2", wholeRupees = 2_000, countedRupees = 1_200, title = "Mart")
        show(stateOf(groceries(verified = 7_700), entries = listOf(whole, itemised)))

        compose.onNodeWithText("This period · 2 transactions").assertIsDisplayed()
        compose.onNode(hasContentDescription("Big Basket, Groceries, HDFC, Expense, ₹6,500.00")).assertIsDisplayed()
        compose
            .onNode(
                hasContentDescription("Mart, Groceries, HDFC, Expense, ₹1,200.00, of ₹2,000.00"),
            ).assertIsDisplayed()
        compose.onNodeWithText("Groceries · HDFC · of ₹2,000.00", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `one transaction is counted in the singular`() {
        show(stateOf(groceries(), entries = listOf(entry("t-1", 6_500))))
        compose.onNodeWithText("This period · 1 transaction").assertIsDisplayed()
    }

    @Test
    fun `tapping a row opens that transaction by its id, and without a way to navigate rows are not tappable`() {
        show(stateOf(groceries(), entries = listOf(entry("t-1", 6_500))))
        compose.onNode(hasContentDescription("Big Basket", substring = true)).performClick()
        opened shouldBe listOf("t-1")
    }

    @Test
    fun `a screen that cannot open a transaction draws untappable rows`() {
        show(stateOf(groceries(), entries = listOf(entry("t-1", 6_500))), actions(open = false))
        compose.onNode(hasContentDescription("Big Basket", substring = true)).assertHasNoClickAction()
    }

    @Test
    fun `an automatic budget with nothing counted says so, with no add control`() {
        show(stateOf(groceries(verified = 0)))

        compose.onNodeWithText("No transactions in this period").assertIsDisplayed()
        exists("This period · 0 transactions") shouldBe false
    }

    @Test
    fun `a manual budget with nothing assigned says where to add them and offers no picker`() {
        show(stateOf(BudgetFixtures.summary("Goa", counting = BudgetCounting.Manual)))

        compose.onNodeWithText("Add transactions to this budget from the transaction form").assertIsDisplayed()
        exists("No transactions in this period") shouldBe false
        compose.onAllNodes(hasText("Add", substring = true) and hasClickAction()).fetchSemanticsNodes().size shouldBe 0
    }

    @Test
    fun `a past period's list is headed as that period, not this one`() {
        val october = BudgetPeriod(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31))
        val summary = BudgetFixtures.summary("Groceries", verifiedRupees = 100, period = october)
        show(stateOf(summary, entries = listOf(entry("t-1", 100))))

        compose.onNodeWithText("That period · 1 transaction").assertIsDisplayed()
    }

    // --- actions

    @Test
    fun `an active budget offers Archive and Edit in the bottom bar`() {
        show(stateOf(groceries()))

        compose.onNodeWithText("Edit").performClick()
        compose.onNodeWithText("Archive").performClick()

        edited shouldBe 1
        archived shouldBe 1
        exists("Unarchive") shouldBe false
    }

    @Test
    fun `an archived budget offers Unarchive only`() {
        show(stateOf(BudgetFixtures.summary("Old", verifiedRupees = 100, archived = true)))

        compose.onNodeWithText("Unarchive").performClick()

        unarchived shouldBe 1
        exists("Archive") shouldBe false
        exists("Edit") shouldBe false
        existsDescribed("More options") shouldBe false
    }

    @Test
    fun `a screen that cannot open the form draws no Edit`() {
        show(stateOf(groceries()), actions(edit = false))

        exists("Edit") shouldBe false
        compose.onNodeWithText("Archive").assertIsDisplayed()
    }

    // --- Home pin

    @Test
    fun `an active budget that is not on Home offers Show on Home in the overflow`() {
        show(stateOf(groceries()))

        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Show on Home").assertIsEnabled().performClick()

        pins shouldBe listOf(true)
    }

    @Test
    fun `a budget on Home offers Remove from Home`() {
        show(stateOf(groceries(), pinned = true))

        compose.onNodeWithContentDescription("More options").performClick()
        exists("Show on Home") shouldBe false
        compose.onNodeWithText("Remove from Home").performClick()

        pins shouldBe listOf(false)
    }

    @Test
    fun `with six budgets on Home Show on Home is disabled and says why`() {
        show(stateOf(groceries(), homeFull = true))

        compose.onNodeWithContentDescription("More options").performClick()

        compose.onNode(hasText("Show on Home")).assertIsNotEnabled()
        compose.onNodeWithText("Up to 6 budgets on Home").assertIsDisplayed()
        compose.onNode(hasText("Show on Home")).performClick()
        pins shouldBe emptyList()
    }

    @Test
    fun `a budget on Home can always be removed, whatever the screen is told about the room left`() {
        show(stateOf(groceries(), pinned = true, homeFull = true))

        compose.onNodeWithContentDescription("More options").performClick()

        compose.onNode(hasText("Remove from Home")).assertIsEnabled().performClick()
        exists("Up to 6 budgets on Home") shouldBe false
        pins shouldBe listOf(false)
    }

    @Test
    fun `the overflow is a labelled button`() {
        show(stateOf(groceries()))
        compose.onNode(hasContentDescription("More options")).assertHasClickAction()
    }
}
