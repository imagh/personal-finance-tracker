package dev.imagh.pft.budget

import dev.imagh.pft.ledger.ids.BudgetId
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

/**
 * [BudgetNames]: a budget's name whatever its state (live, archived or deleted), for the audit history of a
 * transaction; an id that was never stored has none. Real in-memory budget repository.
 */
class BudgetNamesTest :
    FunSpec({
        suspend fun started(): Pair<BudgetFixture, BudgetNames> {
            val f = BudgetFixture()
            f.kit.initialise()
            return f to BudgetNames(f.budgetRepository)
        }

        test("a live, an archived and a deleted budget all read as their name") {
            val (f, names) = started()
            val live = f.service.create(f.draft(name = "Goa trip", counting = BudgetCounting.Manual))
            val old = f.service.create(f.draft(name = "Old", counting = BudgetCounting.Manual))
            val gone = f.service.create(f.draft(name = "Gone", counting = BudgetCounting.Manual))
            f.service.archive(old.meta.id)
            f.service.delete(gone.meta.id)

            names.name(live.meta.id) shouldBe "Goa trip"
            names.name(old.meta.id) shouldBe "Old"
            names.name(gone.meta.id) shouldBe "Gone"
        }

        test("an id that was never stored has no name") {
            val (_, names) = started()

            names.name(BudgetId("ghost")) shouldBe null
        }
    })
