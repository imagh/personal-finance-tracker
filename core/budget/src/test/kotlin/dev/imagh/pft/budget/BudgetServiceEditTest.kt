package dev.imagh.pft.budget

import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.FieldChange
import dev.imagh.pft.ledger.category.CategoryKind
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.ids.BudgetRevisionId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.NameBasedId
import dev.imagh.pft.ledger.matchers.shouldHaveAudited
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.money.Paise
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import java.time.LocalDate

private fun revisionId(
    budget: Budget,
    from: LocalDate,
) = BudgetRevisionId(NameBasedId.of("budget-revision", budget.meta.id.value, from.toString()))

/** Editing a budget: the revision rule (BD6, B-4), the name and scope rules and the no-op cases. */
class BudgetServiceEditTest :
    FunSpec({
        context("limit revisions") {
            test("an edit on 10 Dec of a monthly budget (anchor 1 Nov) writes a revision effective 1 Dec") {
                val f = BudgetFixture()
                val me = f.kit.initialise()
                val budget = f.createMonthly()
                val dec10 = f.date(2026, 12, 10)

                f.service.edit(budget.meta.id, f.edit(budget, limit = 900_00), dec10)

                f.storedRevisions() shouldHaveSize 2
                val created = f.storedRevisions().single { it.effectiveFrom == f.date(2026, 12, 1) }
                created.limitAmount shouldBe Paise(900_00)
                created.meta.id shouldBe revisionId(budget, f.date(2026, 12, 1))
                f.trail.shouldHaveAudited(
                    "budget_revision",
                    created.meta.id.value,
                    AuditAction.CREATE,
                    userId = me.user.id,
                    deviceId = me.device.id,
                )
                f.stored().single() shouldBe budget
            }

            test("a second edit in the same period updates that revision: one row, an UPDATE audit with old and new") {
                val f = BudgetFixture()
                f.kit.initialise()
                val budget = f.createMonthly()
                f.service.edit(budget.meta.id, f.edit(budget, limit = 900_00), f.date(2026, 12, 10))

                f.service.edit(budget.meta.id, f.edit(budget, limit = 950_00), f.date(2026, 12, 20))

                f.storedRevisions() shouldHaveSize 2
                val dec = f.storedRevisions().single { it.effectiveFrom == f.date(2026, 12, 1) }
                dec.limitAmount shouldBe Paise(950_00)
                f.trail.shouldHaveAudited(
                    "budget_revision",
                    dec.meta.id.value,
                    AuditAction.UPDATE,
                    changes = mapOf("limit_amount" to FieldChange("90000", "95000")),
                )
            }

            test("November keeps its limit, December has the new one, and get shows the shown period's limit (B-4)") {
                val f = BudgetFixture()
                f.kit.initialise()
                val budget = f.createMonthly()
                f.service.edit(budget.meta.id, f.edit(budget, limit = 900_00), f.date(2026, 12, 10))

                val revisions = f.storedRevisions()
                Revisions.limitFor(revisions, f.date(2026, 11, 1)) shouldBe Paise(800_00)
                Revisions.limitFor(revisions, f.date(2026, 12, 1)) shouldBe Paise(900_00)
                f.service.get(budget.meta.id, f.date(2026, 11, 20))?.limit shouldBe Paise(800_00)
                f.service.get(budget.meta.id, f.date(2026, 12, 10))?.limit shouldBe Paise(900_00)
                f.service.get(budget.meta.id, f.date(2026, 12, 10))?.budget shouldBe budget
            }

            test(
                "an unchanged limit writes no revision, but the same figure as an earlier period's does in a later one",
            ) {
                val f = BudgetFixture()
                f.kit.initialise()
                val budget = f.createMonthly()

                f.service.edit(budget.meta.id, f.edit(budget, limit = 800_00), f.date(2026, 12, 10))
                f.storedRevisions() shouldHaveSize 1

                f.service.edit(budget.meta.id, f.edit(budget, limit = 900_00), f.date(2026, 12, 10))
                f.service.edit(budget.meta.id, f.edit(budget, limit = 800_00), f.date(2027, 1, 10))
                f.storedRevisions().map { it.effectiveFrom to it.limitAmount.value }.toSet() shouldBe
                    setOf(
                        f.date(2026, 11, 1) to 800_00L,
                        f.date(2026, 12, 1) to 900_00L,
                        f.date(2027, 1, 1) to 800_00L,
                    )
            }

            test("YEARLY: an edit in the first year updates revision 1, in the second year inserts a revision") {
                val f = BudgetFixture()
                f.kit.initialise()
                val budget =
                    f.service.create(f.draft(schedule = BudgetSchedule(PeriodType.YEARLY, f.date(2026, 4, 1))))

                f.service.edit(budget.meta.id, f.edit(budget, limit = 900_00), f.date(2026, 6, 10))
                f.storedRevisions().map { it.effectiveFrom to it.limitAmount.value } shouldBe
                    listOf(f.date(2026, 4, 1) to 900_00L)

                f.service.edit(budget.meta.id, f.edit(budget, limit = 1_000_00), f.date(2027, 6, 10))
                f.storedRevisions().map { it.effectiveFrom to it.limitAmount.value } shouldBe
                    listOf(f.date(2026, 4, 1) to 900_00L, f.date(2027, 4, 1) to 1_000_00L)
            }

            test("NONE and CUSTOM: an edit updates revision 1, whatever today is, with the old and new limit audited") {
                val f = BudgetFixture()
                f.kit.initialise()
                val anchor = f.date(2026, 11, 1)
                val none = f.service.create(f.draft("None", BudgetSchedule(PeriodType.NONE, anchor)))
                val custom =
                    f.service.create(f.draft("Custom", BudgetSchedule(PeriodType.CUSTOM, anchor, f.date(2026, 11, 30))))

                // None: any day on or after the anchor, and a day before it. Custom: inside, after the end, before.
                f.service.edit(none.meta.id, f.edit(none, limit = 900_00), f.date(2030, 1, 1))
                f.service.edit(custom.meta.id, f.edit(custom, limit = 900_00), f.date(2027, 5, 5))
                f.service.edit(custom.meta.id, f.edit(custom, limit = 950_00), f.date(2026, 10, 1))

                f.storedRevisions() shouldHaveSize 2
                f.storedRevisions().all { it.effectiveFrom == anchor } shouldBe true
                f.storedRevisions().single { it.budgetId == none.meta.id }.limitAmount shouldBe Paise(900_00)
                val customRevision = f.storedRevisions().single { it.budgetId == custom.meta.id }
                customRevision.limitAmount shouldBe Paise(950_00)
                f.trail.shouldHaveAudited(
                    "budget_revision",
                    customRevision.meta.id.value,
                    AuditAction.UPDATE,
                    changes = mapOf("limit_amount" to FieldChange("90000", "95000")),
                )
                f.trail.shouldHaveAudited(
                    "budget_revision",
                    customRevision.meta.id.value,
                    AuditAction.UPDATE,
                    changes = mapOf("limit_amount" to FieldChange("80000", "90000")),
                )
            }

            test("an edit before the anchor changes revision 1") {
                val f = BudgetFixture()
                f.kit.initialise()
                val budget = f.createMonthly()

                f.service.edit(budget.meta.id, f.edit(budget, limit = 900_00), f.date(2026, 10, 15))

                f.storedRevisions().map { it.effectiveFrom to it.limitAmount.value } shouldBe
                    listOf(f.date(2026, 11, 1) to 900_00L)
            }

            test("a name-only edit writes no revision, only the budget's UPDATE") {
                val f = BudgetFixture()
                f.kit.initialise()
                val budget = f.createMonthly("Food")
                val revisions = f.storedRevisions()
                val before = f.trail.size

                f.service.edit(budget.meta.id, f.edit(budget, name = " Groceries "), f.date(2026, 12, 10))

                f.storedRevisions() shouldBe revisions
                f.trail shouldHaveSize before + 1
                f.trail.shouldHaveAudited(
                    "budget",
                    budget.meta.id.value,
                    AuditAction.UPDATE,
                    changes = mapOf("name" to FieldChange("Food", "Groceries")),
                )
            }
        }

        context("nothing changed") {
            test("an edit that changes nothing writes no row and no audit entry") {
                val f = BudgetFixture()
                f.kit.initialise()
                val budget = f.createMonthly()
                val rows = f.stored()
                val revisions = f.storedRevisions()
                val before = f.trail.size

                val result = f.service.edit(budget.meta.id, f.edit(budget), f.date(2026, 12, 10))

                result shouldBe budget
                f.stored() shouldBe rows
                f.storedRevisions() shouldBe revisions
                f.trail shouldHaveSize before
            }
        }

        context("name") {
            test("a case-only change to its own name is fine; another live budget's name is DuplicateName") {
                val f = BudgetFixture()
                f.kit.initialise()
                val food = f.createMonthly("Food")
                f.createMonthly("Travel")

                f.service.edit(food.meta.id, f.edit(food, name = "FOOD"), f.date(2026, 11, 2)).name shouldBe "FOOD"
                f
                    .shouldRefuse<LedgerError.DuplicateName> {
                        f.service.edit(food.meta.id, f.edit(food, name = " travel "), f.date(2026, 11, 2))
                    }.what shouldBe "budget"
            }

            test("a refused edit writes no revision either, even when the limit changed too") {
                val f = BudgetFixture()
                f.kit.initialise()
                val food = f.createMonthly("Food")
                f.createMonthly("Travel")

                f.shouldRefuse<LedgerError.DuplicateName> {
                    f.service.edit(food.meta.id, f.edit(food, name = "travel", limit = 900_00), f.date(2026, 12, 10))
                }
                f.shouldRefuse<LedgerError.BlankName> {
                    f.service.edit(food.meta.id, f.edit(food, name = " ", limit = 900_00), f.date(2026, 12, 10))
                }
            }

            test("a deleted budget's name is free for an edit") {
                val f = BudgetFixture()
                f.kit.initialise()
                val food = f.createMonthly("Food")
                val gone = f.createMonthly("Travel")
                f.service.delete(gone.meta.id)

                f.service.edit(food.meta.id, f.edit(food, name = "travel"), f.date(2026, 11, 2)).name shouldBe "travel"
            }
        }

        context("which budget") {
            test("an unknown budget is NotFound(budget), a deleted one is Deleted(budget)") {
                val f = BudgetFixture()
                f.kit.initialise()
                val food = f.createMonthly("Food")
                f.service.delete(food.meta.id)

                f
                    .shouldRefuse<LedgerError.NotFound> {
                        f.service.edit(
                            BudgetId("00000000-0000-0000-0000-000000000000"),
                            f.edit(food),
                            f.date(2026, 11, 2),
                        )
                    }.what shouldBe "budget"
                f
                    .shouldRefuse<LedgerError.Deleted> {
                        f.service.edit(food.meta.id, f.edit(food, limit = 900_00), f.date(2026, 11, 2))
                    }.what shouldBe "budget"
            }

            test("an archived budget can still be edited and stays archived") {
                val f = BudgetFixture()
                f.kit.initialise()
                val food = f.archive(f.createMonthly("Food"))

                val edited = f.service.edit(food.meta.id, f.edit(food, name = "Meals"), f.date(2026, 11, 2))

                edited.name shouldBe "Meals"
                edited.meta.isArchived shouldBe true
            }
        }

        context("scope") {
            test("an edit keeps an archived category already in scope but refuses adding one") {
                val f = BudgetFixture()
                f.kit.initialise()
                val old = f.category("Old")
                val other = f.category("Other")
                val budget = f.service.create(f.draft(counting = BudgetCounting.Auto(BudgetScope(setOf(old.meta.id)))))
                f.kit.categories.archive(old.meta.id)
                f.kit.categories.archive(other.meta.id)

                // Staying in scope is fine, as is an edit of something else entirely.
                f.service.edit(budget.meta.id, f.edit(budget, name = "Renamed"), f.date(2026, 11, 2)).scope shouldBe
                    BudgetScope(setOf(old.meta.id))
                // Adding an archived one is refused, with nothing written.
                f.shouldRefuse<LedgerError.Archived> {
                    f.service.edit(
                        budget.meta.id,
                        f.edit(budget, scope = BudgetScope(setOf(old.meta.id, other.meta.id))),
                        f.date(2026, 11, 2),
                    )
                }
            }

            test("an edit keeps a deleted tag already in scope but refuses adding one") {
                val f = BudgetFixture()
                f.kit.initialise()
                val kept = f.tag("Kept")
                val added = f.tag("Added")
                val budget =
                    f.service.create(
                        f.draft(counting = BudgetCounting.Auto(BudgetScope(tagIds = setOf(kept.meta.id)))),
                    )
                f.kit.tags.archive(kept.meta.id)
                f.kit.tags.delete(added.meta.id)

                f.service.edit(budget.meta.id, f.edit(budget, limit = 900_00), f.date(2026, 11, 2))
                f.shouldRefuse<LedgerError.Deleted> {
                    f.service.edit(
                        budget.meta.id,
                        f.edit(budget, scope = BudgetScope(tagIds = setOf(kept.meta.id, added.meta.id))),
                        f.date(2026, 11, 2),
                    )
                }
            }

            test("adding a live category, an unknown one or an income one") {
                val f = BudgetFixture()
                f.kit.initialise()
                val food = f.category("Food")
                val salary = f.category("Salary", CategoryKind.INCOME)
                val budget = f.createMonthly()

                f.shouldRefuse<LedgerError.KindMismatch> {
                    f.service.edit(
                        budget.meta.id,
                        f.edit(budget, scope = BudgetScope(setOf(salary.meta.id))),
                        f.date(2026, 11, 2),
                    )
                }
                f.shouldRefuse<LedgerError.NotFound> {
                    val unknown = CategoryId("00000000-0000-0000-0000-000000000000")
                    f.service.edit(
                        budget.meta.id,
                        f.edit(budget, scope = BudgetScope(setOf(unknown))),
                        f.date(2026, 11, 2),
                    )
                }
                val edited =
                    f.service.edit(
                        budget.meta.id,
                        f.edit(budget, scope = BudgetScope(setOf(food.meta.id))),
                        f.date(2026, 11, 2),
                    )
                edited.scope shouldBe BudgetScope(setOf(food.meta.id))
                edited.scopeKind shouldBe ScopeKind.SELECTED
                f.trail.shouldHaveAudited(
                    "budget",
                    budget.meta.id.value,
                    AuditAction.UPDATE,
                    changes =
                        mapOf(
                            "scope_kind" to FieldChange("OVERALL", "SELECTED"),
                            "category_ids" to FieldChange(null, food.meta.id.value),
                        ),
                )
            }

            test("emptying the scope makes the budget overall") {
                val f = BudgetFixture()
                f.kit.initialise()
                val food = f.category("Food")
                val budget = f.service.create(f.draft(counting = BudgetCounting.Auto(BudgetScope(setOf(food.meta.id)))))

                val edited = f.service.edit(budget.meta.id, f.edit(budget, scope = BudgetScope()), f.date(2026, 11, 2))

                edited.isOverall shouldBe true
                edited.scopeKind shouldBe ScopeKind.OVERALL
            }

            test("a scope on a MANUAL budget, or none on an AUTO one, is InvalidRange") {
                val f = BudgetFixture()
                f.kit.initialise()
                val food = f.category("Food")
                val manual = f.service.create(f.draft("Manual", counting = BudgetCounting.Manual))
                val auto = f.createMonthly("Auto")

                f.shouldRefuse<LedgerError.InvalidRange> {
                    f.service.edit(
                        manual.meta.id,
                        f.edit(manual, scope = BudgetScope(setOf(food.meta.id))),
                        f.date(2026, 11, 2),
                    )
                }
                f.shouldRefuse<LedgerError.InvalidRange> {
                    f.service.edit(auto.meta.id, f.edit(auto, scope = null), f.date(2026, 11, 2))
                }
            }

            test("a MANUAL budget is edited without a scope and stays MANUAL") {
                val f = BudgetFixture()
                f.kit.initialise()
                val manual = f.service.create(f.draft("Manual", counting = BudgetCounting.Manual))

                val edited =
                    f.service.edit(
                        manual.meta.id,
                        f.edit(manual, name = "Trip", threshold = 5_000),
                        f.date(2026, 11, 2),
                    )

                edited.counting shouldBe BudgetCounting.Manual
                edited.scopeKind shouldBe null
                edited.name shouldBe "Trip"
                edited.alertThresholdBps shouldBe 5_000
            }
        }

        context("all or nothing") {
            test("a store failure on the revision rolls the budget's own change back too") {
                val f = BudgetFixture()
                f.kit.initialise()
                val budget = f.createMonthly("Food")
                val failing =
                    f.serviceWith(
                        f.budgetRepository,
                        FailingRevisions(f.revisionRepository, failOnInsert = 1),
                    )

                f.shouldRefuse<IllegalStateException> {
                    failing.edit(budget.meta.id, f.edit(budget, name = "Meals", limit = 900_00), f.date(2026, 12, 10))
                }

                f.service
                    .edit(
                        budget.meta.id,
                        f.edit(budget, name = "Meals", limit = 900_00),
                        f.date(2026, 12, 10),
                    ).name shouldBe
                    "Meals"
                f.storedRevisions() shouldHaveSize 2
            }

            test("a failed revision update leaves the earlier revision and the budget as they were") {
                val f = BudgetFixture()
                f.kit.initialise()
                val budget = f.createMonthly("Food")
                f.service.edit(budget.meta.id, f.edit(budget, limit = 900_00), f.date(2026, 12, 10))
                val failing =
                    f.serviceWith(
                        f.budgetRepository,
                        FailingRevisions(f.revisionRepository, failOnUpdate = 1),
                    )

                f.shouldRefuse<IllegalStateException> {
                    failing.edit(budget.meta.id, f.edit(budget, name = "Meals", limit = 950_00), f.date(2026, 12, 20))
                }
            }
        }
    })
