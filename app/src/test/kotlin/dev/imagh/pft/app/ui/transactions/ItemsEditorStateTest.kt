package dev.imagh.pft.app.ui.transactions

import dev.imagh.pft.app.ui.common.FieldError
import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.app.ui.transactions.EntryFixtures.dining
import dev.imagh.pft.app.ui.transactions.EntryFixtures.groceries
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.ids.TransactionLineId
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.validation.LedgerLimits
import dev.imagh.pft.money.Paise
import io.kotest.matchers.shouldBe
import org.junit.Test

/**
 * The items editor's state (slice C C4c, IT C4b): splitting the plain form, the remaining or over-by figure, Add,
 * Remove (down to one item the plain form returns), Fill remaining and the live amount error. All pure state, no
 * database: the reducer [afterItems] and the figures read off a [TransactionEditUiState].
 */
class ItemsEditorStateTest {
    private val trip = TagId("t-trip")
    private val gift = TagId("t-gift")
    private val lineId = TransactionLineId("line-1")

    /** A loaded plain expense of [amount] rupees whose one item has a category, tags, a note and an id. */
    private fun plain(amount: String = "2,000.00") =
        TransactionEditUiState(
            loaded = true,
            type = TransactionType.EXPENSE,
            amount = FieldState(amount),
            accountId = AccountId("a-hdfc"),
            categoryId = groceries,
            tagIds = setOf(trip, gift),
            lineId = lineId,
            lineNote = "milk",
        )

    /** A split form of [total] whose items have the given amount texts (categories alternate, keys are 0..). */
    private fun split(
        total: String,
        vararg amounts: String,
    ) = plain(total).copy(
        categoryId = null,
        tagIds = emptySet(),
        lineId = null,
        lineNote = null,
        items = amounts.mapIndexed { index, text -> ItemState(index, amount = FieldState(text)) },
        nextItemKey = amounts.size,
    )

    private fun TransactionEditUiState.amounts() = items.map { it.amount.text }

    // --- Split

    @Test
    fun `splitting a plain form makes two items, the first carrying the item's category, tags, note and id`() {
        val form = plain().afterItems(ItemsChange.Split)

        form.itemised shouldBe true
        form.items.size shouldBe 2
        val (first, second) = form.items
        first.categoryId shouldBe groceries
        first.tagIds shouldBe setOf(trip, gift)
        first.id shouldBe lineId
        first.note.text shouldBe "milk"
        first.amount.text shouldBe ""
        second shouldBe ItemState(key = second.key)
        (first.key == second.key) shouldBe false
        form.categoryId shouldBe null
        form.tagIds shouldBe emptySet()
        form.balance shouldBe ItemsBalance.Left(Paise(200_000))
    }

    @Test
    fun `a transfer cannot be split`() {
        val transfer = plain().copy(type = TransactionType.TRANSFER)

        transfer.afterItems(ItemsChange.Split) shouldBe transfer
    }

    @Test
    fun `splitting an already split form changes nothing`() {
        val form = split("2,000.00", "1,200.00", "")

        form.afterItems(ItemsChange.Split) shouldBe form
    }

    // --- Remaining or over by

    @Test
    fun `the remaining figure falls as items are filled, to exactly zero`() {
        split("2,000.00", "", "", "").balance shouldBe ItemsBalance.Left(Paise(200_000))
        split("2,000.00", "1,200", "", "").balance shouldBe ItemsBalance.Left(Paise(80_000))
        split("2,000.00", "1,200", "300", "").balance shouldBe ItemsBalance.Left(Paise(50_000))
        split("2,000.00", "1,200", "300", "500").balance shouldBe ItemsBalance.Left(Paise.ZERO)
    }

    @Test
    fun `over-allocation is a non-negative Over magnitude, never a negative Paise`() {
        val over = split("2,000.00", "1,200", "900.50").balance

        over shouldBe ItemsBalance.Over(Paise(10_050))
        (over as ItemsBalance.Over).magnitude.value shouldBe 10_050
    }

    @Test
    fun `an invalid or blank item counts as zero and the total decides whether there is anything to split`() {
        split("2,000.00", "abc", "500").balance shouldBe ItemsBalance.Left(Paise(150_000))
        split("", "500", "").balance shouldBe ItemsBalance.NoTotal
        split("0", "500", "").balance shouldBe ItemsBalance.NoTotal
        split("x1", "500", "").balance shouldBe ItemsBalance.NoTotal
    }

