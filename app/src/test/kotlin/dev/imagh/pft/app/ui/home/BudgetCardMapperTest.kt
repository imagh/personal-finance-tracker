package dev.imagh.pft.app.ui.home

import dev.imagh.pft.app.ui.budgets.AmountWords
import dev.imagh.pft.app.ui.budgets.BudgetTexts
import dev.imagh.pft.app.ui.budgets.PeriodWords
import dev.imagh.pft.app.ui.budgets.PillWords
import dev.imagh.pft.budget.Budget
import dev.imagh.pft.budget.BudgetCounting
import dev.imagh.pft.budget.BudgetProgress
import dev.imagh.pft.budget.BudgetStatus
import dev.imagh.pft.budget.BudgetSummary
import dev.imagh.pft.budget.period.BudgetPeriod
import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.entity.EntityMeta
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.ids.DeviceId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.money.Paise
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/**
 * [BudgetCardMapper] (plan D4f, BD17): what a pinned budget says on its Home page. Pure over hand-built budgets and
 * figures, with plain English words standing in for the string resources (the real wording is pinned by
 * `HomeFlowTest`). The reused row words ("left", "over by", "days left") are core's figures through
 * `BudgetRowMapper`; nothing is added up here.
 */
class BudgetCardMapperTest {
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
                    date = { date, _ ->
                        "${date.dayOfMonth} ${date.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)}"
                    },
                ),
            pills = PillWords(alertReached = "Alert reached", over = "Over"),
            meterLabel = { used, alert -> "$used% used · alert at $alert%" },
        )

    private val words =
        BudgetCardWords(
            monthName = { it.getDisplayName(TextStyle.FULL_STANDALONE, Locale.ENGLISH) },
            range = { "${it.start} to ${it.endInclusive}" },
            noEndSince = { "no end, since $it" },
            spoken = { name, period, spent, limit, percent, standing ->
                "$name, $period: $spent of $limit, $percent%, $standing"
            },
        )

    private val created = Instant.parse("2026-11-01T00:00:00Z")
    private val today = LocalDate.of(2026, 11, 26)
    private val november = BudgetPeriod(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30))

    private fun budget(
        name: String = "Groceries",
        schedule: BudgetSchedule = BudgetSchedule(PeriodType.MONTHLY, LocalDate.of(2026, 11, 1)),
        counting: BudgetCounting = BudgetCounting.Auto(),
    ) = Budget(
        EntityMeta(BudgetId("b-1"), created, created, UserId("u"), DeviceId("d")),
        name,
        schedule,
        counting,
        8_000,
    )

    private fun progress(
        limit: Long = 800_000,
        verified: Long = 510_000,
        unverified: Long = 0,
        period: BudgetPeriod = november,
        status: BudgetStatus = BudgetStatus.UNDER,
        usedBps: Int = 6_375,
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
            thresholdAmount = Paise(640_000),
            status = status,
            dailyPace = null,
        )
    }

    private fun card(
        budget: Budget = budget(),
        progress: BudgetProgress = progress(),
        today: LocalDate = this.today,
    ) = BudgetCardMapper.toModel(BudgetSummary(budget, progress), today, texts, words)

    @Test
    fun `an under budget says its name and month, its spend, its limit and what is left`() {
        val model = card()

        model.title shouldBe "Groceries · November"
        model.spent shouldBe Paise(510_000)
        model.limit shouldBe "of ₹8,000.00"
        model.standing shouldBe "₹2,900.00 left · 5 days left"
        model.budgetId shouldBe BudgetId("b-1")
    }

    @Test
    fun `the meter draws the verified share, the unverified share and the alert level`() {
        val model = card(progress = progress(verified = 400_000, unverified = 110_000, usedBps = 6_375))

        model.meter.verifiedBps shouldBe 5_000
        model.meter.unverifiedBps shouldBe 1_375
        model.meter.thresholdBps shouldBe 8_000
        model.meter.label shouldBe "63% used · alert at 80%"
    }

    @Test
    fun `an over budget fills the whole bar and says by how much`() {
        val over =
            progress(verified = 920_000, status = BudgetStatus.OVER, usedBps = 11_500)

        val model = card(progress = over)

        model.meter.drawnVerifiedBps shouldBe 10_000
        model.standing shouldBe "over by ₹1,200.00 · 5 days left"
        model.description shouldBe "Groceries, November: ₹9,200.00 of ₹8,000.00, 115%, over by ₹1,200.00, 5 days left"
    }

    @Test
    fun `one remaining day reads singular`() {
        card(today = LocalDate.of(2026, 11, 30)).standing shouldBe "₹2,900.00 left · 1 day left"
    }

    @Test
    fun `the spoken description says the name, period, figures, percent, what is left and the days left`() {
        card().description shouldBe "Groceries, November: ₹5,100.00 of ₹8,000.00, 63%, ₹2,900.00 left, 5 days left"
    }

    @Test
    fun `a budget with no end is named by where it started and has no days left`() {
        val open = BudgetPeriod(LocalDate.of(2026, 11, 3), null)
        val model =
            card(
                budget = budget("Goa trip", BudgetSchedule(PeriodType.NONE, LocalDate.of(2026, 11, 3))),
                progress = progress(period = open),
            )

        model.title shouldBe "Goa trip · no end, since 3 Nov"
        model.standing shouldBe "₹2,900.00 left"
        model.description shouldBe "Goa trip, no end, since 3 Nov: ₹5,100.00 of ₹8,000.00, 63%, ₹2,900.00 left"
    }

    @Test
    fun `a manual budget reads the same as an automatic one`() {
        card(budget = budget(counting = BudgetCounting.Manual)) shouldBe card()
    }

    @Test
    fun `a period that is not a calendar month is named by its dates`() {
        val midMonth = BudgetPeriod(LocalDate.of(2026, 11, 15), LocalDate.of(2026, 12, 14))
        val weekly = BudgetPeriod(LocalDate.of(2026, 11, 23), LocalDate.of(2026, 11, 29))

        card(progress = progress(period = midMonth)).title shouldBe "Groceries · 2026-11-15 to 2026-12-14"
        card(progress = progress(period = weekly)).title shouldBe "Groceries · 2026-11-23 to 2026-11-29"
    }

    @Test
    fun `a period that has not started says when it starts, in place of the days left`() {
        val later = BudgetPeriod(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31))

        val model = card(progress = progress(period = later, verified = 0, usedBps = 0))

        model.standing shouldBe "starts on 1 Dec"
        model.description shouldBe "Groceries, December: ₹0.00 of ₹8,000.00, 0%, starts on 1 Dec"
    }

    @Test
    fun `a fixed period that is over says when it ended`() {
        val past = BudgetPeriod(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31))

        card(progress = progress(period = past)).standing shouldBe "₹2,900.00 left · ended 31 Oct"
    }

    @Test
    fun `a no end budget that has not started says when it starts`() {
        val open = BudgetPeriod(LocalDate.of(2026, 12, 3), null)

        val model = card(progress = progress(period = open, verified = 0, usedBps = 0))

        model.standing shouldBe "starts on 3 Dec"
    }

    @Test
    fun `a month name is for a whole calendar month only`() {
        // 1 Nov to 29 Nov is not a whole month, so it is named by its dates, not "November".
        val short = BudgetPeriod(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 29))

        card(progress = progress(period = short)).title shouldBe "Groceries · 2026-11-01 to 2026-11-29"
    }
}
