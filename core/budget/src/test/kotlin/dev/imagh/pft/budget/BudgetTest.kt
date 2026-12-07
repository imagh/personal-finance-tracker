package dev.imagh.pft.budget

import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.entity.EntityMeta
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.DeviceId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.ledger.matchers.shouldHaveCompleteAuditFields
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.time.Instant
import java.time.LocalDate

private val META =
    EntityMeta(BudgetId("b1"), Instant.EPOCH, Instant.EPOCH, UserId("u1"), DeviceId("d1"))
private val NOV_1 = LocalDate.of(2026, 11, 1)
private val SCOPE =
    BudgetScope(setOf(CategoryId("c2"), CategoryId("c10"), CategoryId("c1")), setOf(TagId("t2"), TagId("t1")))

/** The budget model: its audit fields (plan BD5) and the agreement of its stored parts. */
class BudgetTest :
    FunSpec({
        context("audit fields") {
            test("an AUTO budget with a scope audits every column, ids sorted and joined with commas") {
                val budget =
                    Budget(
                        META,
                        "Food",
                        BudgetSchedule(PeriodType.CUSTOM, NOV_1, LocalDate.of(2026, 12, 31)),
                        BudgetCounting.Auto(SCOPE),
                        7_500,
                    )

                budget.shouldHaveCompleteAuditFields()
                budget.auditFields() shouldBe
                    mapOf(
                        "name" to "Food",
                        "period_type" to "CUSTOM",
                        "anchor_date" to "2026-11-01",
                        "custom_end_date" to "2026-12-31",
                        "counting_mode" to "AUTO",
                        "scope_kind" to "SELECTED",
                        "category_ids" to "c1,c10,c2",
                        "tag_ids" to "t1,t2",
                        "alert_threshold_bps" to "7500",
                    )
            }

            test("an overall AUTO budget audits scope_kind OVERALL and no ids") {
                val budget = Budget(META, "All", BudgetSchedule(PeriodType.YEARLY, NOV_1), BudgetCounting.Auto(), 8_000)

                budget.shouldHaveCompleteAuditFields()
                budget.auditFields() shouldBe
                    mapOf(
                        "name" to "All",
                        "period_type" to "YEARLY",
                        "anchor_date" to "2026-11-01",
                        "custom_end_date" to null,
                        "counting_mode" to "AUTO",
                        "scope_kind" to "OVERALL",
                        "category_ids" to null,
                        "tag_ids" to null,
                        "alert_threshold_bps" to "8000",
                    )
            }

            test("a MANUAL budget audits scope_kind and both id lists as empty") {
                val budget = Budget(META, "Trip", BudgetSchedule(PeriodType.NONE, NOV_1), BudgetCounting.Manual, 8_000)

                budget.shouldHaveCompleteAuditFields()
                budget.auditFields() shouldBe
                    mapOf(
                        "name" to "Trip",
                        "period_type" to "NONE",
                        "anchor_date" to "2026-11-01",
                        "custom_end_date" to null,
                        "counting_mode" to "MANUAL",
                        "scope_kind" to null,
                        "category_ids" to null,
                        "tag_ids" to null,
                        "alert_threshold_bps" to "8000",
                    )
            }
        }

        context("the schedule and the counting read back from the stored parts") {
            test("each combination round-trips") {
                val schedule = BudgetSchedule(PeriodType.WEEKLY, NOV_1)
                for (counting in listOf(BudgetCounting.Auto(SCOPE), BudgetCounting.Auto(), BudgetCounting.Manual)) {
                    val budget = Budget(META, "x", schedule, counting, 100)
                    budget.schedule shouldBe schedule
                    budget.counting shouldBe counting
                    budget.scope shouldBe counting.scope
                }
            }

            test("only an AUTO budget with no ids is overall") {
                Budget(META, "x", BudgetSchedule(PeriodType.NONE, NOV_1), BudgetCounting.Auto(), 1).isOverall shouldBe
                    true
                Budget(
                    META,
                    "x",
                    BudgetSchedule(PeriodType.NONE, NOV_1),
                    BudgetCounting.Auto(SCOPE),
                    1,
                ).isOverall shouldBe
                    false
                Budget(META, "x", BudgetSchedule(PeriodType.NONE, NOV_1), BudgetCounting.Manual, 1).isOverall shouldBe
                    false
            }
        }

        context("stored parts that disagree are refused (fail closed)") {
            fun parts(
                mode: CountingMode,
                kind: ScopeKind?,
                categories: Set<CategoryId> = emptySet(),
                tags: Set<TagId> = emptySet(),
            ) = Budget(META, "x", PeriodType.NONE, NOV_1, null, mode, kind, categories, tags, 100)

            test("a consistent set is accepted") {
                parts(CountingMode.AUTO, ScopeKind.OVERALL)
                parts(CountingMode.AUTO, ScopeKind.SELECTED, tags = setOf(TagId("t")))
                parts(CountingMode.AUTO, ScopeKind.SELECTED, categories = setOf(CategoryId("c")))
                parts(CountingMode.MANUAL, null)
            }

            test("SELECTED with no ids") {
                shouldThrow<IllegalArgumentException> { parts(CountingMode.AUTO, ScopeKind.SELECTED) }
            }

            test("OVERALL with ids, either kind") {
                shouldThrow<IllegalArgumentException> {
                    parts(CountingMode.AUTO, ScopeKind.OVERALL, categories = setOf(CategoryId("c")))
                }
                shouldThrow<IllegalArgumentException> {
                    parts(CountingMode.AUTO, ScopeKind.OVERALL, tags = setOf(TagId("t")))
                }
            }

            test("AUTO with no scope kind") {
                shouldThrow<IllegalArgumentException> { parts(CountingMode.AUTO, null) }
            }

            test("MANUAL with a scope kind, or with ids") {
                shouldThrow<IllegalArgumentException> { parts(CountingMode.MANUAL, ScopeKind.OVERALL) }
                shouldThrow<IllegalArgumentException> { parts(CountingMode.MANUAL, null, tags = setOf(TagId("t"))) }
                shouldThrow<IllegalArgumentException> {
                    parts(CountingMode.MANUAL, null, categories = setOf(CategoryId("c")))
                }
            }

            test("a custom period without its end date is refused by the schedule") {
                shouldThrow<dev.imagh.pft.ledger.validation.LedgerError.InvalidRange> {
                    Budget(
                        META,
                        "x",
                        PeriodType.CUSTOM,
                        NOV_1,
                        null,
                        CountingMode.MANUAL,
                        null,
                        emptySet(),
                        emptySet(),
                        100,
                    )
                }
            }
        }
    })
