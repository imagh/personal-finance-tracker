package dev.imagh.pft.budget

import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.validation.LedgerError
import io.kotest.assertions.throwables.shouldNotThrowAny
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

/**
 * [BudgetAssignmentCheck], the budget side of the ledger's `AssignableBudgets` port (plan BD14, BD16), against
 * the real in-memory budget repository: a live MANUAL budget passes and every other state is refused with its
 * own error. The error text names the kind of record, never an id or a name.
 */
class BudgetAssignmentCheckTest :
    FunSpec({
        /** A fixture with one initialised device and the check over its budget repository. */
        suspend fun started(): Pair<BudgetFixture, BudgetAssignmentCheck> {
            val f = BudgetFixture()
            f.kit.initialise()
            return f to BudgetAssignmentCheck(f.budgetRepository)
        }

        suspend fun BudgetFixture.manual(name: String): Budget =
            service.create(draft(name = name, counting = BudgetCounting.Manual))

        test("live MANUAL budgets pass, singly and together") {
            val (f, check) = started()
            val a = f.manual("Goa trip")
            val b = f.manual("Wedding")

            shouldNotThrowAny {
                check.requireAssignable(listOf(a.meta.id))
                check.requireAssignable(listOf(a.meta.id, b.meta.id))
                check.requireAssignable(emptyList())
            }
        }

        test("an unknown budget is NotFound") {
            val (_, check) = started()

            shouldThrow<LedgerError.NotFound> { check.requireAssignable(listOf(BudgetId("ghost"))) }.what shouldBe
                "budget"
        }

        test("a deleted budget is Deleted") {
            val (f, check) = started()
            val gone = f.manual("Gone")
            f.service.delete(gone.meta.id)

            shouldThrow<LedgerError.Deleted> { check.requireAssignable(listOf(gone.meta.id)) }.what shouldBe "budget"
        }

        test("an archived budget is Archived, and assignable again once unarchived") {
            val (f, check) = started()
            val old = f.manual("Old")
            f.service.archive(old.meta.id)

            shouldThrow<LedgerError.Archived> { check.requireAssignable(listOf(old.meta.id)) }.what shouldBe "budget"

            f.service.unarchive(old.meta.id)
            shouldNotThrowAny { check.requireAssignable(listOf(old.meta.id)) }
        }

        test("an AUTO budget is NotAssignable: it counts by scope, never by assignment") {
            val (f, check) = started()
            val auto = f.createMonthly("Food")

            shouldThrow<LedgerError.NotAssignable> { check.requireAssignable(listOf(auto.meta.id)) }
        }

        test("an AUTO budget that is also archived reports the archive, as every other reference check does") {
            val (f, check) = started()
            val auto = f.createMonthly("Food")
            f.service.archive(auto.meta.id)

            shouldThrow<LedgerError.Archived> { check.requireAssignable(listOf(auto.meta.id)) }
        }

        test("one refusal among passing budgets refuses the call, and the order given decides which is reported") {
            val (f, check) = started()
            val good = f.manual("Good")
            val auto = f.createMonthly("Food")
            val archived = f.manual("Old")
            f.service.archive(archived.meta.id)

            shouldThrow<LedgerError.NotAssignable> {
                check.requireAssignable(
                    listOf(good.meta.id, auto.meta.id, archived.meta.id),
                )
            }
            shouldThrow<LedgerError.Archived> {
                check.requireAssignable(
                    listOf(good.meta.id, archived.meta.id, auto.meta.id),
                )
            }
        }

        test("no refusal names the budget: the messages carry the kind only") {
            val (f, check) = started()
            val auto = f.createMonthly("Secret name")
            f.manual("Gone").also { f.service.delete(it.meta.id) }.let { gone ->
                val messages =
                    listOf(
                        shouldThrow<LedgerError> { check.requireAssignable(listOf(auto.meta.id)) },
                        shouldThrow<LedgerError> { check.requireAssignable(listOf(gone.meta.id)) },
                        shouldThrow<LedgerError> { check.requireAssignable(listOf(BudgetId("ghost-id"))) },
                    ).map { it.message.orEmpty() }
                messages.forEach { m ->
                    listOf("Secret", "Gone", "ghost-id", auto.meta.id.value, gone.meta.id.value).forEach {
                        m.contains(it) shouldBe
                            false
                    }
                }
            }
        }
    })
