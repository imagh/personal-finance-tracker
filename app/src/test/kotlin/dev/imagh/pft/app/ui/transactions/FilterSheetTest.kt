package dev.imagh.pft.app.ui.transactions

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.filter
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.espresso.Espresso
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.app.ui.transactions.EntryFixtures.category
import dev.imagh.pft.ledger.account.Account
import dev.imagh.pft.ledger.account.AccountType
import dev.imagh.pft.ledger.category.CategoryKind
import dev.imagh.pft.ledger.identity.UserProfile
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.validation.LedgerLimits
import dev.imagh.pft.money.Paise
import io.kotest.matchers.shouldBe
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The filters sheet (slice C C5c): what it offers, what TalkBack hears, how each part edits the draft, and what Apply,
 * Clear and a dismissal hand back. The sheet works on a draft: nothing reaches the caller until Apply.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h2400dp-xxhdpi")
class FilterSheetTest {
    @get:Rule
    val compose = HostedComposeRule()

    private var open by mutableStateOf(true)
    private val applied = mutableListOf<FilterState>()
    private var dismissals = 0

    private val food = category(CategoryId("c-food"), "Food", icon = null)
    private val travel = category(CategoryId("c-travel"), "Travel")
    private val salary = category(CategoryId("c-salary"), "Salary", CategoryKind.INCOME)
    private val hdfc = account("a-hdfc", "HDFC")
    private val card = account("a-card", "Axis Card")
    private val asha = UserProfile(UserId("u-asha"), "Asha")
    private val ravi = UserProfile(UserId("u-ravi"), "Ravi")

    private fun account(
        id: String,
        name: String,
    ) = Account(
        EntryFixtures.meta(AccountId(id)),
        name,
        AccountType.BANK,
        Paise.ZERO,
        null,
        null,
    )

    private val options =
        FilterOptions(
            categories = listOf(food, travel, salary),
            accounts = listOf(hdfc, card),
            people = listOf(asha, ravi),
        )

