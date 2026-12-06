package dev.imagh.pft.app.ui.budgets

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.filter
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.common.FieldError
import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.budget.CountingMode
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.category.Category
import dev.imagh.pft.ledger.category.CategoryColour
import dev.imagh.pft.ledger.category.CategoryIcon
import dev.imagh.pft.ledger.category.CategoryKind
import dev.imagh.pft.ledger.category.CategoryLists
import dev.imagh.pft.ledger.entity.EntityMeta
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.DeviceId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.ledger.tag.Tag
import dev.imagh.pft.ledger.tag.TagLists
import io.kotest.matchers.shouldBe
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.LocalDate

/**
 * [BudgetEditScreen] drawn from fake state (plan BD12): its fields and copy for creating and for editing (the
 * period, dates and counting mode are absent when editing), the five-choice period sheet, the scope fields, the
 * error under each field, Save and its disabled states, and that nothing is drawn before the form has loaded. The
 * state is held here and updated by the real reducer ([after]) from the screen's actions, so the screen is exercised
 * the way the ViewModel drives it.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h2400dp-xxhdpi")
class BudgetEditScreenTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val created = Instant.parse("2026-11-01T00:00:00Z")

    private fun category(
        id: String,
        name: String,
    ) = Category(
        EntityMeta(CategoryId(id), created, created, UserId("u"), DeviceId("d")),
        parentId = null,
        kind = CategoryKind.EXPENSE,
        name = name,
        colour = CategoryColour.OLIVE,
        iconKey = CategoryIcon.Symbol("shopping_cart"),
        sortOrder = 0,
        systemKey = null,
    )

    private fun tag(
        id: String,
        name: String,
    ) = Tag(EntityMeta(TagId(id), created, created, UserId("u"), DeviceId("d")), name)

    private val choices =
        BudgetEditChoices(
            CategoryLists(listOf(category("c1", "Groceries"), category("c2", "Dining")), emptyList()),
            TagLists(listOf(tag("t1", "household")), emptyList()),
        )

    private val loaded =
        BudgetEditUiState(
            loaded = true,
            today = LocalDate.of(2026, 11, 22),
            startsOn = LocalDate.of(2026, 11, 1),
            choices = choices,
        )

    private var state by mutableStateOf(loaded)
    private val changes = mutableListOf<BudgetEditChange>()
    private var saves by mutableIntStateOf(0)
    private var backs by mutableIntStateOf(0)

    private fun show(initial: BudgetEditUiState = loaded) {
        state = initial
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                BudgetEditScreen(
                    state = state,
                    actions =
                        BudgetEditActions(
                            onChange = {
                                changes += it
                                state = state.after(it)
                            },
                            save = { saves++ },
                        ),
                    onBack = { backs++ },
                )
            }
        }
        compose.waitForIdle()
    }

    private fun exists(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun field(description: String) = compose.onNodeWithContentDescription(description)

    private fun fieldExists(description: String) =
        compose.onAllNodesWithContentDescription(description).fetchSemanticsNodes().isNotEmpty()

    // --- Creating

    @Test
    fun `a new budget form has its title, every create field and a Save button`() {
        show()

        compose.onNodeWithText("New budget").assertIsDisplayed()
        compose.onNodeWithText("Name").assertIsDisplayed()
        compose.onNodeWithText("Limit").assertIsDisplayed()
        field("Period, Every month").assertIsDisplayed()
        field("Starts on, Nov 1, 2026").assertIsDisplayed()
        compose.onNodeWithText("Counts").assertIsDisplayed()
        compose.onNodeWithText("By category").assertIsSelected()
        compose.onNodeWithText("I'll add them").assertIsNotSelected()
        compose.onNodeWithText("What it counts").assertIsDisplayed()
        compose.onNodeWithText("All spending").assertIsSelected()
        compose.onNodeWithText("Alert at").assertIsDisplayed()
        compose.onNodeWithText("Save").assertIsDisplayed()
    }

    @Test
    fun `Ends on shows for Fixed dates only`() {
        show()
        fieldExists("Ends on, Dec 21, 2026") shouldBe false

        changes.clear()
        compose.runOnUiThread { state = state.after(BudgetEditChange.Period(PeriodType.CUSTOM)) }
        compose.waitForIdle()
        field("Ends on, Dec 21, 2026").assertIsDisplayed()

        compose.runOnUiThread { state = state.after(BudgetEditChange.Period(PeriodType.NONE)) }
        compose.waitForIdle()
        fieldExists("Ends on, Dec 21, 2026") shouldBe false
        field("Period, No end").assertIsDisplayed()
    }

    @Test
    fun `an end date on a state that is not Fixed dates is not drawn, whatever the state holds`() {
        show(loaded.copy(periodType = PeriodType.NONE, endsOn = LocalDate.of(2026, 12, 31)))

        fieldExists("Ends on, Dec 31, 2026") shouldBe false
        exists("Ends on") shouldBe false
    }

    @Test
    fun `an end before the start is shown as the Ends on field's error`() {
        show(loaded.after(BudgetEditChange.Period(PeriodType.CUSTOM)).copy(endsError = FieldError.EndsBeforeStart))

        field("Ends on, Dec 21, 2026")
            .fetchSemanticsNode()
            .config
            .getOrNull(SemanticsProperties.Error) shouldBe "Must be on or after the start date"
    }

    // --- Editing

    @Test
    fun `an edit form shows the name, limit, scope and alert level, and not the period, dates or counting mode`() {
        show(loaded.copy(editing = true))

        compose.onNodeWithText("Edit budget").assertIsDisplayed()
        compose.onNodeWithText("Name").assertIsDisplayed()
        compose.onNodeWithText("Limit").assertIsDisplayed()
        compose.onNodeWithText("What it counts").assertIsDisplayed()
        compose.onNodeWithText("Alert at").assertIsDisplayed()
        // The same state, created, shows every one of these (positive control: the absences are real).
        listOf("Period", "Starts on", "Ends on", "Counts", "By category", "I'll add them").forEach {
            exists(it) shouldBe false
        }
        fieldExists("Period, Every month") shouldBe false
        fieldExists("Starts on, Nov 1, 2026") shouldBe false
    }

    @Test
    fun `the period, dates and counting fields are absent for a fixed-dates budget being edited too`() {
        show(
            loaded.copy(
                editing = true,
                periodType = PeriodType.CUSTOM,
                endsOn = LocalDate.of(2026, 12, 31),
            ),
        )

        fieldExists("Ends on, Dec 31, 2026") shouldBe false
        fieldExists("Period, Fixed dates") shouldBe false
        exists("Counts") shouldBe false
    }

    @Test
    fun `a manual budget has no scope fields, in an edit and when I will add them is chosen`() {
        show(loaded.copy(editing = true, counting = CountingMode.MANUAL))
        exists("What it counts") shouldBe false
        exists("All spending") shouldBe false

        val create = loaded
        compose.runOnUiThread { state = create }
        compose.waitForIdle()
        compose.onNodeWithText("What it counts").assertIsDisplayed()
        compose.onNodeWithText("I'll add them").performClick()
        compose.waitForIdle()
        exists("What it counts") shouldBe false
        compose.onNodeWithText("Counts only the transactions you add to it when you record them.").assertIsDisplayed()
    }

    // --- The period sheet

    @Test
    fun `the period field opens a sheet of exactly five radio rows in one group, the current one selected`() {
        show()

        field("Period, Every month").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("Choose period").assertIsDisplayed()
        // The sheet's own group: the one holding "Every week" (the segmented rows are groups of their own).
        val group =
            compose.onNode(
                SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup) and
                    hasAnyDescendant(hasText("Every week")),
            )
        val rows = group.onChildren().filter(isSelectable())
        rows.assertCountEquals(5)
        rows.fetchSemanticsNodes().map { it.config[SemanticsProperties.Text].single().text } shouldBe
            listOf("Every week", "Every month", "Every year", "Fixed dates", "No end")
        rows.fetchSemanticsNodes().map { it.config.getOrNull(SemanticsProperties.Role) } shouldBe
            List(5) { Role.RadioButton }
        rows.fetchSemanticsNodes().map { it.config[SemanticsProperties.Selected] } shouldBe
            listOf(false, true, false, false, false)
    }

    @Test
    fun `choosing a period reports it once, changes the field and closes the sheet`() {
        show()
        field("Period, Every month").performClick()
        compose.waitForIdle()

        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Every year").performClick()
        compose.onNodeWithText("Every week").performClick()
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        changes shouldBe listOf(BudgetEditChange.Period(PeriodType.YEARLY))
        field("Period, Every year").assertIsDisplayed()
        field("Starts on, Jan 1, 2026").assertIsDisplayed()
        exists("Choose period") shouldBe false
    }

    // --- Scope

    @Test
    fun `Choose reveals the Categories and Tags fields and All spending hides them`() {
        show()
        fieldExists("Categories") shouldBe false
        fieldExists("Tags") shouldBe false

        compose.onNodeWithText("Choose").performClick()
        compose.waitForIdle()
        field("Categories").assertIsDisplayed()
        field("Tags").assertIsDisplayed()

        compose.onNodeWithText("All spending").performClick()
        compose.waitForIdle()
        fieldExists("Categories") shouldBe false
    }

    @Test
    fun `the Categories field names how many are chosen and opens the picker, whose Done reports the choice`() {
        show(loaded.copy(scopeChosen = true, categoryIds = setOf(CategoryId("c1"))))

        field("Categories, 1 category").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Choose categories").assertIsDisplayed()
        compose.onNodeWithText("Groceries").assertIsSelected()
        compose.onNodeWithText("Dining").performClick()
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()

        changes shouldBe listOf(BudgetEditChange.Categories(setOf(CategoryId("c1"), CategoryId("c2"))))
        field("Categories, 2 categories").assertIsDisplayed()
    }

    @Test
    fun `the Tags field opens the tag picker, whose Done reports the choice`() {
        show(loaded.copy(scopeChosen = true))

        field("Tags").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("household").performClick()
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()

        changes shouldBe listOf(BudgetEditChange.Tags(setOf(TagId("t1"))))
        field("Tags, 1 tag").assertIsDisplayed()
    }

    @Test
    fun `a refused scope says why under the scope fields`() {
        show(loaded.copy(scopeChosen = true, scopeError = FieldError.Required))

        compose.onNodeWithText("Required").assertIsDisplayed()
    }

    // --- Fields, errors and Save

    @Test
    fun `typing in the name, limit and alert fields reports exactly what was typed`() {
        show()

        compose.onNodeWithText("Name").performTextInput("Groceries")
        compose.onNodeWithText("Limit").performTextInput("8,000")

        changes shouldBe listOf(BudgetEditChange.Name("Groceries"), BudgetEditChange.Limit("8,000"))
        compose.onNodeWithText("Alert at").performTextReplacement("90")
        changes.last() shouldBe BudgetEditChange.AlertAt("90")
    }

    @Test
    fun `each field shows its own fixed error`() {
        show(
            loaded.copy(
                name = FieldState("", FieldError.Required),
                limit = FieldState("abc", FieldError.InvalidAmount),
                alertAt = FieldState("101", FieldError.InvalidPercent),
            ),
        )

        compose.onNodeWithText("Required").assertIsDisplayed()
        compose.onNodeWithText("Enter a valid amount").assertIsDisplayed()
        compose.onNodeWithText("Enter a whole number from 1 to 100").assertIsDisplayed()
        exists("Warns when spending reaches this share of the limit") shouldBe false
    }

    @Test
    fun `the alert hint shows while there is no error`() {
        show()

        compose.onNodeWithText("Warns when spending reaches this share of the limit").assertIsDisplayed()
    }

    @Test
    fun `Save calls save, and Back calls back`() {
        show()

        compose.onNodeWithText("Save").performClick()
        compose.onNodeWithContentDescription("Back").performClick()

        saves shouldBe 1
        backs shouldBe 1
    }

    @Test
    fun `Save is disabled while saving`() {
        show(loaded.copy(saving = true))

        compose.onNodeWithText("Save").assertIsNotEnabled()
    }

    @Test
    fun `nothing is drawn and Save is disabled before the form has loaded, or when the budget was not found`() {
        show(BudgetEditUiState(editing = true))
        exists("Name") shouldBe false
        exists("Limit") shouldBe false
        compose.onNodeWithText("Save").assertIsNotEnabled()

        compose.runOnUiThread { state = loaded.copy(editing = true, notFound = true) }
        compose.waitForIdle()
        exists("Name") shouldBe false
        compose.onNodeWithText("Save").assertIsNotEnabled()

        compose.runOnUiThread { state = loaded.copy(editing = true) }
        compose.waitForIdle()
        compose.onNodeWithText("Name").assertIsDisplayed()
        compose.onNodeWithText("Save").assertIsEnabled()
    }

    @Test
    fun `a failed save shows one fixed line as a polite live region`() {
        show(loaded.copy(saveFailed = true))

        val line = compose.onNodeWithText("Couldn't save. Try again.")
        line.assertIsDisplayed()
        line.fetchSemanticsNode().config.getOrNull(SemanticsProperties.LiveRegion) shouldBe LiveRegionMode.Polite
    }
}
