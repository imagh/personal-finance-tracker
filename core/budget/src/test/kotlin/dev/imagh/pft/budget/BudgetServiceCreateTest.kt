package dev.imagh.pft.budget

import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.FieldChange
import dev.imagh.pft.ledger.category.CategoryKind
import dev.imagh.pft.ledger.ids.BudgetRevisionId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.NameBasedId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.matchers.shouldHaveAudited
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.money.Paise
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

/** Creating budgets: the stored shape, the audit, the name rule and the scope references (plan BD4, BD5, BD6). */
class BudgetServiceCreateTest :
    FunSpec({
        context("what is stored") {
            test("a budget and revision 1 effective from the anchor, both audited and attributed") {
                val f = BudgetFixture()
                val me = f.kit.initialise()
                val anchor = f.date(2026, 11, 5)

                val budget =
                    f.service.create(
                        f.draft(name = "  Food ", schedule = f.monthly(anchor), threshold = 9_000),
                    )

                f.stored() shouldBe listOf(budget)
                budget.name shouldBe "Food"
                budget.schedule shouldBe f.monthly(anchor)
                budget.isOverall shouldBe true
                budget.alertThresholdBps shouldBe 9_000
                budget.meta.createdByUserId shouldBe me.user.id
                val revision = f.storedRevisions().single()
                revision.budgetId shouldBe budget.meta.id
                revision.effectiveFrom shouldBe anchor
                revision.limitAmount shouldBe Paise(800_00)
                revision.meta.id shouldBe
                    BudgetRevisionId(NameBasedId.of("budget-revision", budget.meta.id.value, "2026-11-05"))
                f.trail.shouldHaveAudited(
                    "budget",
                    budget.meta.id.value,
                    AuditAction.CREATE,
                    changes =
                        mapOf(
                            "name" to FieldChange(null, "Food"),
                            "period_type" to FieldChange(null, "MONTHLY"),
                            "anchor_date" to FieldChange(null, "2026-11-05"),
                            "counting_mode" to FieldChange(null, "AUTO"),
                            "scope_kind" to FieldChange(null, "OVERALL"),
                            "alert_threshold_bps" to FieldChange(null, "9000"),
                        ),
                    userId = me.user.id,
                    deviceId = me.device.id,
                )
                f.trail.shouldHaveAudited(
                    "budget_revision",
                    revision.meta.id.value,
                    AuditAction.CREATE,
                    changes =
                        mapOf(
                            "budget_id" to FieldChange(null, budget.meta.id.value),
                            "effective_from" to FieldChange(null, "2026-11-05"),
                            "limit_amount" to FieldChange(null, "80000"),
                        ),
                    userId = me.user.id,
                    deviceId = me.device.id,
                )
            }

            test("YEARLY, NONE, CUSTOM and WEEKLY budgets each get revision 1 on their anchor") {
                val f = BudgetFixture()
                f.kit.initialise()
                val anchor = f.date(2026, 4, 1)
                val schedules =
                    listOf(
                        BudgetSchedule(PeriodType.YEARLY, anchor),
                        BudgetSchedule(PeriodType.NONE, anchor),
                        BudgetSchedule(PeriodType.CUSTOM, anchor, f.date(2026, 6, 30)),
                        BudgetSchedule(PeriodType.WEEKLY, anchor),
                    )

                schedules.forEachIndexed { i, schedule -> f.service.create(f.draft("B$i", schedule)) }

                f.stored().map { it.schedule } shouldBe schedules
                f.storedRevisions().map { it.effectiveFrom } shouldBe List(4) { anchor }
            }

            test("a scope of live expense categories and tags is stored, sub-categories included") {
                val f = BudgetFixture()
                f.kit.initialise()
                val food = f.category("Food")
                val sub = f.subCategory(food, "Eating out")
                val travel = f.tag("Travel")
                val scope = BudgetScope(setOf(food.meta.id, sub.meta.id), setOf(travel.meta.id))

                val budget = f.service.create(f.draft(counting = BudgetCounting.Auto(scope)))

                budget.scope shouldBe scope
                budget.isOverall shouldBe false
                val audited = f.trail.single { it.entityId == budget.meta.id.value }.changes
                audited["scope_kind"] shouldBe FieldChange(null, "SELECTED")
                audited["category_ids"] shouldBe
                    FieldChange(null, listOf(food.meta.id.value, sub.meta.id.value).sorted().joinToString(","))
                audited["tag_ids"] shouldBe FieldChange(null, travel.meta.id.value)
            }

            test("a MANUAL budget has no scope; mode and scope kind are stored as MANUAL and empty") {
                val f = BudgetFixture()
                f.kit.initialise()

                val budget = f.service.create(f.draft(counting = BudgetCounting.Manual))

                budget.counting shouldBe BudgetCounting.Manual
                budget.scope shouldBe null
                budget.scopeKind shouldBe null
                f.trail.shouldHaveAudited(
                    "budget",
                    budget.meta.id.value,
                    AuditAction.CREATE,
                    changes =
                        mapOf(
                            "name" to FieldChange(null, "Food"),
                            "period_type" to FieldChange(null, "MONTHLY"),
                            "anchor_date" to FieldChange(null, "2026-11-01"),
                            "counting_mode" to FieldChange(null, "MANUAL"),
                            "alert_threshold_bps" to FieldChange(null, "8000"),
                        ),
                )
            }
        }

        context("refusals leave no row and no audit entry") {
            test("an invalid draft is refused before anything is written") {
                val f = BudgetFixture()
                f.kit.initialise()

                f.shouldRefuse<LedgerError.BlankName> { f.service.create(f.draft(name = " ")) }
                f.shouldRefuse<LedgerError.AmountNotPositive> { f.service.create(f.draft(limit = 0)) }
                f.shouldRefuse<LedgerError.InvalidRange> { f.service.create(f.draft(threshold = 0)) }
            }

            test("before first-run setup it fails closed") {
                val f = BudgetFixture()

                f.shouldRefuse<LedgerError.NotInitialised> { f.service.create(f.draft()) }
            }

            test("a duplicate name, whatever the case or padding, is DuplicateName(budget)") {
                val f = BudgetFixture()
                f.kit.initialise()
                f.createMonthly("Food")

                f.shouldRefuse<LedgerError.DuplicateName> { f.service.create(f.draft(name = "food")) }.what shouldBe
                    "budget"
                f.shouldRefuse<LedgerError.DuplicateName> { f.service.create(f.draft(name = " FOOD ")) }
                f.stored().size shouldBe 1
            }

            test("an archived budget still holds its name, a deleted one frees it") {
                val f = BudgetFixture()
                f.kit.initialise()
                val archived = f.createMonthly("Travel")
                f.archive(archived)
                val deleted = f.createMonthly("Work")
                f.service.delete(deleted.meta.id)

                f.shouldRefuse<LedgerError.DuplicateName> { f.service.create(f.draft(name = "travel")) }
                f.service.create(f.draft(name = "work")).name shouldBe "work"
            }

            test("an income category is KindMismatch") {
                val f = BudgetFixture()
                f.kit.initialise()
                val salary = f.category("Salary", CategoryKind.INCOME)

                f.shouldRefuse<LedgerError.KindMismatch> {
                    f.service.create(f.draft(counting = BudgetCounting.Auto(BudgetScope(setOf(salary.meta.id)))))
                }
            }

            test("an archived, deleted or unknown category is Archived, Deleted or NotFound") {
                val f = BudgetFixture()
                f.kit.initialise()
                val archived = f.category("Old")
                f.kit.categories.archive(archived.meta.id)
                val deleted = f.category("Gone")
                f.kit.categories.delete(deleted.meta.id)
                val unknown = CategoryId("00000000-0000-0000-0000-000000000000")

                fun draftWith(id: CategoryId) = f.draft(counting = BudgetCounting.Auto(BudgetScope(setOf(id))))

                f.shouldRefuse<LedgerError.Archived> { f.service.create(draftWith(archived.meta.id)) }.what shouldBe
                    "category"
                f.shouldRefuse<LedgerError.Deleted> { f.service.create(draftWith(deleted.meta.id)) }.what shouldBe
                    "category"
                f.shouldRefuse<LedgerError.NotFound> { f.service.create(draftWith(unknown)) }.what shouldBe "category"
            }

            test("an archived, deleted or unknown tag is Archived, Deleted or NotFound") {
                val f = BudgetFixture()
                f.kit.initialise()
                val archived = f.tag("Old")
                f.kit.tags.archive(archived.meta.id)
                val deleted = f.tag("Gone")
                f.kit.tags.delete(deleted.meta.id)
                val unknown = TagId("00000000-0000-0000-0000-000000000000")

                fun draftWith(id: TagId) = f.draft(counting = BudgetCounting.Auto(BudgetScope(tagIds = setOf(id))))

                f.shouldRefuse<LedgerError.Archived> { f.service.create(draftWith(archived.meta.id)) }.what shouldBe
                    "tag"
                f.shouldRefuse<LedgerError.Deleted> { f.service.create(draftWith(deleted.meta.id)) }.what shouldBe "tag"
                f.shouldRefuse<LedgerError.NotFound> { f.service.create(draftWith(unknown)) }.what shouldBe "tag"
            }

            test("one bad reference among good ones refuses the whole budget") {
                val f = BudgetFixture()
                f.kit.initialise()
                val good = f.category("Food")
                val bad = f.tag("Old")
                f.kit.tags.archive(bad.meta.id)

                f.shouldRefuse<LedgerError.Archived> {
                    f.service.create(
                        f.draft(counting = BudgetCounting.Auto(BudgetScope(setOf(good.meta.id), setOf(bad.meta.id)))),
                    )
                }
            }

            test("a store failure on the revision leaves no budget row and no audit entry") {
                val f = BudgetFixture()
                f.kit.initialise()
                val failing =
                    f.serviceWith(
                        f.budgetRepository,
                        FailingRevisions(f.revisionRepository, failOnInsert = 1),
                    )

                f.shouldRefuse<IllegalStateException> { failing.create(f.draft()) }

                f.service.create(f.draft()).name shouldBe "Food"
                f.stored().size shouldBe 1
                f.storedRevisions().size shouldBe 1
            }
        }

        test("the refusals carry fixed text, never the name") {
            val f = BudgetFixture()
            f.kit.initialise()
            f.createMonthly("Secret plan")

            val error = shouldThrow<LedgerError.DuplicateName> { f.service.create(f.draft(name = "secret plan")) }

            (error.message ?: "").contains("ecret") shouldBe false
        }
    })
