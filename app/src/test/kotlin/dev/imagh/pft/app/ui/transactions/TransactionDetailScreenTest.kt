package dev.imagh.pft.app.ui.transactions

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.app.ui.transactions.EntryFixtures.dining
import dev.imagh.pft.app.ui.transactions.EntryFixtures.groceries
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.transaction.TxnState
import io.kotest.matchers.shouldBe
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * [TransactionDetailScreen] drawn from a state alone (slice C C5a): which facts and actions it draws for an
 * expense, an itemised one, a transfer and a missing one, what dims while an action is under way, and that each
 * fact and heading is announced once. The flow test covers it over real data and navigation.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h2000dp-xxhdpi")
class TransactionDetailScreenTest {
    @get:Rule
    val compose = HostedComposeRule()

    private var edited = 0
    private var deleted = 0
    private var verified = 0
    private var split = 0
    private val actions =
        DetailActions(onBack = {
        }, onEdit = { edited++ }, onSplit = { split++ }, onVerify = { verified++ }, onDelete = { deleted++ })

    private fun show(state: TransactionDetailUiState) =
        compose.setContent { PftTheme(ThemePrefs(dynamicColor = false)) { TransactionDetailScreen(state, actions) } }

    private fun has(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private val plain =
        TransactionDetail(
            EntryFixtures.txn(title = "Lunch").let { it.copy(description = "Weekly shop", bankRef = "UTR12345") },
            listOf(EntryFixtures.line(tags = setOf("t-b", "t-a"))),
            null,
        )

    private val itemised =
        TransactionDetail(
            EntryFixtures.txn(title = "Shopping", amount = 50_000),
            listOf(
                EntryFixtures.line(position = 1, amount = 30_000, category = groceries, tags = setOf("t-c")),
                EntryFixtures.line(position = 2, amount = 20_000, category = dining),
            ),
            null,
        )

    private val transfer =
        EntryFixtures.transfer(title = null).let {
            TransactionDetail(it.outgoing, listOf(EntryFixtures.line("t-out")), it.incoming)
        }

    private fun state(detail: TransactionDetail?) =
        TransactionDetailUiState(loaded = true, detail = detail, names = EntryFixtures.names)

    @Test
    fun `an expense shows its account, category, tags, note, bank reference and status, each once`() {
        show(state(plain))

        listOf("HDFC", "Groceries", "Weekly shop", "UTR12345", "Verified").forEach { has(it) shouldBe true }
        // Tags read as names, sorted by name without regard to case: "bulk" before "Weekly".
        has("bulk, Weekly") shouldBe true
        has("Items") shouldBe false
        has("Split into items") shouldBe true
        has("Mark verified") shouldBe false
    }

    @Test
    fun `a fact that is not set is not drawn`() {
        show(state(TransactionDetail(EntryFixtures.txn(), listOf(EntryFixtures.line(category = null)), null)))

        has("Note") shouldBe false
        has("Bank reference") shouldBe false
        has("Tags") shouldBe false
        has("Uncategorised") shouldBe true
    }

    @Test
    fun `each fact is one node that speaks its label and its value`() {
        show(state(plain))

        val account = compose.onNode(hasText("HDFC")).fetchSemanticsNode()

        account.config.getOrNull(SemanticsProperties.Text)!!.map { it.text } shouldBe listOf("Account", "HDFC")
    }

    @Test
    fun `an id the names do not know reads as unknown, never as the id`() {
        show(TransactionDetailUiState(loaded = true, detail = plain))

        has("Unknown") shouldBe true
        has("a-hdfc") shouldBe false
        has("c-groceries") shouldBe false
    }

    @Test
    fun `an itemised transaction lists its items and no category fact`() {
        show(state(itemised))

        has("Items") shouldBe true
        has("Item 1 · Groceries") shouldBe true
        has("Item 2 · Dining") shouldBe true
        has("Category") shouldBe false
        has("Split into items") shouldBe false
    }

    @Test
    fun `a transfer shows both accounts, a transfer amount, and offers neither Split nor Mark verified`() {
        show(state(transfer))

        listOf("From account", "To account", "HDFC", "Axis Card").forEach { has(it) shouldBe true }
        compose.onAllNodesWithContentDescription("Transfer, ₹5,000.00").fetchSemanticsNodes().size shouldBe 1
        has("Split into items") shouldBe false
        has("Mark verified") shouldBe false
        has("Category") shouldBe false
    }

    @Test
    fun `an unverified transaction says so in words and offers Mark verified, which calls back`() {
        val unverified =
            TransactionDetail(EntryFixtures.txn(state = TxnState.UNVERIFIED), listOf(EntryFixtures.line()), null)
        show(state(unverified))

        has("Needs review") shouldBe true
        compose.onNodeWithText("Mark verified").performClick()

        verified shouldBe 1
    }

    @Test
    fun `Edit, Delete and Split call back, and Edit and Delete dim while an action is under way`() {
        show(state(plain))
        compose.onNodeWithText("Edit").assertIsEnabled().performClick()
        compose.onNodeWithText("Delete").assertIsEnabled().performClick()
        compose.onNodeWithText("Split into items").performClick()

        listOf(edited, deleted, split) shouldBe listOf(1, 1, 1)
    }

    @Test
    fun `Edit and Delete are dim while an action is under way`() {
        show(state(plain).copy(busy = true))

        compose.onNodeWithText("Edit").assertIsNotEnabled()
        compose.onNodeWithText("Delete").assertIsNotEnabled()
    }

    @Test
    fun `a transaction that is not found draws the message and no action`() {
        show(TransactionDetailUiState(loaded = true, notFound = true))

        has("That transaction no longer exists") shouldBe true
        has("Edit") shouldBe false
        has("Delete") shouldBe false
        compose.onNodeWithContentDescription("Back").assertExists()
    }

    @Test
    fun `the history is a heading with its entries under it, newest first`() {
        val entries =
            listOf(
                HistoryFixtures.txn("e1", "2026-11-10T06:00:00Z", AuditAction.CREATE),
                HistoryFixtures.txn("e2", "2026-11-11T06:00:00Z", AuditAction.UPDATE, "title" to ("A" to "B")),
            )
        show(state(plain).copy(history = HistoryRead(entries, HistoryFixtures.names, null)))

        val heading = compose.onNodeWithText("History").fetchSemanticsNode()
        heading.config.contains(SemanticsProperties.Heading) shouldBe true
        val edited = compose.onAllNodesWithContentDescription("Edited", substring = true).fetchSemanticsNodes().single()
        val created =
            compose
                .onAllNodesWithContentDescription(
                    "Created",
                    substring = true,
                ).fetchSemanticsNodes()
                .single()
        (edited.boundsInRoot.top < created.boundsInRoot.top) shouldBe true
    }
}
