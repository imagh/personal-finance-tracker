package dev.imagh.pft.app.ui.transactions

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.common.FieldError
import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.app.ui.transactions.EntryFixtures.dining
import dev.imagh.pft.app.ui.transactions.EntryFixtures.groceries
import dev.imagh.pft.app.ui.transactions.EntryFixtures.hdfc
import dev.imagh.pft.app.ui.transactions.EntryFixtures.names
import dev.imagh.pft.ledger.transaction.TransactionType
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
 * The transaction form's amount and its keypad (slice C C6, Q5), from a hand-made state held in the test: the amount is
 * a read-only field that opens the keypad and never the soft keyboard; the keypad types into it; another field taking
 * the focus, or Back, closes the keypad; and the items' amounts of a split form keep the soft keyboard. The flow
 * with real data is `TransactionsFlowTest`; the pixels are `AmountKeypadScreenshotTest`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h2000dp-xxhdpi")
class TransactionAmountKeypadTest {
    @get:Rule
    val compose = HostedComposeRule()

    private var state by mutableStateOf(initial())

    private fun initial(amount: FieldState = FieldState()) =
        TransactionEditUiState(
            loaded = true,
            typeOptions = listOf(TransactionType.EXPENSE, TransactionType.INCOME, TransactionType.TRANSFER),
            amount = amount,
            accountId = hdfc,
            date = LocalDate.of(2026, 11, 15),
            categoryId = groceries,
            names = names,
        )

    private fun show(first: TransactionEditUiState = initial()) {
        state = first
        val actions =
            TransactionEditActions(
                {},
                { field, text -> if (field == EditField.AMOUNT) state = state.copy(amount = state.amount.edit(text)) },
                {},
                TransactionPickActions({}, {}, {}, {}, {}),
                {},
                onItems = {},
            )
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) { TransactionEditScreen(state, actions, onBack = {}) }
        }
        compose.waitForIdle()
    }

    private fun keypadShown() = compose.onAllNodesWithContentDescription("Backspace").fetchSemanticsNodes().isNotEmpty()

    private fun amountField() = compose.onNodeWithContentDescription("Amount", substring = true)

    private fun press(vararg keys: String) =
        keys.forEach {
            compose.onNodeWithContentDescription(it).performClick()
            compose.waitForIdle()
        }

    @Test
    fun `the keypad is hidden until the amount is tapped, and then it is shown`() {
        show()
        keypadShown() shouldBe false

        amountField().performClick()
        compose.waitForIdle()

        keypadShown() shouldBe true
    }

    @Test
    fun `the keys type into the amount, and the field speaks it with its label`() {
        show()
        amountField().performClick()
        compose.waitForIdle()

        press("2", "5", "Decimal point", "5", "Backspace", "0")

        state.amount.text shouldBe "25.0"
        amountField().assertContentDescriptionEquals("Amount, ₹25.0")
    }

    @Test
    fun `a refused key leaves the amount alone`() {
        show(initial(FieldState("1.23")))
        amountField().performClick()
        compose.waitForIdle()

        press("4")

        state.amount.text shouldBe "1.23"
    }

    @Test
    fun `the amount is not a text input, so the soft keyboard has nothing to open for`() {
        show()

        val config = amountField().fetchSemanticsNode().config
        config.getOrNull(SemanticsActions.SetText) shouldBe null
        config.getOrNull(SemanticsProperties.EditableText) shouldBe null
        // The text fields on the form are the title, note and bank reference; the amount is not among them.
        compose.onAllNodes(hasSetTextAction() and hasText("Amount")).assertCountEquals(0)
        compose.onAllNodes(hasSetTextAction() and hasText("Title (optional)")).assertCountEquals(1)
    }

    @Test
    fun `the keypad sits directly above Save, in the thumb zone`() {
        show()
        amountField().performClick()
        compose.waitForIdle()

        val keys = compose.onNodeWithContentDescription("Backspace").fetchSemanticsNode().boundsInRoot
        val save = compose.onNodeWithText("Save").fetchSemanticsNode().boundsInRoot

        assertTrue("keypad bottom ${keys.bottom} should be above Save top ${save.top}", keys.bottom <= save.top)
    }

    @Test
    fun `another field taking the focus closes the keypad`() {
        show()
        amountField().performClick()
        compose.waitForIdle()
        keypadShown() shouldBe true

        compose.onNode(hasSetTextAction() and hasText("Title (optional)")).performClick()
        compose.waitForIdle()

        keypadShown() shouldBe false
    }

    @Test
    fun `Back closes the keypad first and leaves the form in place`() {
        show()
        amountField().performClick()
        compose.waitForIdle()

        Espresso.pressBack()
        compose.waitForIdle()

        keypadShown() shouldBe false
        compose.onNodeWithText("Save").assertExists()
    }

    @Test
    fun `the keypad closes and reopens`() {
        show()
        amountField().performClick()
        compose.waitForIdle()
        Espresso.pressBack()
        compose.waitForIdle()

        amountField().performClick()
        compose.waitForIdle()

        keypadShown() shouldBe true
    }

    @Test
    fun `the keypad closes when the amount field leaves the screen`() {
        show()
        amountField().performClick()
        compose.waitForIdle()
        keypadShown() shouldBe true

        // A form whose transaction vanished draws no fields, the amount included.
        state = state.copy(notFound = true)
        compose.waitForIdle()

        keypadShown() shouldBe false
    }

    @Test
    fun `an amount error is exposed on the amount field`() {
        show(initial(FieldState("", FieldError.Required)))

        amountField().fetchSemanticsNode().config.getOrNull(SemanticsProperties.Error) shouldBe "Required"
    }

    @Test
    fun `the amounts of a split form's items keep the soft keyboard`() {
        show(
            initial(FieldState("2,000.00")).copy(
                categoryId = null,
                items =
                    listOf(
                        ItemState(10, amount = FieldState("1,200"), categoryId = groceries),
                        ItemState(11, amount = FieldState("800"), categoryId = dining),
                    ),
                nextItemKey = 12,
            ),
        )

        compose.onAllNodes(hasSetTextAction() and hasText("Item 1 amount")).assertCountEquals(1)
        compose.onAllNodes(hasSetTextAction() and hasText("Item 2 amount")).assertCountEquals(1)
        keypadShown() shouldBe false
    }
}
