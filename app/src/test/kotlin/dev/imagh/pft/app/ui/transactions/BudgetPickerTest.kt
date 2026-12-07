package dev.imagh.pft.app.ui.transactions

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.filter
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso
import dev.imagh.pft.app.log.SafeLog
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.budget.Budget
import dev.imagh.pft.budget.BudgetCounting
import dev.imagh.pft.budget.BudgetDraft
import dev.imagh.pft.budget.BudgetLists
import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.money.Paise
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLog
import java.time.LocalDate

/**
 * [BudgetPicker] fed by the real `BudgetService` over in-memory Room, as the transaction form's ViewModel does:
 * which budgets are offered, that the cells are one group of checkboxes, how toggling and Done behave, the rule
 * that a budget already chosen stays visible (archived, or outside the transaction's dates) and removable, and the
 * empty state. The world is 15 Nov 2026: Goa trip (monthly from 1 Nov) and Wedding (no end, from 1 Oct) can take
 * the transaction; Future (from 1 Dec) is active but outside its dates; Old is archived; Groceries cap counts by
 * scope, so a transaction can never be assigned to it.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1400dp-xxhdpi")
class BudgetPickerTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val database = TestDatabase.create()
    private val kit = RoomTestKit(database)

    private var open by mutableStateOf(true)
    private val done = mutableListOf<Set<BudgetId>>()
    private var dismissals = 0

    @After
    fun closeDatabase() = database.close()

    private fun <T> blocking(block: suspend () -> T): T = runBlocking { block() }

    private val nov15 = LocalDate.of(2026, 11, 15)

    private fun make(
        name: String,
        schedule: BudgetSchedule = BudgetSchedule(PeriodType.MONTHLY, LocalDate.of(2026, 11, 1)),
        counting: BudgetCounting = BudgetCounting.Manual,
    ): Budget = blocking { kit.budgets.create(BudgetDraft(name, schedule, Paise(1_000_000), counting)) }

    /** What the form reads: the budgets offered for 15 Nov and every live one. */
    private class World(
        val offered: List<Budget>,
        val lists: BudgetLists,
    ) {
        fun id(name: String): BudgetId = (lists.active + lists.archived).single { it.name == name }.meta.id
    }

    private fun seed(): World {
        blocking { kit.initialise() }
        make("Goa trip")
        make("Wedding", BudgetSchedule(PeriodType.NONE, LocalDate.of(2026, 10, 1)))
        make("Future", BudgetSchedule(PeriodType.MONTHLY, LocalDate.of(2026, 12, 1)))
        make("Groceries cap", counting = BudgetCounting.Auto())
        val old = make("Old")
        val gone = make("Gone")
        blocking {
            kit.budgets.archive(old.meta.id)
            kit.budgets.delete(gone.meta.id)
        }
        return blocking { World(kit.budgets.assignable(nov15), kit.budgets.lists()) }
    }

    private fun show(
        world: World,
        selected: Set<BudgetId> = emptySet(),
    ) = compose.setContent {
        PftTheme(ThemePrefs(dynamicColor = false)) {
            if (open) {
                BudgetPicker(
                    offered = world.offered,
                    lists = world.lists,
                    selected = selected,
                    onDone = { done += it },
                    onDismiss = {
                        dismissals++
                        open = false
                    },
                )
            }
        }
    }

    /** The name of each cell, left to right and top to bottom (the first text of its merged node). */
    private fun cellNames(): List<String> =
        compose
            .onAllNodes(isSelectable())
            .fetchSemanticsNodes()
            .map { it.config[SemanticsProperties.Text].first().text }

    private fun spoken(name: String): List<String> =
        compose
            .onNodeWithText(name)
            .fetchSemanticsNode()
            .config[SemanticsProperties.Text]
            .map { it.text }

    @Test
    fun `offers exactly the budgets it is given in their order, and no archived, future, scope or deleted one`() {
        show(seed())

        cellNames() shouldBe listOf("Goa trip", "Wedding")
    }

    @Test
    fun `cells are one group of checkboxes, so TalkBack presents them as a set of choices`() {
        show(seed())

        compose
            .onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup))
            .onChildren()
            .filter(isSelectable())
            .assertCountEquals(2)
        compose
            .onAllNodes(isSelectable())
            .fetchSemanticsNodes()
            .map { it.config.getOrNull(SemanticsProperties.Role) } shouldBe List(2) { Role.Checkbox }
    }

    @Test
    fun `a cell speaks its name once and nothing in the group is an image or carries a description`() {
        show(seed())

        spoken("Goa trip") shouldBe listOf("Goa trip")
        val described =
            SemanticsMatcher("has a description or an image role") { node ->
                node.config.getOrNull(SemanticsProperties.ContentDescription) != null ||
                    node.config.getOrNull(SemanticsProperties.Role) == Role.Image
            }
        val inTheGroup = hasAnyAncestor(SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup))
        compose.onAllNodes(described and inTheGroup, useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun `the budgets selected on entry are marked selected and the others are not`() {
        val world = seed()
        show(world, selected = setOf(world.id("Wedding")))

        compose.onNodeWithText("Wedding").assertIsSelected()
        compose.onNodeWithText("Goa trip").assertIsNotSelected()
    }

    @Test
    fun `tapping toggles a cell without closing the sheet`() {
        show(seed())

        compose.onNodeWithText("Goa trip").performClick()
        compose.onNodeWithText("Wedding").performClick()
        compose.onNodeWithText("Goa trip").assertIsSelected()
        compose.onNodeWithText("Wedding").assertIsSelected()
        compose.onNodeWithText("Goa trip").performClick()

        compose.onNodeWithText("Goa trip").assertIsNotSelected()
        compose.onNodeWithText("Wedding").assertIsSelected()
        done shouldBe emptyList()
        dismissals shouldBe 0
    }

    @Test
    fun `Done hands over exactly the chosen ids, once, and dismisses the sheet`() {
        val world = seed()
        show(world, selected = setOf(world.id("Wedding")))

        compose.onNodeWithText("Goa trip").performClick()
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()

        done shouldBe listOf(setOf(world.id("Goa trip"), world.id("Wedding")))
        dismissals shouldBe 1
        compose.onNodeWithText("Goa trip").assertDoesNotExist()
    }

    @Test
    fun `a second tap on Done while the sheet is closing hands over nothing more`() {
        val world = seed()
        show(world)
        compose.onNodeWithText("Goa trip").performClick()

        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Done").performClick()
        compose.onNodeWithText("Done").performClick()
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        done shouldBe listOf(setOf(world.id("Goa trip")))
        dismissals shouldBe 1
    }

    @Test
    fun `Back closes the picker without handing anything over`() {
        show(seed())
        compose.onNodeWithText("Goa trip").performClick()

        Espresso.pressBack()
        compose.waitForIdle()

        compose.onNodeWithText("Wedding").assertDoesNotExist()
        done shouldBe emptyList()
        dismissals shouldBe 1
    }

    // --- Already chosen: shown, marked and removable, so an edit cannot drop it silently

    @Test
    fun `an archived budget that is already selected is shown, selected and marked Archived`() {
        val world = seed()
        show(world, selected = setOf(world.id("Old")))

        cellNames() shouldBe listOf("Goa trip", "Wedding", "Old")
        compose.onNodeWithText("Old").assertIsSelected()
        spoken("Old") shouldBe listOf("Old", "Archived")
    }

    @Test
    fun `an active budget that no longer contains the date is shown selected and marked as not counting`() {
        val world = seed()
        show(world, selected = setOf(world.id("Future")))

        cellNames() shouldBe listOf("Goa trip", "Wedding", "Future")
        compose.onNodeWithText("Future").assertIsSelected()
        spoken("Future") shouldBe listOf("Future", "Outside its dates, not counted")
    }

    @Test
    fun `no other archived or outside budget is offered, so no marker appears`() {
        val world = seed()
        show(world, selected = setOf(world.id("Goa trip")))

        compose.onNodeWithText("Old").assertDoesNotExist()
        compose.onNodeWithText("Future").assertDoesNotExist()
        compose.onNodeWithText("Archived").assertDoesNotExist()
        compose.onNodeWithText("Outside its dates, not counted").assertDoesNotExist()
    }

    @Test
    fun `a kept budget can be removed, and then Done drops it`() {
        val world = seed()
        show(world, selected = setOf(world.id("Old"), world.id("Future"), world.id("Wedding")))

        compose.onNodeWithText("Old").performClick()
        compose.onNodeWithText("Future").performClick()
        compose.onNodeWithText("Old").assertIsNotSelected()
        compose.onNodeWithText("Future").assertIsNotSelected()
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()

        done shouldBe listOf(setOf(world.id("Wedding")))
    }

    @Test
    fun `Done keeps a kept budget unless the user removes it`() {
        val world = seed()
        show(world, selected = setOf(world.id("Old")))

        compose.onNodeWithText("Goa trip").performClick()
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()

        done shouldBe listOf(setOf(world.id("Old"), world.id("Goa trip")))
    }

    @Test
    fun `a selected id that is no live budget, or counts by scope, is not drawn but is handed back untouched`() {
        val world = seed()
        val deleted = BudgetId("deleted-since")
        show(world, selected = setOf(deleted, world.id("Groceries cap"), world.id("Wedding")))

        cellNames() shouldBe listOf("Goa trip", "Wedding")
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()

        done shouldBe listOf(setOf(deleted, world.id("Groceries cap"), world.id("Wedding")))
    }

    // --- Layout, the empty state and logging

    @Test
    fun `every cell and Done is a touch target of at least 48dp`() {
        show(seed())

        val cells = compose.onAllNodes(isSelectable()).fetchSemanticsNodes()
        val doneButton = compose.onNodeWithText("Done").fetchSemanticsNode()
        val minimum =
            48f *
                RuntimeEnvironment
                    .getApplication()
                    .resources.displayMetrics.density
        (cells + doneButton).forEach { node ->
            (node.boundsInRoot.width >= minimum) shouldBe true
            (node.boundsInRoot.height >= minimum) shouldBe true
        }
    }

    @Test
    fun `the title is a heading`() {
        show(seed())

        compose
            .onNodeWithText("Choose budgets")
            .fetchSemanticsNode()
            .config
            .contains(SemanticsProperties.Heading) shouldBe true
    }

    @Test
    fun `with nothing to offer the sheet says so and offers nothing to pick or confirm`() {
        show(World(emptyList(), BudgetLists(emptyList(), emptyList())))

        compose.onNodeWithText("No budgets to add this to").assertIsDisplayed()
        cellNames() shouldBe emptyList()
        compose.onNodeWithText("Done").assertDoesNotExist()
    }

    @Test
    fun `the picker logs nothing`() {
        show(seed())
        ShadowLog.clear()

        compose.onNodeWithText("Goa trip").performClick()
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()

        // The framework logs a line of its own while the sheet closes; only the app's lines (tag "pft") count.
        ShadowLog.getLogs().filter { it.tag == SafeLog.TAG }.map { it.msg } shouldBe emptyList()
    }
}
