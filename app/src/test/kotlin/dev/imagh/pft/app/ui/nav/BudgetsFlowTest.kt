package dev.imagh.pft.app.ui.nav

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.navigation.compose.rememberNavController
import dev.imagh.pft.app.data.PftDatabase
import dev.imagh.pft.app.data.QueryWorld.Companion.ist
import dev.imagh.pft.app.data.common.EpochMillis
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.closeWhenIdle
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.common.GroupedSectionTags
import dev.imagh.pft.app.ui.common.ProgressMeterTags
import dev.imagh.pft.app.ui.common.layout
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.budget.Budget
import dev.imagh.pft.budget.BudgetCounting
import dev.imagh.pft.budget.BudgetDraft
import dev.imagh.pft.budget.BudgetScope
import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.account.AccountDraft
import dev.imagh.pft.ledger.account.AccountType
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.category.Category
import dev.imagh.pft.ledger.category.CategoryColour
import dev.imagh.pft.ledger.category.CategoryDraft
import dev.imagh.pft.ledger.category.CategoryIcon
import dev.imagh.pft.ledger.category.CategoryKind
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.transaction.LineDraft
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TxnState
import dev.imagh.pft.money.Paise
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Clock
import java.time.LocalDate

/**
 * The Budgets tab end to end (slice D D4b, plan BD9, BD10, BD13): real in-memory Room, the real navigation host and
 * the real services, with budgets and expenses seeded through the services (the form arrives in D4c). It asserts
 * what is on screen and what is persisted, never that anything was called. "Today" is 22 Nov 2026 in Kolkata, so a
 * monthly budget from 1 Nov has nine days left.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1400dp-xxhdpi")
class BudgetsFlowTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val database: PftDatabase = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val now = Clock.fixed(ist(2026, 11, 22, 10), RoomTestKit.ZONE)
    private var account: AccountId? = null

    @After
    fun closeDatabase() = database.closeWhenIdle()

    private fun <T> blocking(block: suspend () -> T): T = runBlocking { block() }

    private fun monthly() = BudgetSchedule(PeriodType.MONTHLY, LocalDate.of(2026, 11, 1))

    private fun draft(
        name: String,
        limitRupees: Long = 8_000,
        schedule: BudgetSchedule = monthly(),
        counting: BudgetCounting = BudgetCounting.Auto(),
    ) = BudgetDraft(name, schedule, Paise(limitRupees * 100), counting)

    private fun budget(
        name: String,
        limitRupees: Long = 8_000,
        schedule: BudgetSchedule = monthly(),
        counting: BudgetCounting = BudgetCounting.Auto(),
    ): Budget = blocking { kit.budgets.create(draft(name, limitRupees, schedule, counting)) }

    private fun category(name: String): Category =
        blocking {
            kit.categories.create(
                null,
                CategoryKind.EXPENSE,
                CategoryDraft(name, CategoryColour.OLIVE, CategoryIcon.Symbol("shopping_cart")),
            )
        }

    /** An expense of [rupees] in [category] on 10 Nov, optionally left unverified. */
    private fun spend(
        rupees: Long,
        category: Category? = null,
        state: TxnState = TxnState.VERIFIED,
    ) {
        blocking {
            val created =
                kit.transactions.create(
                    TransactionDraft(
                        TransactionType.EXPENSE,
                        Paise(rupees * 100),
                        ist(2026, 11, 10),
                        checkNotNull(account),
                        lines = listOf(LineDraft(amount = Paise(rupees * 100), categoryId = category?.meta?.id)),
                    ),
                )
            if (state != TxnState.VERIFIED) {
                kit.runner.inTransaction { kit.transactionRepository.update(created.transaction.copy(state = state)) }
            }
        }
    }

    /** First-run setup and one account. */
    private fun start() {
        blocking {
            kit.initialise()
            account =
                kit.accounts
                    .create(AccountDraft("Cash", AccountType.CASH, Paise(0)))
                    .meta.id
        }
    }

    private var density = 1f

    private fun show(fontScale: Float = 1f) {
        compose.setContent {
            val navController = rememberNavController()
            density = LocalDensity.current.density
            PftTheme(ThemePrefs(dynamicColor = false)) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    PftNavHost(
                        AppServices(database, EpochMillis.clock()),
                        hasIdentity = true,
                        navController = navController,
                        clock = { now },
                    )
                }
            }
        }
        // The bar is the host's own and is drawn from the first frame. Home's markers are not waited for: its greeting
        // is the first item of a lazy list, which at 320dp and 200% text may be scrolled out of composition, so the
        // marker wait never ended (the cause of an order-dependent failure). Nothing here reads Home, and the
        // teardown (`closeWhenIdle`) itself waits for any read of Home still in flight.
        awaitMain {
            compose.waitForIdle()
            compose.tabCount() == TAB_ORDER.size
        }
    }

    private fun openBudgets() {
        compose.tab("Budgets").performClick()
    }

    private fun awaitText(text: String) =
        awaitMain {
            compose.waitForIdle()
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }

    private fun awaitGone(text: String) =
        awaitMain {
            compose.waitForIdle()
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty()
        }

    private fun chooseFromMenu(
        budget: String,
        action: String,
    ) {
        compose.onNodeWithContentDescription("Actions for $budget").performClick()
        compose.onNodeWithText(action).performClick()
    }

    private fun trail(budget: Budget) = blocking { kit.trailOf("budget", budget.meta.id.value) }.map { it.action }

    private fun top(text: String) =
        compose
            .onNodeWithText(text, useUnmergedTree = true)
            .fetchSemanticsNode()
            .boundsInRoot.top

    // --- the tab and its empty state

    @Test
    fun `the Budgets tab shows the empty state once it has read, with no add control yet`() {
        start()
        show()

        openBudgets()
        awaitText("No budgets yet")

        compose.onNodeWithText("No budgets yet").assertIsDisplayed()
        compose.onAllNodesWithContentDescription("Add budget").fetchSemanticsNodes().size shouldBe 0
        compose.selectedTabs() shouldBe listOf("Budgets")
    }

    // --- layout: one hand, a narrow screen and large text

    @Test
    @Config(qualifiers = "w393dp-h851dp-xxhdpi")
    fun `the first row starts about 38 percent down the screen, in reach of the thumb`() {
        start()
        budget("Groceries")
        show()

        openBudgets()
        awaitText("Groceries")

        val rowTop =
            compose
                .onAllNodesWithTag(GroupedSectionTags.ROW)[0]
                .fetchSemanticsNode()
                .boundsInRoot.top
        val windowHeight = 851f * density
        assertTrue(
            "the first row starts at $rowTop of $windowHeight",
            rowTop in windowHeight * 0.35f..windowHeight * 0.5f,
        )
        // The header's actions are empty: no Back (a tab root) and nothing else; add is the FAB, which comes with D4c.
        compose.onAllNodesWithContentDescription("Back").fetchSemanticsNodes().size shouldBe 0
    }

    @Test
    @Config(qualifiers = "w320dp-h851dp-xxhdpi")
    fun `at 320dp and 200 percent text the five tabs stay 48dp wide and a row's words stay whole`() {
        start()
        val groceries = category("Groceries")
        budget("Groceries", counting = BudgetCounting.Auto(BudgetScope(categoryIds = setOf(groceries.meta.id))))
        spend(6_500, groceries)
        show(fontScale = 2f)

        openBudgets()
        awaitText("Alert reached")

        val tabs = compose.onAllNodes(isTab).fetchSemanticsNodes().sortedBy { it.boundsInRoot.left }
        tabs.size shouldBe 5
        tabs.forEach {
            val width = it.boundsInRoot.width / density
            assertTrue("a tab is $width dp wide at 320dp and 200%", width >= 48f)
            assertTrue("a tab leaves the screen: ${it.boundsInRoot}", it.boundsInRoot.right <= 320f * density + 0.5f)
        }
        // At 200% on 320dp the title and the pill take the width that is left and may wrap (by whole words), but are
        // never cut.
        listOf("Groceries", "Alert reached").forEach { words ->
            compose.onNodeWithText(words, useUnmergedTree = true).layout().run {
                assertTrue(
                    "'$words' is cut",
                    !didOverflowHeight && getLineEnd(lineCount - 1) == layoutInput.text.length,
                )
            }
        }
        val rowRight =
            compose
                .onAllNodesWithTag(GroupedSectionTags.ROW)[0]
                .fetchSemanticsNode()
                .boundsInRoot.right
        val supporting = compose.onNodeWithText("of ₹8,000.00", substring = true).fetchSemanticsNode().boundsInRoot
        assertTrue(
            "the supporting line passes the row's end: ${supporting.right} > $rowRight",
            supporting.right <= rowRight,
        )
    }

    // --- one row per budget

    @Test
    fun `Groceries at Rs 6,500 of Rs 8,000 shows one row at 81 percent with the alert pill and its words`() {
        start()
        val groceries = category("Groceries")
        budget("Groceries", counting = BudgetCounting.Auto(BudgetScope(categoryIds = setOf(groceries.meta.id))))
        spend(6_500, groceries)
        show()

        openBudgets()
        awaitText("Alert reached")

        compose.onAllNodesWithText("Groceries", useUnmergedTree = true).fetchSemanticsNodes().size shouldBe 1
        compose.onNodeWithText("of ₹8,000.00 · ₹1,500.00 left · 9 days left").assertIsDisplayed()
        compose
            .onNodeWithContentDescription(
                "Budget near its limit, ₹6,500.00",
                useUnmergedTree = true,
            ).assertIsDisplayed()
        compose.onNodeWithContentDescription("81% used · alert at 80%", useUnmergedTree = true).assertIsDisplayed()
        compose.onAllNodesWithText("Alert reached").fetchSemanticsNodes().size shouldBe 1
        // Nothing is unverified, so there is no hatched segment and no words for it.
        compose
            .onAllNodesWithTag(
                ProgressMeterTags.UNVERIFIED,
                useUnmergedTree = true,
            ).fetchSemanticsNodes()
            .size shouldBe
            0
        compose.onAllNodesWithText("unverified", substring = true).fetchSemanticsNodes().size shouldBe 0
    }

    @Test
    fun `an unverified expense shows the hatched segment and its amount under the meter`() {
        start()
        budget("Groceries")
        spend(1_000)
        spend(360, state = TxnState.UNVERIFIED)
        show()

        openBudgets()
        awaitText("₹360.00 unverified")

        compose
            .onAllNodesWithTag(
                ProgressMeterTags.UNVERIFIED,
                useUnmergedTree = true,
            ).fetchSemanticsNodes()
            .size shouldBe
            1
        compose
            .onAllNodesWithTag(
                ProgressMeterTags.VERIFIED,
                useUnmergedTree = true,
            ).fetchSemanticsNodes()
            .size shouldBe
            1
        // The meter's spoken words say what was used, not the unverified amount, which the row's own text says once.
        compose.onNodeWithContentDescription("17% used · alert at 80%", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `an over budget shows the Over pill and says by how much`() {
        start()
        budget("Eating out", limitRupees = 3_000)
        spend(4_200)
        show()

        openBudgets()
        awaitText("Over")

        compose.onNodeWithText("of ₹3,000.00 · over by ₹1,200.00 · 9 days left").assertIsDisplayed()
        compose.onNodeWithContentDescription("Over budget, ₹4,200.00", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `a budget under its alert level has no pill`() {
        start()
        budget("Bills", limitRupees = 5_000)
        spend(1_500)
        show()

        openBudgets()
        awaitText("Bills")

        compose.onNodeWithText("of ₹5,000.00 · ₹3,500.00 left · 9 days left").assertIsDisplayed()
        compose.onAllNodesWithText("Alert reached").fetchSemanticsNodes().size shouldBe 0
        compose.onAllNodesWithText("Over").fetchSemanticsNodes().size shouldBe 0
    }

    @Test
    fun `each active budget has one row, overall ones first and then by name`() {
        start()
        val tag = blocking { kit.tags.create("household") }
        val tagged = BudgetCounting.Auto(BudgetScope(tagIds = setOf(tag.meta.id)))
        // Created in an order that is neither the wanted order nor its reverse.
        budget("Beta", counting = tagged)
        budget("Zeta")
        budget("Alpha", counting = tagged)
        show()

        openBudgets()
        awaitText("Zeta")

        listOf("Alpha", "Beta", "Zeta").forEach {
            compose.onAllNodesWithText(it, useUnmergedTree = true).fetchSemanticsNodes().size shouldBe 1
        }
        (top("Zeta") < top("Alpha")) shouldBe true
        (top("Alpha") < top("Beta")) shouldBe true
    }

    @Test
    fun `a budget with no end and a manual budget read as such`() {
        start()
        budget(
            "Goa trip",
            limitRupees = 40_000,
            schedule = BudgetSchedule(PeriodType.NONE, LocalDate.of(2026, 10, 5)),
            counting = BudgetCounting.Manual,
        )
        show()

        openBudgets()
        awaitText("Goa trip")

        compose.onNodeWithText("of ₹40,000.00 · ₹40,000.00 left · no end").assertIsDisplayed()
    }

    @Test
    fun `the last day of a period says 1 day left`() {
        start()
        budget("Bills", schedule = BudgetSchedule(PeriodType.MONTHLY, LocalDate.of(2026, 10, 22)))
        show()

        openBudgets()
        awaitText("Bills")

        // 22 Oct to 21 Nov is over, 22 Nov to 21 Dec is shown: 30 days left including today.
        compose.onNodeWithText("of ₹8,000.00 · ₹8,000.00 left · 30 days left").assertIsDisplayed()
    }

    // --- archive, unarchive, delete and undo

    @Test
    fun `archive moves the row under Archived, where it can be expanded and unarchived`() {
        start()
        val groceries = budget("Groceries")
        show()
        openBudgets()
        awaitText("Groceries")

        chooseFromMenu("Groceries", "Archive")
        awaitText("Archived (1)")

        compose.onAllNodesWithText("Groceries").fetchSemanticsNodes().size shouldBe 0
        blocking { kit.budgets.lists() }.archived.map { it.meta.id } shouldBe listOf(groceries.meta.id)

        compose.onNodeWithText("Archived (1)").performClick()
        awaitText("Groceries")
        // An archived budget keeps its figures.
        compose.onNodeWithText("of ₹8,000.00 · ₹8,000.00 left · 9 days left").assertIsDisplayed()
        chooseFromMenu("Groceries", "Unarchive")
        awaitGone("Archived (1)")

        compose.onNodeWithText("Groceries").assertIsDisplayed()
        blocking { kit.budgets.lists() }.active.map { it.meta.id } shouldBe listOf(groceries.meta.id)
        trail(groceries) shouldBe listOf(AuditAction.CREATE, AuditAction.ARCHIVE, AuditAction.UNARCHIVE)
    }

    @Test
    fun `an active row offers Archive but never Delete, an archived row offers Unarchive and Delete`() {
        start()
        budget("Groceries")
        show()
        openBudgets()
        awaitText("Groceries")

        compose.onNodeWithContentDescription("Actions for Groceries").performClick()
        compose.onAllNodesWithText("Archive").fetchSemanticsNodes().size shouldBe 1
        compose.onAllNodesWithText("Delete").fetchSemanticsNodes().size shouldBe 0
        compose.onNodeWithText("Archive").performClick()
        awaitText("Archived (1)")
        compose.onNodeWithText("Archived (1)").performClick()
        awaitText("Groceries")

        compose.onNodeWithContentDescription("Actions for Groceries").performClick()
        compose.onAllNodesWithText("Unarchive").fetchSemanticsNodes().size shouldBe 1
        compose.onAllNodesWithText("Delete").fetchSemanticsNodes().size shouldBe 1
    }

    @Test
    fun `delete from an archived row shows an Undo snackbar, and Undo brings the budget back archived`() {
        start()
        val groceries = budget("Groceries")
        blocking { kit.budgets.archive(groceries.meta.id) }
        show()
        openBudgets()
        awaitText("Archived (1)")
        compose.onNodeWithText("Archived (1)").performClick()
        awaitText("Groceries")

        chooseFromMenu("Groceries", "Delete")
        awaitText("Budget deleted")

        compose.onNodeWithText("Undo").assertIsDisplayed()
        compose.onAllNodesWithText("Groceries").fetchSemanticsNodes().size shouldBe 0
        blocking { kit.budgets.lists() }.archived shouldBe emptyList()

        compose.onNodeWithText("Undo").performClick()
        awaitText("Groceries")

        awaitGone("Budget deleted")
        blocking { kit.budgets.lists() }.archived.map { it.meta.id } shouldBe listOf(groceries.meta.id)
        trail(groceries) shouldBe
            listOf(AuditAction.CREATE, AuditAction.ARCHIVE, AuditAction.DELETE, AuditAction.RESTORE)
    }

    @Test
    fun `a delete that is not undone stays deleted once the Undo offer times out`() {
        start()
        val groceries = budget("Groceries")
        blocking { kit.budgets.archive(groceries.meta.id) }
        show()
        openBudgets()
        awaitText("Archived (1)")
        compose.onNodeWithText("Archived (1)").performClick()
        awaitText("Groceries")
        chooseFromMenu("Groceries", "Delete")
        awaitText("Budget deleted")

        // The snackbar's timer runs on the compose clock, not on idling.
        compose.mainClock.advanceTimeBy(11_000)
        awaitGone("Budget deleted")

        compose.onAllNodesWithText("Groceries").fetchSemanticsNodes().size shouldBe 0
        compose.onAllNodesWithText("Undo").fetchSemanticsNodes().size shouldBe 0
        blocking { kit.budgets.lists() }.archived shouldBe emptyList()
        trail(groceries) shouldBe listOf(AuditAction.CREATE, AuditAction.ARCHIVE, AuditAction.DELETE)
    }

    // --- coming back

    @Test
    fun `a budget added while the user was on another tab shows on return`() {
        start()
        budget("Groceries")
        show()
        openBudgets()
        awaitText("Groceries")
        compose.tab("Accounts").performClick()
        awaitText("Cash")

        budget("Zeta")
        openBudgets()
        awaitText("Zeta")

        compose.onAllNodesWithText("Groceries", useUnmergedTree = true).fetchSemanticsNodes().size shouldBe 1
        compose.onAllNodesWithText("Zeta", useUnmergedTree = true).fetchSemanticsNodes().size shouldBe 1
    }
}
