package dev.imagh.pft.app.ui.budgets

import dev.imagh.pft.budget.Budget
import dev.imagh.pft.budget.BudgetCalculator
import dev.imagh.pft.budget.BudgetCounting
import dev.imagh.pft.budget.BudgetDetail
import dev.imagh.pft.budget.BudgetEntry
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
import java.time.Instant
import java.time.LocalDate

/** Hand-built budgets and their figures for the screen and golden tests: fake data only, no repositories. */
internal object BudgetFixtures {
    private val created = Instant.parse("2026-11-01T00:00:00Z")

    /** 22 Nov 2026: the day the fixtures' "days left" are read on. */
    val today: LocalDate = LocalDate.of(2026, 11, 22)

    /** 1 to 30 Nov 2026. */
    val november = BudgetPeriod(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30))

    /**
     * A budget [name] and its figures: [limitRupees] and what was spent, verified and not ([verifiedRupees],
     * [unverifiedRupees]), with the status and the shares worked out by core's own arithmetic from them.
     */
    fun summary(
        name: String,
        limitRupees: Long = 8_000,
        verifiedRupees: Long = 0,
        unverifiedRupees: Long = 0,
        schedule: BudgetSchedule = BudgetSchedule(PeriodType.MONTHLY, LocalDate.of(2026, 11, 1)),
        period: BudgetPeriod = november,
        counting: BudgetCounting = BudgetCounting.Auto(),
        archived: Boolean = false,
        alertBps: Int = 8_000,
        paceRupees: Long? = null,
    ): BudgetSummary {
        val meta =
            EntityMeta(
                BudgetId("b-$name"),
                created,
                created,
                UserId("u"),
                DeviceId("d"),
                archivedAt = created.takeIf { archived },
            )
        val budget = Budget(meta, name, schedule, counting, alertBps)
        val limit = Paise(limitRupees * 100)
        val verified = Paise(verifiedRupees * 100)
        val unverified = Paise(unverifiedRupees * 100)
        val spent = verified + unverified
        val threshold = BudgetCalculator.thresholdAmount(limit, alertBps)
        val status =
            when {
                spent > limit -> BudgetStatus.OVER
                spent >= threshold -> BudgetStatus.AT_THRESHOLD
                else -> BudgetStatus.UNDER
            }
        val progress =
            BudgetProgress(
                period = period,
                limit = limit,
                spent = spent,
                verified = verified,
                unverified = unverified,
                remaining = limit - spent,
                usedBps = BudgetCalculator.usedBps(spent, limit),
                thresholdAmount = threshold,
                status = status,
                dailyPace = paceRupees?.let { Paise(it * 100) },
            )
        return BudgetSummary(budget, progress)
    }

    /** [summary] as a detail: its figures, [entries] and the stepper's ends. */
    fun detail(
        summary: BudgetSummary,
        canPrevious: Boolean = false,
        canNext: Boolean = false,
        entries: List<BudgetEntry> = emptyList(),
    ) = BudgetDetail(summary.budget, summary.progress, entries, canPrevious, canNext)
}
