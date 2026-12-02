package dev.imagh.pft.app.data

import dev.imagh.pft.app.data.budget.BudgetEntity
import dev.imagh.pft.app.data.budget.BudgetMapper
import dev.imagh.pft.app.data.budget.BudgetRevisionEntity
import dev.imagh.pft.app.data.budget.BudgetRevisionMapper
import dev.imagh.pft.app.data.common.MetaColumns
import dev.imagh.pft.budget.Budget
import dev.imagh.pft.budget.BudgetCounting
import dev.imagh.pft.budget.BudgetRevision
import dev.imagh.pft.budget.BudgetScope
import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.entity.EntityMeta
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.ids.BudgetRevisionId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.DeviceId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.money.Paise
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

/**
 * [BudgetMapper] and [BudgetRevisionMapper]: the stored shape of a budget and a revision, and the
 * fail-closed reads (plan §4, BD5, BD6). Every stored value here drives a rule (the period maths, the
 * counting mode, the scope shape, the limit), so an inconsistent or unreadable one **fails closed** with
 * `IllegalStateException` naming the **column** and never the stored value (CLAUDE.md §3.7). The scope
 * ids live in join tables, so [BudgetMapper.toModel] takes them as arguments, as the repository reads them.
 */
class RoomBudgetMapperTest {
    private val at = Instant.parse("2026-11-01T10:00:00.123Z")
    private val millis = at.toEpochMilli()
    private val meta = EntityMeta(BudgetId("bud-1"), at, at, UserId("user-1"), DeviceId("device-1"))
    private val cat = CategoryId("cat-1")
    private val tag = TagId("tag-1")

    private fun entity(
        periodType: String = "MONTHLY",
        anchorDate: String = "2026-11-01",
        customEndDate: String? = null,
        countingMode: String = "AUTO",
        scopeKind: String? = "OVERALL",
        alertThresholdBps: Int = 8_000,
    ) = BudgetEntity(
        meta = MetaColumns("bud-1", millis, millis, "user-1", "device-1", null, null),
        name = "Food",
        periodType = periodType,
        anchorDate = anchorDate,
        customEndDate = customEndDate,
        countingMode = countingMode,
        scopeKind = scopeKind,
        alertThresholdBps = alertThresholdBps,
    )

    private fun budget(
        schedule: BudgetSchedule = BudgetSchedule(PeriodType.MONTHLY, LocalDate.of(2026, 11, 1)),
        counting: BudgetCounting = BudgetCounting.Auto(),
        threshold: Int = 8_000,
    ) = Budget(meta, "Food", schedule, counting, threshold)

    // Round trips ----------------------------------------------------------------------------------

    @Test
    fun `an overall, a selected and a manual budget each round-trip through the row and its scope`() {
        val overall = budget(counting = BudgetCounting.Auto())
        val selected = budget(counting = BudgetCounting.Auto(BudgetScope(setOf(cat), setOf(tag))))
        val manual = budget(counting = BudgetCounting.Manual)

        listOf(overall, selected, manual).forEach { model ->
            BudgetMapper.toModel(BudgetMapper.toRow(model), model.categoryIds, model.tagIds) shouldBe model
        }
        BudgetMapper.toRow(overall).scopeKind shouldBe "OVERALL"
        BudgetMapper.toRow(selected).scopeKind shouldBe "SELECTED"
        BudgetMapper.toRow(manual).scopeKind shouldBe null
    }

    @Test
    fun `every period type round-trips, including yearly, custom and none`() {
        val schedules =
            listOf(
                BudgetSchedule(PeriodType.WEEKLY, LocalDate.of(2026, 11, 2)),
                BudgetSchedule(PeriodType.MONTHLY, LocalDate.of(2026, 11, 1)),
                BudgetSchedule(PeriodType.YEARLY, LocalDate.of(2026, 4, 1)),
                BudgetSchedule(PeriodType.CUSTOM, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 31)),
                BudgetSchedule(PeriodType.NONE, LocalDate.of(2026, 12, 1)),
            )

