package dev.imagh.pft.budget

import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.ids.TagId
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.time.LocalDate

private val SOME_SCOPE = BudgetCounting.Auto(BudgetScope(tagIds = setOf(TagId("t"))))

/** The lists the Budgets tab reads and the budgets the transaction form offers (plan BD4, BD9, BD16). */
class BudgetServiceListsTest :
    FunSpec({
        context("lists") {
            test(
                "overall budgets first, then by name ignoring case, then by id; archived the same, deleted in neither",
            ) {
                val f = BudgetFixture()
                f.kit.initialise()
                // Written in this order (the fake returns them reversed), with ids that sort differently again.
                f.raw("b-5", "Zed")
                f.raw("b-1", "apple", SOME_SCOPE)
                f.raw("b-2", "banana", SOME_SCOPE)
                f.raw("b-3", "mango")
                f.raw("b-9", "Apple", SOME_SCOPE)
                f.raw("b-7", "Aaa", BudgetCounting.Manual)
                f.raw("b-8", "Gone")
                f.service.archive(BudgetId("b-5"))
                f.service.archive(BudgetId("b-2"))
                f.service.delete(BudgetId("b-8"))

                val lists = f.service.lists()

                // Active: overall "mango"; then a MANUAL budget is not overall: Aaa, apple (b-1), Apple (b-9).
                lists.active.map { it.meta.id.value } shouldBe listOf("b-3", "b-7", "b-1", "b-9")
                // Archived: overall "Zed" first, then "banana".
                lists.archived.map { it.meta.id.value } shouldBe listOf("b-5", "b-2")
            }
        }

        context("assignable") {
            val nov15 = LocalDate.of(2026, 11, 15)

            test("active MANUAL budgets with a period containing the date, in list order") {
                val f = BudgetFixture()
                f.kit.initialise()
                val anchor = f.date(2026, 11, 1)

                suspend fun manual(
                    id: String,
                    name: String,
                    schedule: BudgetSchedule,
                ) = f.raw(id, name, BudgetCounting.Manual, schedule)

                // Present on 15 Nov.
                manual("b-1", "Monthly", f.monthly(anchor))
                manual("b-2", "Custom in range", BudgetSchedule(PeriodType.CUSTOM, anchor, f.date(2026, 11, 30)))
                manual("b-3", "None earlier", BudgetSchedule(PeriodType.NONE, f.date(2026, 10, 1)))
                manual("b-4", "Starts today", BudgetSchedule(PeriodType.NONE, nov15))
                manual("b-5", "Ends today", BudgetSchedule(PeriodType.CUSTOM, anchor, nov15))
                manual("b-6", "Weekly", BudgetSchedule(PeriodType.WEEKLY, f.date(2026, 11, 2)))
                // Absent.
                manual("b-7", "Monthly later", f.monthly(f.date(2027, 1, 1)))
                manual("b-8", "Custom ended", BudgetSchedule(PeriodType.CUSTOM, anchor, f.date(2026, 11, 14)))
                manual("b-9", "None later", BudgetSchedule(PeriodType.NONE, f.date(2026, 11, 16)))
                manual("b-10", "Archived", f.monthly(anchor))
                manual("b-11", "Deleted", f.monthly(anchor))
                f.raw("b-12", "Auto", BudgetCounting.Auto(), f.monthly(anchor))
                f.service.archive(BudgetId("b-10"))
                f.service.delete(BudgetId("b-11"))

                f.service.assignable(nov15).map { it.name } shouldBe
                    listOf("Custom in range", "Ends today", "Monthly", "None earlier", "Starts today", "Weekly")
            }

            test(
                "the date picks the period: an older month is offered, a date before the anchor is not",
            ) {
                val f = BudgetFixture()
                f.kit.initialise()
                f.raw("b-1", "Monthly", BudgetCounting.Manual, f.monthly(f.date(2026, 11, 1)))

                f.service.assignable(f.date(2026, 11, 1)).map { it.name } shouldBe listOf("Monthly")
                f.service.assignable(f.date(2027, 3, 9)).map { it.name } shouldBe listOf("Monthly")
                f.service.assignable(f.date(2026, 10, 31)) shouldBe emptyList()
            }
        }
    })