    @Test
    fun `an item of zero adds nothing and a negative one is not an amount`() {
        split("100", "0", "-5").balance shouldBe ItemsBalance.Left(Paise(10_000))
    }

    @Test
    fun `the remaining figure is exact to the paisa with the largest amounts`() {
        val max = "1,00,00,00,00,000.00"
        split(max, max, "0.01").balance shouldBe ItemsBalance.Over(Paise(1))
        split(max, "99,99,99,99,999.99", "0.01").balance shouldBe ItemsBalance.Left(Paise.ZERO)
    }

    @Test
    fun `Save is blocked while the items do not add up and for a plain form never`() {
        split("2,000.00", "1,200", "").itemsUnbalanced shouldBe true
        split("2,000.00", "1,200", "900").itemsUnbalanced shouldBe true
        split("", "1,200", "800").itemsUnbalanced shouldBe true
        split("2,000.00", "1,200", "800").itemsUnbalanced shouldBe false
        plain().itemsUnbalanced shouldBe false
    }

    // --- Add

    @Test
    fun `Add appends an empty item with a fresh key`() {
        val form = split("2,000.00", "1,200", "").afterItems(ItemsChange.Add)

        form.items.size shouldBe 3
        form.items.last() shouldBe ItemState(key = form.items.last().key)
        form.items
            .map { it.key }
            .toSet()
            .size shouldBe 3
    }

    @Test
    fun `a removed item's key is not handed out again, and added items never share one`() {
        val form =
            split("2,000.00", "1", "2", "3")
                .afterItems(ItemsChange.Remove(2))
                .afterItems(ItemsChange.Add)
                .afterItems(ItemsChange.Add)

        form.items.size shouldBe 4
        form.items
            .map { it.key }
            .toSet()
            .size shouldBe 4
        (2 in form.items.map { it.key }) shouldBe false
    }

    @Test
    fun `Add is allowed up to the limit and refused at it`() {
        val limit = LedgerLimits.MAX_LINES_PER_TRANSACTION
        val belowLimit = split("2,000.00", *Array(limit - 1) { "" })
        val atLimit = belowLimit.afterItems(ItemsChange.Add)

        belowLimit.canAddItem shouldBe true
        atLimit.items.size shouldBe limit
        atLimit.canAddItem shouldBe false
        atLimit.afterItems(ItemsChange.Add) shouldBe atLimit
    }

    // --- Remove

    @Test
    fun `removing one of three items keeps the other two in order`() {
        val form = split("2,000.00", "1", "2", "3").afterItems(ItemsChange.Remove(1))

        form.amounts() shouldBe listOf("1", "3")
        form.itemised shouldBe true
    }

    @Test
    fun `removing an item that is not there changes nothing`() {
        val form = split("2,000.00", "1", "2")

        form.afterItems(ItemsChange.Remove(99)) shouldBe form
    }

    @Test
    fun `removing down to one item restores the plain form with that item's category, tags, note and id`() {
        val form =
            split("2,000.00", "1,200", "800")
                .let { start ->
                    start.copy(
                        items =
                            start.items.mapIndexed { index, item ->
                                if (index == 1) {
                                    item.copy(
                                        id = lineId,
                                        categoryId = dining,
                                        tagIds = setOf(gift),
                                        note = FieldState("dinner"),
                                    )
                                } else {
                                    item
                                }
                            },
                    )
                }.afterItems(ItemsChange.Remove(0))

        form.itemised shouldBe false
        form.items shouldBe emptyList()
        form.categoryId shouldBe dining
        form.tagIds shouldBe setOf(gift)
        form.lineId shouldBe lineId
        form.lineNote shouldBe "dinner"
        // The amount is the transaction's, not the removed or surviving item's.
        form.amount.text shouldBe "2,000.00"
        form.itemsUnbalanced shouldBe false
    }

    @Test
    fun `an item with a blank note keeps no note when it becomes the plain form's item`() {
        val form = split("100", "60", "40").afterItems(ItemsChange.Remove(0))

        form.lineNote shouldBe null
        form.lineId shouldBe null
    }