    private fun show(
        initial: FilterState = FilterState(),
        choices: FilterOptions = options,
        ceiling: Long = 1_000,
    ) {
        val content: @Composable () -> Unit = {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                if (open) {
                    FilterSheet(
                        initial = initial,
                        options = choices,
                        amountCeilingRupees = ceiling,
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

    private fun apply() {
        compose.onNodeWithText("Apply").performClick()
        compose.waitForIdle()
    }

    private fun tap(text: String) = compose.onNodeWithText(text).performClick()

    private val isGroup = SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup)

    /** The merged node of the selectable cell or chip showing [text] (a cell's text is the first of its node). */
    private fun cell(text: String) =
        compose
            .onAllNodes(isSelectable())
            .filter(
                SemanticsMatcher("shows $text") {
                    it.config
                        .getOrNull(SemanticsProperties.Text)
                        ?.first()
                        ?.text ==
                        text
                },
            )

    private fun slider(which: Int) =
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))[which]

    private fun thumbAt(which: Int) =
        slider(which).fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current

    private fun setThumb(
        which: Int,
        value: Float,
    ) {
        slider(which).performSemanticsAction(SemanticsActions.SetProgress) { it(value) }
        compose.waitForIdle()
    }

    private fun typeInto(
        label: String,
        text: String,
    ) {
        compose.onNode(hasSetTextAction() and hasText(label)).performTextReplacement(text)
        compose.waitForIdle()
    }

    // --- Shape

    @Test
    fun `the title is a heading, and the sheet opens with nothing chosen`() {
        show()

        compose
            .onNode(SemanticsMatcher.expectValue(SemanticsProperties.Heading, Unit) and hasText("Filters"))
            .assertExists()
        cell("All").assertCountEquals(1)
        compose.onNodeWithText("All").assertIsSelected()
        apply()
        applied shouldBe listOf(FilterState())
    }

    // --- Categories

    @Test
    fun `the category row is All and then the top-level categories, one group of checkboxes`() {
        show()

        val names =
            compose
                .onNode(isGroup and hasAnyAncestor(isGroup).not() and hasAnyDescendant(hasText("Food")))
                .fetchSemanticsNode()
                .children
                .map {
                    it.config
                        .getOrNull(SemanticsProperties.Text)
                        ?.first()
                        ?.text
                }
        names shouldBe listOf("All", "Food", "Travel", "Salary")
        compose
            .onAllNodes(isSelectable() and hasAnyAncestor(isGroup and hasAnyDescendant(hasText("Food"))))
            .fetchSemanticsNodes()
            .map { it.config.getOrNull(SemanticsProperties.Role) } shouldBe List(4) { Role.Checkbox }
    }

    @Test
    fun `a category tile speaks its name once, and its badge says nothing`() {
        show()

        val node = cell("Food").fetchSemanticsNodes().single()
        node.config[SemanticsProperties.Text].map { it.text } shouldBe listOf("Food")
        node.config.getOrNull(SemanticsProperties.ContentDescription) shouldBe null
        val described =
            SemanticsMatcher("has a description or an image role") {
                it.config.getOrNull(SemanticsProperties.ContentDescription) != null ||
                    it.config.getOrNull(SemanticsProperties.Role) == Role.Image
            }
        compose
            .onAllNodes(
                described and hasAnyAncestor(isGroup and hasAnyDescendant(hasText("Food"))),
                useUnmergedTree = true,
            ).assertCountEquals(0)
    }

    @Test
    fun `choosing categories deselects All, and All clears them`() {
        show()

        tap("Food")
        tap("Travel")
        compose.onNodeWithText("Food").assertIsSelected()
        compose.onNodeWithText("Travel").assertIsSelected()
        compose.onNodeWithText("All").assertIsNotSelected()
        apply()
        applied.single().categoryIds shouldBe setOf(food.meta.id, travel.meta.id)
    }

    @Test
    fun `All clears what was chosen`() {
        show(FilterState(categoryIds = setOf(food.meta.id)))
        compose.onNodeWithText("Food").assertIsSelected()

        tap("All")

        compose.onNodeWithText("Food").assertIsNotSelected()
        compose.onNodeWithText("All").assertIsSelected()
        apply()
        applied.single().categoryIds shouldBe emptySet()
    }

    // --- Amount

    @Test
    fun `the slider runs from zero to the ceiling and both ends show as money`() {
        show(ceiling = 1_000)

        thumbAt(0) shouldBe 0f
        thumbAt(1) shouldBe 1_000f
        compose.onAllNodesWithText("₹0.00", useUnmergedTree = true).assertCountEquals(1)
        compose.onAllNodesWithText("₹1,000.00", useUnmergedTree = true).assertCountEquals(1)
    }

    @Test
    fun `the range is read out once as one description, not as two figures`() {
        show(FilterState().withAmountRange(100, 500, 1_000))

        compose
            .onAllNodes(
                SemanticsMatcher("amount range") {
                    it.config
                        .getOrNull(
                            SemanticsProperties.ContentDescription,
                        )?.contains("Amount from ₹100.00 to ₹500.00") ==
                        true
                },
            ).assertCountEquals(1)
        // The two figures draw, but only the description speaks: no node of the unmerged figure is in the merged tree.
        compose.onAllNodesWithText("₹100.00").assertCountEquals(0)
    }

    @Test
    fun `moving the thumbs sets the range in whole rupees, rounded and not cut, and the read-out follows`() {
        show()

        setThumb(0, 250.6f)
        setThumb(1, 700f)

        compose.onAllNodesWithText("₹251.00", useUnmergedTree = true).assertCountEquals(1)
        compose.onAllNodesWithText("₹700.00", useUnmergedTree = true).assertCountEquals(1)
        apply()
        applied.single().amountMinRupees shouldBe 251L
        applied.single().amountMaxRupees shouldBe 700L
    }

    @Test
    fun `leaving the slider at its stops is no amount filter`() {
        show(FilterState().withAmountRange(100, 500, 1_000))

        setThumb(0, 0f)
        setThumb(1, 1_000f)
        apply()

        applied.single().amountMinRupees shouldBe null
        applied.single().amountMaxRupees shouldBe null
    }

    // --- Type, account and person chips

    @Test
    fun `type chips are Expense, Income and Transfer, a group of checkboxes`() {
        show()

        listOf("Expense", "Income", "Transfer").forEach { cell(it).assertCountEquals(1) }
        listOf("Expense", "Income", "Transfer").forEach { name ->
            cell(name)
                .fetchSemanticsNodes()
                .single()
                .config
                .getOrNull(SemanticsProperties.Role) shouldBe Role.Checkbox
        }
        compose
            .onAllNodes(isGroup and hasAnyDescendant(hasText("Transfer")))
            .assertCountEquals(1)
        tap("Expense")
        tap("Transfer")
        compose.onNodeWithText("Income").assertIsNotSelected()
        apply()
        applied.single().types shouldBe setOf(TransactionType.EXPENSE, TransactionType.TRANSFER)
    }

    @Test
    fun `account chips are the accounts given, and a tap toggles one`() {
        show()

        cell("HDFC").assertCountEquals(1)
        cell("Axis Card").assertCountEquals(1)
        tap("Axis Card")
        tap("HDFC")
        tap("HDFC")
        apply()
        applied.single().accountIds shouldBe setOf(card.meta.id)
    }

    @Test
    fun `a chip speaks its name once and nothing else`() {
        show()

        val node = cell("HDFC").fetchSemanticsNodes().single()
        node.config[SemanticsProperties.Text].map { it.text } shouldBe listOf("HDFC")
        node.config.getOrNull(SemanticsProperties.ContentDescription) shouldBe null
    }

    @Test
    fun `person chips show with two people`() {
        show()

        cell("Asha").assertCountEquals(1)
        cell("Ravi").assertCountEquals(1)
        tap("Ravi")
        apply()
        applied.single().people shouldBe setOf(ravi.id)
    }

    @Test
    fun `person chips do not show with one person, or none`() {
        show(choices = options.copy(people = listOf(asha)))

        compose.onAllNodesWithText("Asha").assertCountEquals(0)
        compose.onAllNodesWithText("Person").assertCountEquals(0)
    }

    @Test
    fun `person chips do not show with nobody read yet`() {
        show(choices = options.copy(people = emptyList()))

        compose.onAllNodesWithText("Person").assertCountEquals(0)
    }

    // --- Text

    @Test
    fun `title and notes text go into the draft as typed`() {
        show()

        typeInto("Title contains", "swiggy")
        typeInto("Notes contains", "party")
        apply()

        applied.single().title shouldBe "swiggy"
        applied.single().notes shouldBe "party"
    }

    @Test
    fun `typed text is cut to the length core allows`() {
        show()

        typeInto("Title contains", "t".repeat(LedgerLimits.MAX_SEARCH_TEXT_LENGTH + 30))
        apply()

        applied.single().title.length shouldBe LedgerLimits.MAX_SEARCH_TEXT_LENGTH
    }

    @Test
    fun `blank text applies as no text`() {
        show()

        typeInto("Title contains", "   ")
        apply()

        applied.single().toFilter().titleText shouldBe null
    }

    @Test
    fun `the fields show what the filter already holds`() {
        show(FilterState(title = "rent", notes = "march"))

        compose.onNodeWithText("rent").assertExists()
        compose.onNodeWithText("march").assertExists()
    }

    // --- Clear, Apply, dismiss

    @Test
    fun `Clear empties every part of the draft and leaves the sheet open`() {
        show(
            FilterState(
                categoryIds = setOf(food.meta.id),
                types = setOf(TransactionType.INCOME),
                accountIds = setOf(hdfc.meta.id),
                people = setOf(asha.id),
                title = "x",
            ).withAmountRange(100, 400, 1_000),
        )

        tap("Clear")

        compose.onNodeWithText("All").assertIsSelected()
        compose.onNodeWithText("Income").assertIsNotSelected()
        compose.onNodeWithText("HDFC").assertIsNotSelected()
        compose.onNodeWithText("Asha").assertIsNotSelected()
        thumbAt(0) shouldBe 0f
        thumbAt(1) shouldBe 1_000f
        dismissals shouldBe 0
        applied shouldBe emptyList()
        apply()
        applied shouldBe listOf(FilterState())
    }

    @Test
    fun `Apply hands over the draft once and closes the sheet, even tapped twice`() {
        show()
        tap("Food")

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
        tap("Food")

        Espresso.pressBack()
        compose.waitForIdle()

        applied shouldBe emptyList()
        dismissals shouldBe 1
    }
}
