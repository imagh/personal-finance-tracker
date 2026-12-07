package dev.imagh.pft.app.ui.budgets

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
import dev.imagh.pft.ledger.category.Category
import dev.imagh.pft.ledger.category.CategoryColour
import dev.imagh.pft.ledger.category.CategoryDraft
import dev.imagh.pft.ledger.category.CategoryIcon
import dev.imagh.pft.ledger.category.CategoryKind
import dev.imagh.pft.ledger.category.CategoryLists
import dev.imagh.pft.ledger.ids.CategoryId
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

/**
 * [CategoryScopePicker] fed by the real `CategoryService.lists` over in-memory Room (the form's ViewModel does the
 * same): which categories are offered (top-level and sub-categories, in core's order), that the cells are one group
 * of checkboxes, how toggling and Done behave, the archived-but-chosen rule, and the empty state.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1400dp-xxhdpi")
class CategoryScopePickerTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val database = TestDatabase.create()
    private val kit = RoomTestKit(database)

    private var open by mutableStateOf(true)
    private val done = mutableListOf<Set<CategoryId>>()
    private var dismissals = 0

    @After
    fun closeDatabase() = database.close()

    private fun <T> blocking(block: suspend () -> T): T = runBlocking { block() }

    private fun make(
        name: String,
        parent: Category? = null,
    ): Category =
        blocking {
            kit.categories.create(
                parent?.meta?.id,
                CategoryKind.EXPENSE,
                CategoryDraft(name, CategoryColour.OLIVE, CategoryIcon.Symbol("shopping_cart")),
            )
        }

    /**
     * Food with sub-categories Snacks and Dining, Travel, Bills, an archived top-level Old trip, a sub-category
     * Misc under Food that is archived, and a deleted Gone. Active in core's depth-first order: Food, Snacks,
     * Dining, Travel, Bills.
     */
    private fun seedAndLoad(): CategoryLists {
        blocking { kit.initialise() }
        val food = make("Food")
        make("Snacks", food)
        make("Dining", food)
        make("Travel")
        make("Bills")
        val old = make("Old trip")
        val misc = make("Misc", food)
        val gone = make("Gone")
        blocking {
            kit.categories.archive(old.meta.id)
            kit.categories.archive(misc.meta.id)
            kit.categories.delete(gone.meta.id)
        }
        return blocking { kit.categories.lists(CategoryKind.EXPENSE) }
    }

    private fun CategoryLists.id(name: String): CategoryId = (active + archived).single { it.name == name }.meta.id

    private fun show(
        categories: CategoryLists,
        selected: Set<CategoryId> = emptySet(),
    ) = compose.setContent {
        PftTheme(ThemePrefs(dynamicColor = false)) {
            if (open) {
                CategoryScopePicker(
                    categories = categories,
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

    @Test
    fun `offers top-level and sub-categories in the service's order, and no archived or deleted one`() {
        show(seedAndLoad())

        cellNames() shouldBe listOf("Food", "Snacks", "Dining", "Travel", "Bills")
    }

    @Test
    fun `cells are one group of checkboxes, so TalkBack presents them as a set of choices`() {
        show(seedAndLoad())

        compose
            .onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup))
            .onChildren()
            .filter(isSelectable())
            .assertCountEquals(5)
        compose
            .onAllNodes(isSelectable())
            .fetchSemanticsNodes()
            .map { it.config.getOrNull(SemanticsProperties.Role) } shouldBe List(5) { Role.Checkbox }
    }

    @Test
    fun `a cell speaks its name once, a sub-category also its parent, and no badge says anything`() {
        show(seedAndLoad())

        val cells = compose.onAllNodes(isSelectable()).fetchSemanticsNodes()
        cells[0].config[SemanticsProperties.Text].map { it.text } shouldBe listOf("Food")
        cells[1].config[SemanticsProperties.Text].map { it.text } shouldBe listOf("Snacks", "Under Food")
        cells.forEach { it.config.getOrNull(SemanticsProperties.ContentDescription) shouldBe null }
        val described =
            SemanticsMatcher("has a description or an image role") { node ->
                node.config.getOrNull(SemanticsProperties.ContentDescription) != null ||
                    node.config.getOrNull(SemanticsProperties.Role) == Role.Image
            }
        val inTheGroup = hasAnyAncestor(SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup))
        compose.onAllNodes(described and inTheGroup, useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun `the categories selected on entry are marked selected and the others are not`() {
        val categories = seedAndLoad()
        show(categories, selected = setOf(categories.id("Snacks")))

        compose.onNodeWithText("Snacks").assertIsSelected()
        compose.onNodeWithText("Food").assertIsNotSelected()
        compose.onNodeWithText("Travel").assertIsNotSelected()
    }

    @Test
    fun `a parent and its sub-category can both be chosen, and tapping toggles without closing the sheet`() {
        show(seedAndLoad())

        compose.onNodeWithText("Food").performClick()
        compose.onNodeWithText("Snacks").performClick()
        compose.onNodeWithText("Food").assertIsSelected()
        compose.onNodeWithText("Snacks").assertIsSelected()
        compose.onNodeWithText("Food").performClick()

        compose.onNodeWithText("Food").assertIsNotSelected()
        compose.onNodeWithText("Snacks").assertIsSelected()
        done shouldBe emptyList()
        dismissals shouldBe 0
    }

    @Test
    fun `Done hands over exactly the chosen ids, once, and dismisses the sheet`() {
        val categories = seedAndLoad()
        show(categories, selected = setOf(categories.id("Travel")))

        compose.onNodeWithText("Dining").performClick()
        compose.onNodeWithText("Travel").performClick()
        compose.onNodeWithText("Bills").performClick()
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()

        done shouldBe listOf(setOf(categories.id("Dining"), categories.id("Bills")))
        dismissals shouldBe 1
        compose.onNodeWithText("Dining").assertDoesNotExist()
    }

    @Test
    fun `a second tap on Done while the sheet is closing hands over nothing more`() {
        val categories = seedAndLoad()
        show(categories)
        compose.onNodeWithText("Bills").performClick()

        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Done").performClick()
        compose.onNodeWithText("Done").performClick()
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        done shouldBe listOf(setOf(categories.id("Bills")))
        dismissals shouldBe 1
    }

    @Test
    fun `Back closes the picker without handing anything over`() {
        show(seedAndLoad())
        compose.onNodeWithText("Bills").performClick()

        Espresso.pressBack()
        compose.waitForIdle()

        compose.onNodeWithText("Travel").assertDoesNotExist()
        done shouldBe emptyList()
        dismissals shouldBe 1
    }

    // --- The archived-but-chosen rule: a budget's scope must not drop a category silently

    @Test
    fun `an archived category that is already selected is shown, selected and marked Archived`() {
        val categories = seedAndLoad()
        show(categories, selected = setOf(categories.id("Old trip")))

        cellNames() shouldBe listOf("Food", "Snacks", "Dining", "Travel", "Bills", "Old trip")
        compose.onNodeWithText("Old trip").assertIsSelected()
        compose.onNodeWithText("Archived").assertIsDisplayed()
    }

    @Test
    fun `an archived sub-category already selected is drawn with its active parent and says whose it is`() {
        val categories = seedAndLoad()
        show(categories, selected = setOf(categories.id("Misc")))

        cellNames() shouldBe listOf("Food", "Snacks", "Dining", "Misc", "Travel", "Bills")
        val misc = compose.onNodeWithText("Misc").fetchSemanticsNode()
        misc.config[SemanticsProperties.Text].map { it.text } shouldBe listOf("Misc", "Under Food", "Archived")
    }

    @Test
    fun `no other archived category is offered, so neither Old trip nor Misc nor an Archived label appear`() {
        val categories = seedAndLoad()
        show(categories, selected = setOf(categories.id("Travel")))

        compose.onNodeWithText("Old trip").assertDoesNotExist()
        compose.onNodeWithText("Misc").assertDoesNotExist()
        compose.onNodeWithText("Archived").assertDoesNotExist()
    }

    @Test
    fun `a selected archived category can be removed, and then Done drops it`() {
        val categories = seedAndLoad()
        show(categories, selected = setOf(categories.id("Old trip"), categories.id("Bills")))

        compose.onNodeWithText("Old trip").performClick()
        compose.onNodeWithText("Old trip").assertIsNotSelected()
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()

        done shouldBe listOf(setOf(categories.id("Bills")))
    }

    @Test
    fun `Done keeps a selected archived category unless the user removes it`() {
        val categories = seedAndLoad()
        show(categories, selected = setOf(categories.id("Old trip")))

        compose.onNodeWithText("Bills").performClick()
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()

        done shouldBe listOf(setOf(categories.id("Old trip"), categories.id("Bills")))
    }

    @Test
    fun `a selected id that is no category any more is not drawn but is handed back untouched`() {
        val categories = seedAndLoad()
        val gone = CategoryId("deleted-since")
        show(categories, selected = setOf(gone, categories.id("Bills")))

        cellNames() shouldBe listOf("Food", "Snacks", "Dining", "Travel", "Bills")
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()

        done shouldBe listOf(setOf(gone, categories.id("Bills")))
    }

    // --- Layout, the empty state and logging

    @Test
    fun `every cell and Done is a touch target of at least 48dp`() {
        show(seedAndLoad())

        val cells = compose.onAllNodes(isSelectable()).fetchSemanticsNodes()
        val done = compose.onNodeWithText("Done").fetchSemanticsNode()
        val minimum =
            48f *
                RuntimeEnvironment
                    .getApplication()
                    .resources.displayMetrics.density
        (cells + done).forEach { node ->
            (node.boundsInRoot.width >= minimum) shouldBe true
            (node.boundsInRoot.height >= minimum) shouldBe true
        }
    }

    @Test
    fun `the title is a heading`() {
        show(seedAndLoad())

        compose
            .onNodeWithText("Choose categories")
            .fetchSemanticsNode()
            .config
            .contains(SemanticsProperties.Heading) shouldBe true
    }

    @Test
    fun `with no categories the sheet says so and offers nothing to pick or confirm`() {
        show(CategoryLists(emptyList(), emptyList()))

        compose.onNodeWithText("No categories to choose from yet").assertIsDisplayed()
        cellNames() shouldBe emptyList()
        compose.onNodeWithText("Done").assertDoesNotExist()
    }

    @Test
    fun `the picker logs nothing`() {
        show(seedAndLoad())
        ShadowLog.clear()

        compose.onNodeWithText("Travel").performClick()
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()

        // The framework logs a line of its own while the sheet closes; only the app's lines (tag "pft") count.
        ShadowLog.getLogs().filter { it.tag == SafeLog.TAG }.map { it.msg } shouldBe emptyList()
    }
}
