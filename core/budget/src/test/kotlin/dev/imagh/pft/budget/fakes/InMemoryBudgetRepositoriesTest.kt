package dev.imagh.pft.budget.fakes

import dev.imagh.pft.budget.BudgetFixture
import dev.imagh.pft.ledger.ids.BudgetId
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

/** The fakes are tested like code (digest "Test quality"): what they promise the service tests. */
class InMemoryBudgetRepositoriesTest :
    FunSpec({
        test("allLive skips tombstones and returns newest first") {
            val f = BudgetFixture()
            f.kit.initialise()
            val first = f.createMonthly("First")
            val second = f.createMonthly("Second")
            val third = f.createMonthly("Third")
            f.service.delete(second.meta.id)

            f.budgetRepository.allLive().map { it.meta.id } shouldBe listOf(third.meta.id, first.meta.id)
        }

        test("forBudget returns only that budget's revisions, newest first") {
            val f = BudgetFixture()
            f.kit.initialise()
            val one = f.createMonthly("One")
            val other = f.createMonthly("Other")
            f.service.edit(one.meta.id, f.edit(one, limit = 900_00), f.date(2026, 12, 10))

            val revisions = f.revisionRepository.forBudget(one.meta.id)

            revisions.map { it.effectiveFrom } shouldBe listOf(f.date(2026, 12, 1), f.date(2026, 11, 1))
            f.revisionRepository.forBudget(other.meta.id).size shouldBe 1
            f.revisionRepository.forBudget(BudgetId("00000000-0000-0000-0000-000000000000")) shouldBe emptyList()
        }
    })
