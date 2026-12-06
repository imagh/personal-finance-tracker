package dev.imagh.pft.app.ui.budgets

import dev.imagh.pft.budget.Budget
import dev.imagh.pft.budget.BudgetCounting
import dev.imagh.pft.budget.BudgetProgress
import dev.imagh.pft.budget.BudgetScope
import dev.imagh.pft.budget.BudgetStatus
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
 * [BudgetDetailMapper] (slice D D4d, plan BD11): the words of the budget detail, pure over hand-built budgets and
 * their figures with plain English standing in for the string resources (the real wording is pinned by
 * `BudgetDetailFlowTest`).
 */
class BudgetDetailMapperTest {
    private fun short(date: LocalDate) =
        "${date.dayOfMonth} ${date.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)}"

    private fun full(date: LocalDate) = "${short(date)} ${date.year}"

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
                    daysLeft = { "$it days left" },
                    noEnd = "no end",
                    ended = { "ended $it" },
                    startsOn = { "starts on $it" },
                    date = { date, _ -> short(date) },
                ),
            pills = PillWords(alertReached = "Alert reached", over = "Over"),
            meterLabel = { used, alert -> "$used% used · alert at $alert%" },
        )

    private val words =
        DetailWords(
            labels = FactLabels(period = "Period", covers = "Covers", alertAt = "Alert at", dailyPace = "Daily pace"),
            schedule =
                ScheduleWords(
                    weekly = { "Weekly, from $it" },
                    monthly = { "Monthly, from the $it" },
                    yearly = { "Yearly, from $it" },
                    noEnd = { "No end, since $it" },
                    since = { "Since $it" },
                    ordinal = { "$it${ordinalSuffix(it)}" },
                ),
            covers =
                CoverWords(
                    allSpending = "All spending",
                    manual = "Transactions you add to it",
                    deleted = { "$it (deleted)" },
                    unknown = "Unknown",
                ),
            alertValue = { "$it%" },
            paceValue = { "$it a day" },
            dates = DateWords(dayMonth = ::short, full = ::full),
        )

    private fun ordinalSuffix(n: Int) =
        when {
            n % 100 in 11..13 -> "th"
            n % 10 == 1 -> "st"
            n % 10 == 2 -> "nd"
            n % 10 == 3 -> "rd"
            else -> "th"
        }

    private val created = Instant.parse("2026-11-01T00:00:00Z")

    private fun budget(
        schedule: BudgetSchedule = BudgetSchedule(PeriodType.MONTHLY, LocalDate.of(2026, 11, 1)),
        counting: BudgetCounting = BudgetCounting.Auto(),
        alertBps: Int = 8_000,
    ) = Budget(
        EntityMeta(BudgetId("b"), created, created, UserId("u"), DeviceId("d")),
        "Groceries",
        schedule,
        counting,
        alertBps,
    )

    private fun progress(
        period: BudgetPeriod = BudgetPeriod(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)),
        limit: Long = 800_000,
        spent: Long = 650_000,
        pace: Long? = null,
        status: BudgetStatus = BudgetStatus.UNDER,
    ) = BudgetProgress(
        period = period,
        limit = Paise(limit),
        spent = Paise(spent),
        verified = Paise(spent),
        unverified = Paise(0),
        remaining = Paise(limit - spent),
        usedBps = 0,
        thresholdAmount = Paise(0),
        status = status,
        dailyPace = pace?.let(::Paise),
    )

    private fun facts(
        budget: Budget = budget(),
        progress: BudgetProgress = progress(),
        covers: List<ScopeName> = emptyList(),
    ) = BudgetDetailMapper.facts(budget, progress, covers, words).map { it.label to it.value }

    // --- the subtitle

    @Test
    fun `a period inside one year is the first day and month, then the last date in full`() {
        val november = BudgetPeriod(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30))

        BudgetDetailMapper.subtitle(november, words) shouldBe "1 Nov – 30 Nov 2026"
    }

    @Test
    fun `a period across months in one year drops the first year, and across years keeps both years`() {
        val week = BudgetPeriod(LocalDate.of(2026, 11, 30), LocalDate.of(2026, 12, 6))
        val financialYear = BudgetPeriod(LocalDate.of(2026, 4, 1), LocalDate.of(2027, 3, 31))

        BudgetDetailMapper.subtitle(week, words) shouldBe "30 Nov – 6 Dec 2026"
        BudgetDetailMapper.subtitle(financialYear, words) shouldBe "1 Apr 2026 – 31 Mar 2027"
    }

    @Test
    fun `a period with no end reads Since and its start`() {
        BudgetDetailMapper.subtitle(BudgetPeriod(LocalDate.of(2026, 12, 1), null), words) shouldBe "Since 1 Dec 2026"
    }

    // --- the caption

    @Test
    fun `the caption says the limit and what is left`() {
        BudgetDetailMapper.caption(progress(), LocalDate.of(2026, 11, 22), texts) shouldBe
            "of ₹8,000.00 · ₹1,500.00 left"
    }

    @Test
    fun `the caption of an over budget says by how much, as a plain amount`() {
        BudgetDetailMapper.caption(
            progress(limit = 300_000, spent = 420_000, status = BudgetStatus.OVER),
            LocalDate.of(2026, 11, 22),
            texts,
        ) shouldBe
            "of ₹3,000.00 · over by ₹1,200.00"
    }

    @Test
    fun `the caption of a budget that has not started says when it starts`() {
        val future = BudgetPeriod(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31))

        BudgetDetailMapper.caption(progress(period = future, spent = 0), LocalDate.of(2026, 11, 22), texts) shouldBe
            "of ₹8,000.00 · starts on 1 Dec"
    }

    @Test
    fun `a past period's caption is the same words, with no days left`() {
        val october = BudgetPeriod(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31))

        BudgetDetailMapper.caption(
            progress(period = october, spent = 100_000),
            LocalDate.of(2026, 11, 22),
            texts,
        ) shouldBe
            "of ₹8,000.00 · ₹7,000.00 left"
    }

    // --- the facts

    @Test
    fun `a monthly budget reads Monthly from the day of the month, with its ordinal`() {
        facts(budget(BudgetSchedule(PeriodType.MONTHLY, LocalDate.of(2026, 11, 1))))
            .first() shouldBe ("Period" to "Monthly, from the 1st")
        facts(budget(BudgetSchedule(PeriodType.MONTHLY, LocalDate.of(2026, 11, 22))))
            .first() shouldBe ("Period" to "Monthly, from the 22nd")
        facts(budget(BudgetSchedule(PeriodType.MONTHLY, LocalDate.of(2026, 10, 31))))
            .first() shouldBe ("Period" to "Monthly, from the 31st")
        facts(budget(BudgetSchedule(PeriodType.MONTHLY, LocalDate.of(2026, 11, 13))))
            .first() shouldBe ("Period" to "Monthly, from the 13th")
    }

    @Test
    fun `a weekly budget reads its first day and a yearly one the day and month, with no year`() {
        facts(budget(BudgetSchedule(PeriodType.WEEKLY, LocalDate.of(2026, 11, 2))))
            .first() shouldBe ("Period" to "Weekly, from 2 Nov 2026")
        facts(budget(BudgetSchedule(PeriodType.YEARLY, LocalDate.of(2025, 4, 1))))
            .first() shouldBe ("Period" to "Yearly, from 1 Apr")
    }

    @Test
    fun `a fixed-range budget reads its two dates and a no-end one reads No end, since`() {
        facts(budget(BudgetSchedule(PeriodType.CUSTOM, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 31))))
            .first() shouldBe ("Period" to "1 Nov – 31 Dec 2026")
        facts(budget(BudgetSchedule(PeriodType.NONE, LocalDate.of(2026, 12, 1))))
            .first() shouldBe ("Period" to "No end, since 1 Dec 2026")
    }

    @Test
    fun `covers is All spending for an overall budget and the names for a scoped one`() {
        facts(budget()).single { it.first == "Covers" }.second shouldBe "All spending"

        val scoped =
            budget(
                counting =
                    BudgetCounting.Auto(
                        BudgetScope(
                            categoryIds =
                                setOf(
                                    dev.imagh.pft.ledger.ids
                                        .CategoryId("c"),
                                ),
                        ),
                    ),
            )
        val names =
            listOf(
                ScopeName("Groceries", false),
                ScopeName("Old", true),
                ScopeName(null, false),
                ScopeName("Alpha", false),
            )
        facts(scoped, covers = names).single { it.first == "Covers" }.second shouldBe
            "Groceries, Old (deleted), Unknown, Alpha"
    }

    @Test
    fun `covers for a manual budget says what it counts, never a scope`() {
        facts(budget(counting = BudgetCounting.Manual), covers = listOf(ScopeName("Ignored", false)))
            .single { it.first == "Covers" }
            .second shouldBe "Transactions you add to it"
    }

    @Test
    fun `the alert level is whole percent when it is whole and two places otherwise`() {
        facts(budget(alertBps = 8_000)).single { it.first == "Alert at" }.second shouldBe "80%"
        facts(budget(alertBps = 10_000)).single { it.first == "Alert at" }.second shouldBe "100%"
        facts(budget(alertBps = 1)).single { it.first == "Alert at" }.second shouldBe "0.01%"
        facts(budget(alertBps = 8_050)).single { it.first == "Alert at" }.second shouldBe "80.50%"
    }

    @Test
    fun `the daily pace is a row only when there is one`() {
        facts(progress = progress(pace = 16_600)).map { it.first } shouldBe
            listOf("Period", "Covers", "Alert at", "Daily pace")
        facts(progress = progress(pace = 16_600)).last().second shouldBe "₹166.00 a day"
        facts(progress = progress(pace = null)).map { it.first } shouldBe listOf("Period", "Covers", "Alert at")
    }

    @Test
    fun `a no-end budget has no daily pace row whatever it is handed`() {
        val none = budget(BudgetSchedule(PeriodType.NONE, LocalDate.of(2026, 11, 1)))
        val open = progress(period = BudgetPeriod(LocalDate.of(2026, 11, 1), null), pace = 16_600)

        facts(none, open).map { it.first } shouldBe listOf("Period", "Covers", "Alert at")
    }
}
