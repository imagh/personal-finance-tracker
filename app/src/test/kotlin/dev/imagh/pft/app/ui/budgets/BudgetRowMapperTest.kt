package dev.imagh.pft.app.ui.budgets

import dev.imagh.pft.app.ui.common.BudgetState
import dev.imagh.pft.app.ui.common.GlyphSource
import dev.imagh.pft.app.ui.common.MoneySemantic
import dev.imagh.pft.app.ui.common.MoneyTone
import dev.imagh.pft.app.ui.common.RowAction
import dev.imagh.pft.app.ui.common.RowAmount
import dev.imagh.pft.app.ui.common.RowBadge
import dev.imagh.pft.app.ui.theme.PftSymbol
import dev.imagh.pft.budget.Budget
import dev.imagh.pft.budget.BudgetCounting
import dev.imagh.pft.budget.BudgetProgress
import dev.imagh.pft.budget.BudgetScope
import dev.imagh.pft.budget.BudgetStatus
import dev.imagh.pft.budget.BudgetSummary
import dev.imagh.pft.budget.period.BudgetPeriod
import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.category.Category
import dev.imagh.pft.ledger.category.CategoryColour
import dev.imagh.pft.ledger.category.CategoryIcon
import dev.imagh.pft.ledger.category.CategoryKind
import dev.imagh.pft.ledger.entity.EntityMeta
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.DeviceId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.money.Paise
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/**
 * [BudgetRowMapper] (slice D D4b, plan BD10): what a budget looks like as a row of the shared list. Pure over
 * hand-built budgets and their figures, with plain English words standing in for the string resources (the real
 * wording is pinned by `BudgetsFlowTest`). The three figures a row shows (status, spent, supporting words) and the
 * meter's spoken label are each checked at the boundaries the plan names.
 */
class BudgetRowMapperTest {
    private val texts =
        BudgetTexts(
            amounts =
                AmountWords(
                    of = { "of $it" },
                    left = { "$it left" },
                    overBy = { "over by $it" },
                    unverified = { "$it unverified" },
                ),
            period =
                PeriodWords(
                    daysLeft = { if (it == 1) "1 day left" else "$it days left" },
                    noEnd = "no end",
                    ended = { "ended $it" },
                    startsOn = { "starts on $it" },
                    date = {
                        date,
                        _,
                        ->
                        "${date.dayOfMonth} ${date.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)}"
                    },
                ),
            pills = PillWords(alertReached = "Alert reached", over = "Over"),
            meterLabel = { used, alert -> "$used% used · alert at $alert%" },
        )

    private val created = Instant.parse("2026-11-01T00:00:00Z")

    private fun budget(
        name: String = "Groceries",
        schedule: BudgetSchedule = BudgetSchedule(PeriodType.MONTHLY, LocalDate.of(2026, 11, 1)),
        counting: BudgetCounting = BudgetCounting.Auto(),
        alertBps: Int = 8_000,
    ) = Budget(
        EntityMeta(BudgetId("b-1"), created, created, UserId("u"), DeviceId("d")),
        name,
        schedule,
        counting,
        alertBps,
    )