        schedules.forEach { schedule ->
            val model = budget(schedule = schedule)
            val row = BudgetMapper.toRow(model)
            row.periodType shouldBe schedule.type.name
            row.customEndDate shouldBe schedule.customEnd?.toString()
            BudgetMapper.toModel(row, emptySet(), emptySet()) shouldBe model
        }
    }

    // Fail-closed reads: each names its column, never the value -------------------------------------

    private fun failsNaming(
        column: String,
        value: String? = null,
        categoryIds: Set<CategoryId> = emptySet(),
        tagIds: Set<TagId> = emptySet(),
        build: () -> BudgetEntity,
    ) {
        val failure = shouldThrow<IllegalStateException> { BudgetMapper.toModel(build(), categoryIds, tagIds) }
        val message = failure.message.orEmpty()
        message shouldContain column
        if (value != null) message shouldNotContain value
    }

    @Test
    fun `an unknown period type, counting mode or scope kind fails closed naming the column`() {
        failsNaming("period_type", "FORTNIGHTLY") { entity(periodType = "FORTNIGHTLY") }
        failsNaming("counting_mode", "SEMI") { entity(countingMode = "SEMI") }
        failsNaming("scope_kind", "EVERYTHING") { entity(scopeKind = "EVERYTHING") }
    }

    @Test
    fun `an unparsable anchor or custom end date fails closed naming the column`() {
        failsNaming("anchor_date", "2026-13-40") { entity(anchorDate = "2026-13-40") }
        failsNaming("custom_end_date", "nonsense") {
            entity(periodType = "CUSTOM", customEndDate = "nonsense")
        }
    }

    @Test
    fun `a CUSTOM budget without an end, or any other type with one, fails closed on custom_end_date`() {
        failsNaming("custom_end_date") { entity(periodType = "CUSTOM", customEndDate = null) }
        failsNaming("custom_end_date") { entity(periodType = "MONTHLY", customEndDate = "2026-12-31") }
        // NONE included: a NONE budget never carries an end date.
        failsNaming("custom_end_date") { entity(periodType = "NONE", customEndDate = "2026-12-31") }
    }

    @Test
    fun `an AUTO budget with a null scope kind fails closed on scope_kind`() {
        failsNaming("scope_kind") { entity(countingMode = "AUTO", scopeKind = null) }
    }

    @Test
    fun `SELECTED with no rows and OVERALL with rows each fail closed on scope_kind`() {
        failsNaming("scope_kind") { entity(scopeKind = "SELECTED") }
        failsNaming("scope_kind", categoryIds = setOf(cat)) { entity(scopeKind = "OVERALL") }
    }

    @Test
    fun `a MANUAL budget with a scope kind or any scope row fails closed on scope_kind`() {
        failsNaming("scope_kind") { entity(countingMode = "MANUAL", scopeKind = "OVERALL") }
        failsNaming("scope_kind", categoryIds = setOf(cat)) { entity(countingMode = "MANUAL", scopeKind = null) }
        failsNaming("scope_kind", tagIds = setOf(tag)) { entity(countingMode = "MANUAL", scopeKind = null) }
    }

    @Test
    fun `a threshold outside 1 to 10000 basis points fails closed on alert_threshold_bps`() {
        failsNaming("alert_threshold_bps") { entity(alertThresholdBps = 0) }
        failsNaming("alert_threshold_bps") { entity(alertThresholdBps = 10_001) }
    }

    // Revisions ------------------------------------------------------------------------------------

    private fun revisionRow(
        effectiveFrom: String = "2026-11-01",
        limitAmount: Long = 800_00,
    ) = BudgetRevisionEntity(
        meta = MetaColumns("rev-1", millis, millis, "user-1", "device-1", null, null),
        budgetId = "bud-1",
        effectiveFrom = effectiveFrom,
        limitAmount = limitAmount,
    )

    @Test
    fun `a revision round-trips through its row`() {
        val model =
            BudgetRevision(
                meta = EntityMeta(BudgetRevisionId("rev-1"), at, at, UserId("user-1"), DeviceId("device-1")),
                budgetId = BudgetId("bud-1"),
                effectiveFrom = LocalDate.of(2026, 11, 1),
                limitAmount = Paise(800_00),
            )

        BudgetRevisionMapper.toRow(model) shouldBe revisionRow()
        BudgetRevisionMapper.toModel(revisionRow()) shouldBe model
    }

    @Test
    fun `an unparsable effective date or a non-positive limit fails closed naming the column`() {
        val badRow = revisionRow(effectiveFrom = "x")
        val badDate = shouldThrow<IllegalStateException> { BudgetRevisionMapper.toModel(badRow) }
        badDate.message.orEmpty() shouldContain "effective_from"
        badDate.message.orEmpty() shouldNotContain "x"

        listOf(0L, -1L).forEach { bad ->
            val failure =
                shouldThrow<IllegalStateException> { BudgetRevisionMapper.toModel(revisionRow(limitAmount = bad)) }
            failure.message.orEmpty() shouldContain "limit_amount"
            failure.message.orEmpty() shouldNotContain bad.toString()
        }
    }
}