    // --- Fill remaining

    @Test
    fun `Fill sets an item to what the other items leave`() {
        val form = split("2,000.00", "1,200", "300", "")

        form.afterItems(ItemsChange.Fill(2)).amounts() shouldBe listOf("1,200", "300", "500.00")
        form.afterItems(ItemsChange.Fill(2)).balance shouldBe ItemsBalance.Left(Paise.ZERO)
    }

    @Test
    fun `Fill on an item that already has an amount replaces it`() {
        val form = split("2,000.00", "1,200", "300", "100")

        form.fillAmount(1) shouldBe Paise(70_000)
        form.afterItems(ItemsChange.Fill(1)).amounts() shouldBe listOf("1,200", "700.00", "100")
    }

    @Test
    fun `Fill reads the figure in the form's own grouping and clears the item's error`() {
        val form =
            split("1,23,456.78", "", "").let {
                it.copy(items = it.items.map { item -> item.copy(amount = FieldState("x", FieldError.InvalidAmount)) })
            }

        val filled = form.afterItems(ItemsChange.Fill(0))

        filled.items.first().amount shouldBe FieldState("1,23,456.78")
    }

    @Test
    fun `Fill does nothing when nothing is left for the item or the amount is unknown`() {
        val full = split("2,000.00", "1,200", "800", "")
        val over = split("2,000.00", "2,500", "")
        val unknown = split("", "", "")

        full.fillAmount(2) shouldBe null
        full.afterItems(ItemsChange.Fill(2)) shouldBe full
        over.fillAmount(1) shouldBe null
        unknown.fillAmount(0) shouldBe null
        unknown.afterItems(ItemsChange.Fill(0)) shouldBe unknown
        full.afterItems(ItemsChange.Fill(99)) shouldBe full
    }

    // --- Editing an item

    @Test
    fun `an invalid amount shows its error as it is typed and a valid or blank one shows none`() {
        val form = split("2,000.00", "", "")

        form.afterItems(ItemsChange.Amount(0, "abc")).items[0].amount shouldBe
            FieldState("abc", FieldError.InvalidAmount)
        form.afterItems(ItemsChange.Amount(0, "0")).items[0].amount shouldBe FieldState("0", FieldError.InvalidAmount)
        form.afterItems(ItemsChange.Amount(0, "-5")).items[0].amount shouldBe FieldState("-5", FieldError.InvalidAmount)
        form.afterItems(ItemsChange.Amount(0, "12.5")).items[0].amount shouldBe FieldState("12.5")
        form.afterItems(ItemsChange.Amount(0, "")).items[0].amount shouldBe FieldState("")
        form.afterItems(ItemsChange.Amount(1, "abc")).items[0].amount shouldBe FieldState("")
    }

    @Test
    fun `typing again clears the error and the typed text is never altered`() {
        val bad = split("2,000.00", "", "").afterItems(ItemsChange.Amount(0, " 12,5 "))

        bad.items[0].amount.text shouldBe " 12,5 "
        bad
            .afterItems(ItemsChange.Amount(0, "125"))
            .items[0]
            .amount.error shouldBe null
    }

    @Test
    fun `category, tags and note edit only their own item`() {
        val form =
            split("2,000.00", "", "")
                .afterItems(ItemsChange.Category(1, CategoryId("c-travel")))
                .afterItems(ItemsChange.Tags(1, setOf(trip)))
                .afterItems(ItemsChange.Note(1, "  taxi "))

        form.items[0] shouldBe ItemState(0)
        form.items[1].categoryId shouldBe CategoryId("c-travel")
        form.items[1].tagIds shouldBe setOf(trip)
        form.items[1].note shouldBe FieldState("  taxi ")
    }

    @Test
    fun `any change to an item clears the save-failed notice`() {
        val failed = split("2,000.00", "", "").copy(saveFailed = true)

        failed.afterItems(ItemsChange.Amount(0, "5")).saveFailed shouldBe false
        failed.afterItems(ItemsChange.Add).saveFailed shouldBe false
        failed.afterItems(ItemsChange.Remove(0)).saveFailed shouldBe false
        failed.afterItems(ItemsChange.Note(0, "x")).saveFailed shouldBe false
    }
}
