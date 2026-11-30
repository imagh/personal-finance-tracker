package dev.imagh.pft.app.ui.transactions

import dev.imagh.pft.app.data.QueryWorld.Companion.ist
import dev.imagh.pft.app.log.EntityKind
import dev.imagh.pft.app.log.LogEvent
import dev.imagh.pft.app.log.SafeLog
import dev.imagh.pft.app.ui.common.FieldError
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.ids.TransactionLineId
import dev.imagh.pft.ledger.transaction.LineDraft
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TransactionWithLines
import dev.imagh.pft.ledger.validation.LedgerLimits
import dev.imagh.pft.money.Paise
import io.kotest.matchers.shouldBe
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

/**
 * [TransactionEditViewModel] with the items editor (slice C C4c, IT C4b): saving a split transaction through core's
 * `Breakdown`, editing an itemised one so its items keep their ids, collapsing back to the plain form, the route's
 * `split` flag, the type rules while split, and a failed save. Real in-memory Room through [EditHarness]; the
 * editor's pure state is [ItemsEditorStateTest].
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TransactionEditViewModelItemsTest {
    private val h = EditHarness().start()

    @After
    fun closeDatabase() = h.close()

    private val groceries get() = h.world.groceries.meta.id
    private val dining get() = h.world.dining.meta.id
    private val travel get() = h.world.travel.meta.id
    private val trip get() = h.world.trip.meta.id
    private val gift get() = h.world.gift.meta.id

    private fun TransactionEditViewModel.keys() = state.value.items.map { it.key }

    private fun TransactionEditViewModel.amount(
        key: Int,
        text: String,
    ) = onItemsChange(ItemsChange.Amount(key, text))

    /** A new form of [total] on HDFC, split and with [amounts] typed into its items (more are added as needed). */
    private fun split(
        total: String,
        vararg amounts: String,
    ): TransactionEditViewModel {
        val vm = h.open()
        vm.onTextChange(EditField.AMOUNT, total)
        vm.onAccountPick(h.world.bank.meta.id)
        vm.onItemsChange(ItemsChange.Split)
        while (vm.state.value.items.size < amounts.size) vm.onItemsChange(ItemsChange.Add)
        vm.keys().zip(amounts).forEach { (key, text) -> vm.amount(key, text) }
        return vm
    }

    private fun TransactionEditViewModel.saveAndWait(): TransactionEditViewModel {
        submit()
        h.awaitSaveEnd(this)
        return this
    }

    /** A stored expense of Rs 2,000 with three items: 1,200 Groceries (Trip, "milk"), 300 Dining, 500 Travel. */
    private fun itemised(): TransactionWithLines =
        h.blocking {
            h.kit.transactions.create(
                TransactionDraft(
                    TransactionType.EXPENSE,
                    Paise(200_000),
                    ist(2026, 11, 3, 18, 45),
                    h.world.bank.meta.id,
                    title = "Shopping",
                    lines =
                        listOf(
                            LineDraft(null, Paise(120_000), groceries, setOf(trip), "milk"),
                            LineDraft(null, Paise(30_000), dining),
                            LineDraft(null, Paise(50_000), travel),
                        ),
                ),
            )
        }

    private fun plainExpense(): TransactionWithLines =
        h.blocking {
            h.kit.transactions.create(
                TransactionDraft(
                    TransactionType.EXPENSE,
                    Paise(200_000),
                    ist(2026, 11, 3, 18, 45),
                    h.world.bank.meta.id,
                    lines = listOf(LineDraft(null, Paise(200_000), groceries, setOf(trip), "milk")),
                ),
            )
        }

    private fun lineTrail(id: TransactionLineId) =
        h.blocking { h.kit.trailOf("transaction_line", id.value) }.map { it.action }

    // --- Saving a split new transaction

    @Test
    fun `a new expense split into three items saves one transaction whose items add up, in the order typed`() {
        val vm = split("2,000.00", "1,200", "300", "500")
        val (a, b, c) = vm.keys()
        vm.onItemsChange(ItemsChange.Category(a, groceries))
        vm.onItemsChange(ItemsChange.Tags(a, setOf(trip, gift)))
        vm.onItemsChange(ItemsChange.Note(a, "  milk "))
        vm.onItemsChange(ItemsChange.Category(b, dining))
        vm.onItemsChange(ItemsChange.Category(c, travel))

        vm.saveAndWait()

        vm.state.value.saved shouldBe true
        val stored = h.only()
        stored.transaction.amount shouldBe Paise(200_000)
        stored.lines.map { it.amount } shouldBe listOf(Paise(120_000), Paise(30_000), Paise(50_000))
        stored.lines.map { it.categoryId } shouldBe listOf(groceries, dining, travel)
        stored.lines.map { it.tagIds } shouldBe listOf(setOf(trip, gift), emptySet(), emptySet())
        stored.lines.map { it.note } shouldBe listOf("milk", null, null)
        stored.lines.fold(Paise.ZERO) { sum, line -> sum + line.amount } shouldBe stored.transaction.amount
    }

    @Test
    fun `the largest number of items saves`() {
        val max = LedgerLimits.MAX_LINES_PER_TRANSACTION
        val vm = split("5,000", *Array(max) { "100" })

        vm.state.value.items.size shouldBe max
        vm.saveAndWait()

        vm.state.value.saved shouldBe true
        h.only().lines.size shouldBe max
    }

    // --- What is refused

    private fun TransactionEditViewModel.assertNothingWritten(check: (TransactionEditUiState) -> Unit) {
        val rows = h.auditRows()
        saveAndWait()
        check(state.value)
        state.value.saved shouldBe false
        state.value.saving shouldBe false
        h.storedIds() shouldBe emptyList()
        h.auditRows() shouldBe rows
    }

    @Test
    fun `Save with items that do not add up writes nothing and shows no failure message`() {
        val vm = split("2,000.00", "1,200", "300")
        ShadowLog.clear()

        vm.assertNothingWritten { it.saveFailed shouldBe false }
        ShadowLog.getLogs().filter { it.tag == SafeLog.TAG } shouldBe emptyList()
    }

    @Test
    fun `Save with items over the amount writes nothing`() {
        split("2,000.00", "1,200", "900").assertNothingWritten { it.saveFailed shouldBe false }
    }

    @Test
    fun `a bad item amount keeps its error and nothing is saved even when the others add up`() {
        val vm = split("2,000.00", "abc", "2,000")

        vm.assertNothingWritten { it.items[0].amount.error shouldBe FieldError.InvalidAmount }
    }

    @Test
    fun `an item of zero keeps its error and nothing is saved even when the others add up`() {
        val vm = split("2,000.00", "2,000", "0")

        vm.assertNothingWritten {
            it.items[1].amount.error shouldBe FieldError.InvalidAmount
            it.saveFailed shouldBe false
        }
    }

    @Test
    fun `a blank item amount is Required on Save`() {
        val vm = split("2,000.00", "2,000", "")

        vm.assertNothingWritten {
            it.items[1].amount.error shouldBe FieldError.Required
            it.items[0].amount.error shouldBe null
        }
    }

    @Test
    fun `an item note over the limit is TooLong on that item and nothing is saved`() {
        val vm = split("2,000.00", "1,000", "1,000")
        vm.onItemsChange(ItemsChange.Note(vm.keys()[1], "n".repeat(LedgerLimits.MAX_LINE_NOTE_LENGTH + 1)))

        vm.assertNothingWritten {
            it.items[1].note.error shouldBe FieldError.TooLong(LedgerLimits.MAX_LINE_NOTE_LENGTH)
            it.items[0].note.error shouldBe null
        }
    }

    @Test
    fun `a zero amount on the form is refused before the items are looked at`() {
        val vm = split("0", "0", "0")

        vm.assertNothingWritten { it.amount.error shouldBe FieldError.InvalidAmount }
    }

    // --- Opening and editing an itemised transaction

    @Test
    fun `an itemised transaction opens in the items editor with every item as stored`() {
        val saved = itemised()

        val state = h.open(saved.transaction.meta.id.value).state.value

        state.notFound shouldBe false
        state.itemised shouldBe true
        state.amount.text shouldBe "2,000.00"
        state.items.map { it.id } shouldBe saved.lines.map { it.meta.id }
        state.items.map { it.amount.text } shouldBe listOf("1,200.00", "300.00", "500.00")
        state.items.map { it.categoryId } shouldBe listOf(groceries, dining, travel)
        state.items.map { it.tagIds } shouldBe listOf(setOf(trip), emptySet(), emptySet())
        state.items.map { it.note.text } shouldBe listOf("milk", "", "")
        state.items
            .map { it.key }
            .toSet()
            .size shouldBe 3
        state.balance shouldBe ItemsBalance.Left(Paise.ZERO)
        state.categoryId shouldBe null
    }

    @Test
    fun `a stored transaction with no live item opens as not found, never as an empty form`() {
        val row = h.blocking { h.world.row("no-items", ist(2026, 11, 3, 18, 45)) }

        val state = h.open(row.meta.id.value).state.value

        state.notFound shouldBe true
        state.items shouldBe emptyList()
    }

    @Test
    fun `editing two items keeps every item's id and audits only the items that changed`() {
        val saved = itemised()
        val ids = saved.lines.map { it.meta.id }
        val vm = h.open(saved.transaction.meta.id.value)
        val (_, b, c) = vm.keys()

        vm.amount(b, "250")
        vm.amount(c, "550")
        vm.saveAndWait()

        vm.state.value.saved shouldBe true
        val after = h.only()
        after.lines.map { it.meta.id } shouldBe ids
        after.lines.map { it.amount } shouldBe listOf(Paise(120_000), Paise(25_000), Paise(55_000))
        lineTrail(ids[0]) shouldBe listOf(AuditAction.CREATE)
        lineTrail(ids[1]) shouldBe listOf(AuditAction.CREATE, AuditAction.UPDATE)
        lineTrail(ids[2]) shouldBe listOf(AuditAction.CREATE, AuditAction.UPDATE)
    }

    @Test
    fun `removing an item leaves the rest short, and Fill remaining then lets the edit save`() {
        val saved = itemised()
        val ids = saved.lines.map { it.meta.id }
        val vm = h.open(saved.transaction.meta.id.value)
        val (_, b, c) = vm.keys()

        vm.onItemsChange(ItemsChange.Remove(c))
        vm.state.value.balance shouldBe ItemsBalance.Left(Paise(50_000))
        vm.state.value.itemsUnbalanced shouldBe true
        vm.onItemsChange(ItemsChange.Fill(b))
        vm.state.value.balance shouldBe ItemsBalance.Left(Paise.ZERO)
        vm.saveAndWait()

        vm.state.value.saved shouldBe true
        val after = h.only()
        after.lines.map { it.meta.id } shouldBe ids.take(2)
        after.lines.map { it.amount } shouldBe listOf(Paise(120_000), Paise(80_000))
        lineTrail(ids[2]) shouldBe listOf(AuditAction.CREATE, AuditAction.DELETE)
    }

    @Test
    fun `removing down to one item saves a plain transaction on that item, keeping its id, category, tags and note`() {
        val saved = itemised()
        val ids = saved.lines.map { it.meta.id }
        val vm = h.open(saved.transaction.meta.id.value)
        val (a, b, _) = vm.keys()

        vm.onItemsChange(ItemsChange.Remove(b))
        vm.onItemsChange(ItemsChange.Remove(vm.keys().last()))
        vm.state.value.itemised shouldBe false
        vm.state.value.categoryId shouldBe groceries
        vm.state.value.tagIds shouldBe setOf(trip)
        vm.saveAndWait()

        vm.state.value.saved shouldBe true
        val after = h.only()
        val line = after.lines.single()
        line.meta.id shouldBe ids[0]
        line.amount shouldBe Paise(200_000)
        line.categoryId shouldBe groceries
        line.tagIds shouldBe setOf(trip)
        line.note shouldBe "milk"
        (
            a in
                vm.state.value.items
                    .map { it.key }
        ) shouldBe false
        lineTrail(ids[1]) shouldBe listOf(AuditAction.CREATE, AuditAction.DELETE)
        lineTrail(ids[2]) shouldBe listOf(AuditAction.CREATE, AuditAction.DELETE)
    }

    @Test
    fun `an item category archived since is kept when only the title is edited`() {
        val saved = itemised()
        h.blocking { h.kit.categories.archive(dining) }
        val vm = h.open(saved.transaction.meta.id.value)

        vm.onTextChange(EditField.TITLE, "Shopping trip")
        vm.saveAndWait()

        vm.state.value.saved shouldBe true
        h.only().lines.map { it.categoryId } shouldBe listOf(groceries, dining, travel)
        h.only().transaction.title shouldBe "Shopping trip"
    }

    @Test
    fun `saving an itemised transaction untouched writes no audit entry`() {
        val saved = itemised()
        val vm = h.open(saved.transaction.meta.id.value)
        val rows = h.auditRows()

        vm.saveAndWait()

        vm.state.value.saved shouldBe true
        h.auditRows() shouldBe rows
    }

    // --- Splitting a stored plain transaction

    @Test
    fun `splitting a stored plain transaction keeps its item's id on the first item and adds the rest`() {
        val saved = plainExpense()
        val storedLine = saved.lines.single()
        val vm = h.open(saved.transaction.meta.id.value)

        vm.onItemsChange(ItemsChange.Split)
        val (a, b) = vm.keys()
        vm.state.value.items[0]
            .id shouldBe storedLine.meta.id
        vm.state.value.items[1]
            .id shouldBe null
        vm.amount(a, "1,500")
        vm.amount(b, "500")
        vm.onItemsChange(ItemsChange.Category(b, travel))
        vm.saveAndWait()

        vm.state.value.saved shouldBe true
        val after = h.only()
        after.lines.map { it.amount } shouldBe listOf(Paise(150_000), Paise(50_000))
        after.lines[0].meta.id shouldBe storedLine.meta.id
        after.lines[0].categoryId shouldBe groceries
        after.lines[0].tagIds shouldBe setOf(trip)
        after.lines[0].note shouldBe "milk"
        after.lines[1].categoryId shouldBe travel
        (after.lines[1].meta.id == storedLine.meta.id) shouldBe false
    }

    @Test
    fun `splitting and removing the new item again changes nothing stored`() {
        val saved = plainExpense()
        val vm = h.open(saved.transaction.meta.id.value)
        val rows = h.auditRows()

        vm.onItemsChange(ItemsChange.Split)
        vm.onItemsChange(ItemsChange.Remove(vm.keys()[1]))
        vm.saveAndWait()

        vm.state.value.saved shouldBe true
        h.auditRows() shouldBe rows
        h
            .only()
            .lines
            .single()
            .meta.id shouldBe
            saved.lines
                .single()
                .meta.id
    }

    // --- The route's split flag

    @Test
    fun `split=true opens a stored plain transaction already split, and only exactly true does`() {
        val saved = plainExpense()

        h
            .open(saved.transaction.meta.id.value, split = "true")
            .state.value.items.size shouldBe 2
        listOf("TRUE", "True", "1", "yes", "", "true ", "x".repeat(10_000)).forEach {
            h
                .open(saved.transaction.meta.id.value, split = it)
                .state.value.itemised shouldBe false
        }
        h
            .open(saved.transaction.meta.id.value)
            .state.value.itemised shouldBe false
    }

    @Test
    fun `split=true on a new form, an itemised transaction and a transfer`() {
        h
            .open(split = "true")
            .state.value.items.size shouldBe 2
        h
            .open(
                itemised()
                    .transaction.meta.id.value,
                split = "true",
            ).state.value.items.size shouldBe 3
        h
            .open(type = "TRANSFER", split = "true")
            .state.value.itemised shouldBe false
    }

    // --- Type rules while split

    @Test
    fun `switching a split expense to income clears every item's expense category and says so`() {
        val vm = split("2,000.00", "1,200", "800")
        val (a, b) = vm.keys()
        vm.onItemsChange(ItemsChange.Category(a, groceries))
        vm.onItemsChange(ItemsChange.Category(b, travel))

        vm.onTypeChange(TransactionType.INCOME)

        vm.state.value.type shouldBe TransactionType.INCOME
        vm.state.value.items
            .map { it.categoryId } shouldBe listOf(null, null)
        vm.state.value.categoryCleared shouldBe true
        vm.state.value.items
            .map { it.amount.text } shouldBe listOf("1,200", "800")
    }

    @Test
    fun `switching a split expense to income keeps an item with no category as it is`() {
        val vm = split("2,000.00", "1,200", "800")

        vm.onTypeChange(TransactionType.INCOME)

        vm.state.value.categoryCleared shouldBe false
    }

    @Test
    fun `a split form cannot become a transfer`() {
        val vm = split("2,000.00", "1,200", "800")

        vm.onTypeChange(TransactionType.TRANSFER)

        vm.state.value.type shouldBe TransactionType.EXPENSE
        vm.state.value.itemised shouldBe true
        vm.state.value.selectableTypes shouldBe listOf(TransactionType.EXPENSE, TransactionType.INCOME)
    }

    @Test
    fun `a plain new form can still become a transfer, and a split one that is made plain again can too`() {
        val vm = split("2,000.00", "1,200", "800")
        vm.onItemsChange(ItemsChange.Remove(vm.keys()[0]))

        vm.state.value.selectableTypes shouldBe
            listOf(TransactionType.EXPENSE, TransactionType.INCOME, TransactionType.TRANSFER)
        vm.onTypeChange(TransactionType.TRANSFER)
        vm.state.value.type shouldBe TransactionType.TRANSFER
    }

    // --- A failed save

    @Test
    fun `a failing save keeps the items, logs only the kind, and a retry saves once`() {
        val vm = split("2,000.00", "1,200", "800")
        vm.onItemsChange(ItemsChange.Note(vm.keys()[0], "Secret note 4321"))
        val items = vm.state.value.items
        h.failure = IllegalStateException("secret detail Secret note 4321 1200")
        ShadowLog.clear()

        vm.saveAndWait()

        vm.state.value.saveFailed shouldBe true
        vm.state.value.saving shouldBe false
        vm.state.value.items shouldBe items
        h.storedIds() shouldBe emptyList()
        ShadowLog.getLogs().filter { it.tag == SafeLog.TAG }.map { it.msg } shouldBe
            listOf(LogEvent.EntitySaveFailed(EntityKind.TRANSACTION).line())

        h.failure = null
        vm.saveAndWait()

        vm.state.value.saved shouldBe true
        h.only().lines.size shouldBe 2
        h.storedIds().size shouldBe 1
    }
}
