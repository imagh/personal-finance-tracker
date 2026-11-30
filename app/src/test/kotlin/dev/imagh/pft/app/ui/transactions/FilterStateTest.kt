package dev.imagh.pft.app.ui.transactions

import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.ledger.query.TransactionFilter
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.validation.LedgerLimits
import dev.imagh.pft.money.Paise
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.Test

/**
 * The filter the sheet builds (slice C C5c), as pure logic: what it hands to core, how the amount range maps to
 * whole rupees and paise, how the typed text is cut and when it counts as no text, what Clear does, and the chip
 * row (one chip per active filter, in a fixed order, removing only the one asked for).
 */
class FilterStateTest {
    private val groceries = CategoryId("c-groceries")
    private val travel = CategoryId("c-travel")
    private val hdfc = AccountId("a-hdfc")
    private val sbi = AccountId("a-sbi")
    private val asha = UserId("u-asha")

    private val names =
        FilterNames(
            categories = mapOf(groceries to "Groceries", travel to "Travel"),
            accounts = mapOf(hdfc to "HDFC", sbi to "SBI"),
            people = mapOf(asha to "Asha"),
        )

    private val texts =
        FilterTexts(
            type = { it.name.lowercase().replaceFirstChar(Char::titlecase) },
            amount = { low, high ->
                when {
                    low != null && high != null -> "Amount $low to $high"
                    low != null -> "Amount from $low"
                    else -> "Amount up to $high"
                }
            },
            title = { "Title $it" },
            notes = { "Notes $it" },
            unknown = "Unknown",
        )

    private fun FilterState.labels() = chips(names, texts).map { it.label }

    // --- What core receives

    @Test
    fun `an untouched sheet is no filter at all`() {
        FilterState().toFilter() shouldBe TransactionFilter()
        FilterState().isActive shouldBe false
    }

    @Test
    fun `a filled sheet builds the filter core reads`() {
        val state =
            FilterState(
                categoryIds = setOf(groceries),
                types = setOf(TransactionType.EXPENSE),
                accountIds = setOf(hdfc),
                people = setOf(asha),
                title = "swiggy",
                notes = "party",
            ).withAmountRange(low = 100, high = 500, ceiling = 1_000)

        state.toFilter() shouldBe
            TransactionFilter(
                categoryIds = setOf(groceries),
                amountMin = Paise(10_000),
                amountMax = Paise(50_000),
                types = setOf(TransactionType.EXPENSE),
                accountIds = setOf(hdfc),
                createdBy = setOf(asha),
                titleText = "swiggy",
                noteText = "party",
            )
        state.isActive shouldBe true
    }

    @Test
    fun `All categories clears the category filter`() {
        val state = FilterState(categoryIds = setOf(groceries, travel))

        state.copy(categoryIds = emptySet()).toFilter().categoryIds shouldBe emptySet()
    }

    // --- Amount

    @Test
    fun `a range in whole rupees maps to paise, low at most high`() {
        val state = FilterState().withAmountRange(low = 250, high = 7_000, ceiling = 10_000)

        state.toFilter().amountMin shouldBe Paise(25_000)
        state.toFilter().amountMax shouldBe Paise(700_000)
    }

    @Test
    fun `a range given the wrong way round is put the right way round`() {
        val state = FilterState().withAmountRange(low = 500, high = 100, ceiling = 1_000)

        state.toFilter().amountMin shouldBe Paise(10_000)
        state.toFilter().amountMax shouldBe Paise(50_000)
    }

    @Test
    fun `the whole slider is no amount filter, and an end left at its stop is not a bound`() {
        FilterState().withAmountRange(low = 0, high = 1_000, ceiling = 1_000).toFilter() shouldBe TransactionFilter()
        val lowOnly = FilterState().withAmountRange(low = 300, high = 1_000, ceiling = 1_000).toFilter()
        lowOnly.amountMin shouldBe Paise(30_000)
        lowOnly.amountMax shouldBe null
        val highOnly = FilterState().withAmountRange(low = 0, high = 400, ceiling = 1_000).toFilter()
        highOnly.amountMin shouldBe null
        highOnly.amountMax shouldBe Paise(40_000)
    }

    @Test
    fun `a bound outside what money can be is kept inside it, so paise never overflow`() {
        val state = FilterState(amountMinRupees = -5, amountMaxRupees = Long.MAX_VALUE).normalised()

        state.amountMinRupees shouldBe 0
        state.amountMaxRupees shouldBe MAX_FILTER_RUPEES
        state.toFilter().amountMax shouldBe Paise(MAX_FILTER_RUPEES * 100)
    }

    @Test
    fun `a stored range that is the wrong way round still builds a filter core accepts`() {
        val filter = FilterState(amountMinRupees = 900, amountMaxRupees = 100).toFilter()

        filter.amountMin shouldBe Paise(10_000)
        filter.amountMax shouldBe Paise(90_000)
    }

    // --- Text

    @Test
    fun `blank title and notes are no text`() {
        val filter = FilterState(title = "   ", notes = "").toFilter()

        filter.titleText shouldBe null
        filter.noteText shouldBe null
    }

    @Test
    fun `text with no word in it is kept, so core finds nothing rather than everything`() {
        val filter = FilterState(title = "!!!", notes = "- -").toFilter()

        filter.titleText shouldBe "!!!"
        filter.noteText shouldBe "- -"
    }