    private fun progress(
        limit: Long = 800_000,
        verified: Long = 0,
        unverified: Long = 0,
        period: BudgetPeriod = BudgetPeriod(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)),
        status: BudgetStatus = BudgetStatus.UNDER,
        usedBps: Int = 0,
        thresholdAmount: Long = 640_000,
    ): BudgetProgress {
        val spent = verified + unverified
        return BudgetProgress(
            period = period,
            limit = Paise(limit),
            spent = Paise(spent),
            verified = Paise(verified),
            unverified = Paise(unverified),
            remaining = Paise(limit - spent),
            usedBps = usedBps,
            thresholdAmount = Paise(thresholdAmount),
            status = status,
            dailyPace = null,
        )
    }

    private val today = LocalDate.of(2026, 11, 22)

    private fun row(
        budget: Budget = budget(),
        progress: BudgetProgress = progress(),
        today: LocalDate = this.today,
        category: Category? = null,
    ) = BudgetSummary(budget, progress).toRow(today, texts, category, onClick = {}, actions = emptyList())

    private fun category(
        icon: String? = CategoryIcon.Symbol("restaurant").toStored(),
        colour: CategoryColour = CategoryColour.OLIVE,
    ) = Category(
        meta = EntityMeta(CategoryId("c-1"), created, created, UserId("u"), DeviceId("d")),
        parentId = null,
        kind = CategoryKind.EXPENSE,
        name = "Groceries",
        colour = colour,
        iconKey = CategoryIcon.parse(icon),
        sortOrder = 0,
        systemKey = null,
    )

    // --- status and money

    @Test
    fun `each core status maps to its own display state`() {
        BudgetRowMapper.state(BudgetStatus.UNDER) shouldBe BudgetState.UNDER
        BudgetRowMapper.state(BudgetStatus.AT_THRESHOLD) shouldBe BudgetState.AT_THRESHOLD
        BudgetRowMapper.state(BudgetStatus.OVER) shouldBe BudgetState.OVER
    }

    @Test
    fun `the figure at the end is what was spent, in the budget's own state`() {
        val under = row(progress = progress(verified = 100_000, status = BudgetStatus.UNDER))
        val warn = row(progress = progress(verified = 650_000, status = BudgetStatus.AT_THRESHOLD))

        under.trailing shouldBe RowAmount(Paise(100_000), MoneySemantic.Budget(BudgetState.UNDER))
        warn.trailing shouldBe RowAmount(Paise(650_000), MoneySemantic.Budget(BudgetState.AT_THRESHOLD))
    }

    @Test
    fun `an over budget passes the overspend as a magnitude with OVER, never a negative amount`() {
        val over = row(progress = progress(limit = 300_000, verified = 420_000, status = BudgetStatus.OVER))

        over.trailing shouldBe RowAmount(Paise(420_000), MoneySemantic.Budget(BudgetState.OVER))
        (over.trailing!!.amount.value >= 0) shouldBe true
    }

    // --- the supporting line

    @Test
    fun `under budget reads of the limit, what is left and the days left including today`() {
        row(progress = progress(verified = 650_000, status = BudgetStatus.AT_THRESHOLD)).supporting shouldBe
            "of ₹8,000.00 · ₹1,500.00 left · 9 days left"
    }

    @Test
    fun `over budget reads over by the overspend instead of what is left`() {
        val over = progress(limit = 300_000, verified = 420_000, status = BudgetStatus.OVER)

        row(progress = over).supporting shouldBe "of ₹3,000.00 · over by ₹1,200.00 · 9 days left"
    }

    @Test
    fun `exactly at the limit is zero left, not over`() {
        row(
            progress = progress(limit = 300_000, verified = 300_000, status = BudgetStatus.AT_THRESHOLD),
        ).supporting shouldBe
            "of ₹3,000.00 · ₹0.00 left · 9 days left"
    }

    @Test
    fun `the last day of the period says 1 day left`() {
        row(progress = progress(), today = LocalDate.of(2026, 11, 30)).supporting shouldBe
            "of ₹8,000.00 · ₹8,000.00 left · 1 day left"
    }

    @Test
    fun `a budget whose first period has not started says when it starts, with no days left`() {
        val schedule = BudgetSchedule(PeriodType.MONTHLY, LocalDate.of(2027, 1, 1))
        val notYet = BudgetPeriod(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 31))

        row(budget(schedule = schedule), progress(limit = 250_000, period = notYet)).supporting shouldBe
            "of ₹2,500.00 · starts on 1 Jan"
    }

    @Test
    fun `a yearly budget counts its days left to the end of its year`() {
        val schedule = BudgetSchedule(PeriodType.YEARLY, LocalDate.of(2026, 4, 1))
        val year = BudgetPeriod(LocalDate.of(2026, 4, 1), LocalDate.of(2027, 3, 31))

        row(
            budget(schedule = schedule),
            progress(limit = 60_000_000, verified = 0, period = year),
            today = LocalDate.of(2026, 11, 10),
        ).supporting shouldBe "of ₹6,00,000.00 · ₹6,00,000.00 left · 142 days left"
    }

    @Test
    fun `a budget with no end says no end and never days left`() {
        val schedule = BudgetSchedule(PeriodType.NONE, LocalDate.of(2026, 10, 5))
        val open = BudgetPeriod(LocalDate.of(2026, 10, 5), null)

        row(
            budget(schedule = schedule),
            progress(limit = 4_000_000, verified = 900_000, period = open),
        ).supporting shouldBe
            "of ₹40,000.00 · ₹31,000.00 left · no end"
    }

    @Test
    fun `a fixed-dates budget that has ended says when, not days left`() {
        val schedule = BudgetSchedule(PeriodType.CUSTOM, LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31))
        val ended = BudgetPeriod(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31))
        val over = progress(limit = 1_000_000, verified = 1_140_000, period = ended, status = BudgetStatus.OVER)

        row(budget(schedule = schedule), over).supporting shouldBe "of ₹10,000.00 · over by ₹1,400.00 · ended 31 Oct"
    }

    @Test
    fun `a manual budget reads like any other, with no category in its words`() {
        val manual = budget(name = "Goa trip", counting = BudgetCounting.Manual)

        row(manual, progress(limit = 4_000_000, verified = 900_000)).supporting shouldBe
            "of ₹40,000.00 · ₹31,000.00 left · 9 days left"
    }

    // --- title, badge, note

    @Test
    fun `the title is the budget's name and the key is its id`() {
        val mapped = row(budget(name = "Eating out"))

        mapped.title shouldBe "Eating out"
        mapped.key shouldBe "b-1"
    }

    @Test
    fun `under has no pill, alert reached has a warning pill and over has a negative pill`() {
        row(progress = progress(status = BudgetStatus.UNDER)).badge shouldBe null
        row(progress = progress(status = BudgetStatus.AT_THRESHOLD)).badge shouldBe
            RowBadge("Alert reached", MoneyTone.Warning)
        row(progress = progress(status = BudgetStatus.OVER)).badge shouldBe RowBadge("Over", MoneyTone.Negative)
    }

    @Test
    fun `the unverified amount is a note under the meter only when there is some`() {
        row(progress = progress(verified = 100_000, unverified = 360_000)).progressNote shouldBe "₹3,600.00 unverified"
        row(progress = progress(verified = 100_000, unverified = 0)).progressNote shouldBe null
    }

    // --- the meter

    @Test
    fun `the meter shows verified and unverified shares of the limit, the alert tick and the status tone`() {
        val mapped =
            row(
                budget(alertBps = 8_000),
                progress(limit = 1_000_000, verified = 500_000, unverified = 100_000, status = BudgetStatus.UNDER),
            ).progress!!

        mapped.verifiedBps shouldBe 5_000
        mapped.unverifiedBps shouldBe 1_000
        mapped.thresholdBps shouldBe 8_000
        mapped.tone shouldBe MoneyTone.Positive
    }

    @Test
    fun `the meter's tone follows the status`() {
        row(progress = progress(status = BudgetStatus.AT_THRESHOLD)).progress!!.tone shouldBe MoneyTone.Warning
        row(progress = progress(status = BudgetStatus.OVER)).progress!!.tone shouldBe MoneyTone.Negative
    }

    @Test
    fun `the spoken label is the percent used and the alert level, and leaves the unverified words to the note`() {
        val mapped =
            row(
                budget(alertBps = 8_000),
                progress(verified = 648_000, unverified = 0, usedBps = 8_100, status = BudgetStatus.AT_THRESHOLD),
            )

        mapped.progress!!.label shouldBe "81% used · alert at 80%"
        val withUnverified = row(progress = progress(verified = 100_000, unverified = 360_000, usedBps = 5_750))
        withUnverified.progress!!.label shouldBe "57% used · alert at 80%"
    }

    @Test
    fun `an over budget's meter is past full and its label says so`() {
        val over = progress(limit = 300_000, verified = 420_000, usedBps = 14_000, status = BudgetStatus.OVER)

        val mapped = row(progress = over).progress!!

        mapped.verifiedBps shouldBe 14_000
        mapped.drawnVerifiedBps shouldBe 10_000
        mapped.label shouldBe "140% used · alert at 80%"
    }

    // --- the glyph

    @Test
    fun `a budget over one category draws that category's glyph and colour`() {
        val one = budget(counting = BudgetCounting.Auto(BudgetScope(categoryIds = setOf(CategoryId("c-1")))))

        val glyph = row(one, category = category()).glyph!!

        glyph.source shouldBe GlyphSource.Symbol(PftSymbol.RESTAURANT)
        glyph.colourKey shouldBe "olive"
        glyph.label shouldBe null
    }

    @Test
    fun `a budget with no single category draws the budget symbol, whatever the lookup holds`() {
        val overall = budget()
        val manual = budget(counting = BudgetCounting.Manual)
        val two =
            budget(
                counting = BudgetCounting.Auto(BudgetScope(categoryIds = setOf(CategoryId("c-1"), CategoryId("c-2")))),
            )
        val categoryAndTag =
            budget(counting = BudgetCounting.Auto(BudgetScope(setOf(CategoryId("c-1")), setOf(TagId("t-1")))))
        val tagOnly = budget(counting = BudgetCounting.Auto(BudgetScope(tagIds = setOf(TagId("t-1")))))

        listOf(overall, manual, two, categoryAndTag, tagOnly).forEach {
            val glyph = row(it, category = category()).glyph!!
            glyph.source shouldBe GlyphSource.Symbol(PftSymbol.DONUT_SMALL)
            glyph.label shouldBe null
        }
    }

    @Test
    fun `a single category that cannot be found falls back to the budget symbol`() {
        val one = budget(counting = BudgetCounting.Auto(BudgetScope(categoryIds = setOf(CategoryId("gone")))))

        row(one, category = null).glyph!!.source shouldBe GlyphSource.Symbol(PftSymbol.DONUT_SMALL)
    }

    @Test
    fun `the row is tappable and carries the given actions`() {
        var tapped = 0
        val action = RowAction("Archive") {}

        val mapped =
            BudgetSummary(
                budget(),
                progress(),
            ).toRow(today, texts, null, onClick = { tapped++ }, actions = listOf(action))
        mapped.onClick!!.invoke()

        tapped shouldBe 1
        mapped.actions shouldBe listOf(action)
    }
}