    @Test
    fun `text is cut to the length core allows, never refused`() {
        val long = "a".repeat(LedgerLimits.MAX_SEARCH_TEXT_LENGTH + 40)

        val filter = FilterState(title = long, notes = long).toFilter()

        filter.titleText?.length shouldBe LedgerLimits.MAX_SEARCH_TEXT_LENGTH
        filter.noteText?.length shouldBe LedgerLimits.MAX_SEARCH_TEXT_LENGTH
    }

    @Test
    fun `setting text cuts it the same way`() {
        val long = "b".repeat(LedgerLimits.MAX_SEARCH_TEXT_LENGTH + 1)

        FilterState().withTitle(long).title.length shouldBe LedgerLimits.MAX_SEARCH_TEXT_LENGTH
        FilterState().withNotes(long).notes.length shouldBe LedgerLimits.MAX_SEARCH_TEXT_LENGTH
    }

    // --- Clear and toggling

    @Test
    fun `clear resets everything`() {
        val busy =
            FilterState(
                categoryIds = setOf(groceries),
                types = setOf(TransactionType.INCOME),
                accountIds = setOf(sbi),
                people = setOf(asha),
                title = "x",
                notes = "y",
            ).withAmountRange(10, 20, 100)

        busy.cleared() shouldBe FilterState()
    }

    @Test
    fun `toggling adds a missing choice and removes a present one`() {
        setOf(groceries).toggled(travel) shouldBe setOf(groceries, travel)
        setOf(groceries, travel).toggled(groceries) shouldBe setOf(travel)
    }

    // --- Chips

    @Test
    fun `there is one chip for each active filter, and none when nothing is active`() {
        FilterState().chips(names, texts) shouldBe emptyList()

        val state =
            FilterState(
                categoryIds = setOf(groceries, travel),
                types = setOf(TransactionType.EXPENSE, TransactionType.TRANSFER),
                accountIds = setOf(hdfc),
                people = setOf(asha),
                title = "swiggy",
                notes = "party",
            ).withAmountRange(100, 500, 1_000)

        state.chips(names, texts).map { it.key }.size shouldBe 9
        state.labels() shouldContainExactly
            listOf(
                "Groceries",
                "Travel",
                "Amount ₹100.00 to ₹500.00",
                "Expense",
                "Transfer",
                "HDFC",
                "Asha",
                "Title swiggy",
                "Notes party",
            )
    }

    @Test
    fun `chips in one group are ordered by name ignoring case, and a tie by id`() {
        val twin = AccountId("a-twin")
        val other = AccountId("a-other")
        val lower = AccountId("a-lower")
        val state = FilterState(accountIds = setOf(twin, other, lower, hdfc))
        val tied =
            FilterNames(
                emptyMap(),
                mapOf(twin to "Cash", other to "Cash", lower to "bank", hdfc to "Axis"),
                emptyMap(),
            )

        state.chips(tied, texts).map { it.key } shouldContainExactly
            listOf(hdfc, lower, other, twin).map { FilterKey.Account(it) }
    }

    @Test
    fun `an amount with one end reads from or up to`() {
        FilterState().withAmountRange(300, 1_000, 1_000).labels() shouldBe listOf("Amount from ₹300.00")
        FilterState().withAmountRange(0, 400, 1_000).labels() shouldBe listOf("Amount up to ₹400.00")
    }

    @Test
    fun `removing a chip removes only that filter`() {
        val ravi = UserId("u-ravi")
        val state =
            FilterState(
                categoryIds = setOf(groceries, travel),
                types = setOf(TransactionType.EXPENSE, TransactionType.INCOME),
                accountIds = setOf(hdfc, sbi),
                people = setOf(asha, ravi),
                title = "a",
                notes = "b",
            ).withAmountRange(100, 500, 1_000)

        state.without(FilterKey.Category(groceries)) shouldBe state.copy(categoryIds = setOf(travel))
        state.without(FilterKey.Type(TransactionType.EXPENSE)) shouldBe
            state.copy(types = setOf(TransactionType.INCOME))
        state.without(FilterKey.Account(hdfc)) shouldBe state.copy(accountIds = setOf(sbi))
        state.without(FilterKey.Person(asha)) shouldBe state.copy(people = setOf(ravi))
        state.without(FilterKey.Title) shouldBe state.copy(title = "")
        state.without(FilterKey.Notes) shouldBe state.copy(notes = "")
        state.without(FilterKey.Amount) shouldBe state.copy(amountMinRupees = null, amountMaxRupees = null)
    }

    @Test
    fun `a chip for a name that is not known says so instead of being silent`() {
        FilterState(categoryIds = setOf(CategoryId("gone"))).labels() shouldBe listOf("Unknown")
    }

    // --- Ids that no longer exist

    @Test
    fun `a filter on something that no longer exists drops just that part`() {
        val gone = CategoryId("gone")
        val state =
            FilterState(
                categoryIds = setOf(groceries, gone),
                accountIds = setOf(hdfc, AccountId("gone")),
                people = setOf(asha, UserId("gone")),
                types = setOf(TransactionType.INCOME),
            )

        state.keeping(setOf(groceries), setOf(hdfc), setOf(asha)) shouldBe
            FilterState(
                categoryIds = setOf(groceries),
                accountIds = setOf(hdfc),
                people = setOf(asha),
                types = setOf(TransactionType.INCOME),
            )
    }
}
