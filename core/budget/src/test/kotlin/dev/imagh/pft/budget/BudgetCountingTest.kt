package dev.imagh.pft.budget

import dev.imagh.pft.ledger.query.LedgerEntry
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import java.time.Instant

private val food = category("food")
private val veg = category("veg", parent = "food")
private val fuel = category("fuel")
private val tree = listOf(food, veg, fuel, category("loan_emi"))

private fun count(
    budget: Budget,
    vararg entries: LedgerEntry.Single,
) = BudgetCalculator.count(budget, tree, entries.toList())

private fun List<BudgetEntry>.byId() = map { it.entry.transaction.meta.id.value to it.counted.value }

/**
 * What each budget counts of an expense (plan BD8, BD15): one exhaustive rule per counting mode, the whole
 * amount for overall and MANUAL, the matching lines for a scope, each line at most once.
 */
class BudgetCountingTest :
    FunSpec({
        context("an overall budget") {
            test("counts every expense's whole amount once: uncategorised lines and an EMI included") {
                val itemised = entry("itemised", 2_000_00, lines = listOf(L(1_200_00, "food"), L(800_00)))
                val plain = entry("plain", 500_00)
                val emi = entry("emi", 3_000_00, lines = listOf(L(3_000_00, "loan_emi")))

                val counted = count(scoped(), itemised, plain, emi)

                counted.byId().toSet() shouldBe setOf("itemised" to 2_000_00L, "plain" to 500_00L, "emi" to 3_000_00L)
                counted.total() shouldBe 5_500_00
            }
        }

        context("a category scope") {
            test("counts only the in-scope line of an itemised Rs 2,000 expense, while overall counts it whole") {
                val itemised = entry("t", 2_000_00, lines = listOf(L(1_200_00, "food"), L(800_00, "fuel")))

                count(scoped(categories = setOf("food")), itemised).byId() shouldBe listOf("t" to 1_200_00L)
                count(scoped(), itemised).byId() shouldBe listOf("t" to 2_000_00L)
            }

            test("a parent includes its sub-category's lines; a sub-category does not include its parent's") {
                val e =
                    entry(
                        "t",
                        700_00,
                        lines = listOf(L(100_00, "food"), L(200_00, "veg"), L(400_00, "fuel")),
                    )

                count(scoped(categories = setOf("food")), e).total() shouldBe 300_00
                count(scoped(categories = setOf("veg")), e).total() shouldBe 200_00
            }

            test("an archived sub-category still counts toward its parent: its spending is history") {
                val archivedChild = veg.copy(meta = veg.meta.copy(archivedAt = Instant.parse("2026-11-05T00:00:00Z")))
                val e = entry("t", 200_00, lines = listOf(L(200_00, "veg")))

                BudgetCalculator
                    .count(scoped(categories = setOf("food")), listOf(food, archivedChild), listOf(e))
                    .total() shouldBe 200_00
            }

            test("a scoped category that is no longer in the tree still counts its own lines") {
                val e = entry("t", 150_00, lines = listOf(L(150_00, "gone")))

                count(scoped(categories = setOf("gone")), e).total() shouldBe 150_00
            }

            test("an expense with no line in scope is absent, not a zero entry") {
                val e = entry("t", 400_00, lines = listOf(L(400_00, "fuel")))

                count(scoped(categories = setOf("food")), e).shouldBeEmpty()
            }
        }

        context("a tag scope") {
            test("matches a line carrying any scoped tag") {
                val e =
                    entry(
                        "t",
                        600_00,
                        lines = listOf(L(100_00, tags = setOf("trip")), L(200_00, tags = setOf("work")), L(300_00)),
                    )

                count(scoped(tags = setOf("trip", "work")), e).total() shouldBe 300_00
            }

            test("a line matching both a scoped category and a scoped tag counts once") {
                val e = entry("t", 500_00, lines = listOf(L(500_00, "food", setOf("trip"))))

                count(scoped(categories = setOf("food"), tags = setOf("trip")), e).total() shouldBe 500_00
            }

            test("lines matching by different dimensions of one expense are both counted") {
                val e = entry("t", 500_00, lines = listOf(L(200_00, "food"), L(300_00, tags = setOf("trip"))))

                count(scoped(categories = setOf("food"), tags = setOf("trip")), e).total() shouldBe 500_00
            }
        }

        context("a MANUAL budget") {
            val manual = budgetOf(BudgetCounting.Manual, id = "goa")

            test("counts the whole amount of each assigned expense, whatever its categories") {
                val parts = listOf(L(1_200_00, "food"), L(800_00))
                val itemised = entry("a", 2_000_00, budgets = setOf("goa"), lines = parts)
                val plain = entry("b", 350_00, budgets = setOf("goa"))

                count(manual, itemised, plain).byId().toSet() shouldBe setOf("a" to 2_000_00L, "b" to 350_00L)
            }

            test("with no assignments it counts nothing while 50 unassigned expenses sit in the window") {
                val unassigned = (1..50).map { entry("u$it", 10_00L + it) }

                count(manual, *unassigned.toTypedArray()).shouldBeEmpty()
            }

            test("an expense assigned only to another budget does not count") {
                count(manual, entry("a", 100_00, budgets = setOf("wedding"))).shouldBeEmpty()
            }

            test("an expense assigned to two budgets counts in both, in full") {
                val shared = entry("a", 900_00, budgets = setOf("goa", "wedding"))

                count(manual, shared).total() shouldBe 900_00
                count(budgetOf(BudgetCounting.Manual, id = "wedding"), shared).total() shouldBe 900_00
            }

            test("an AUTO budget ignores assignments") {
                count(scoped(), entry("a", 100_00, budgets = setOf("goa"))).total() shouldBe 100_00
                count(scoped(categories = setOf("fuel")), entry("a", 100_00, budgets = setOf("b-1"))).shouldBeEmpty()
            }
        }

        context("the counted list") {
            val at = { day: Int, hour: Int -> Instant.parse("2026-11-%02dT%02d:00:00Z".format(day, hour)) }

            test("is newest first with the id ascending as the tie-break, whatever order it came in") {
                val old = entry("old", 10_00, at = at(1, 9))
                val tieB = entry("b", 10_00, at = at(5, 9))
                val tieA = entry("a", 10_00, at = at(5, 9))
                val newest = entry("newest", 10_00, at = at(9, 9))

                count(scoped(), tieB, old, newest, tieA).map { it.entry.transaction.meta.id.value } shouldContainExactly
                    listOf("newest", "a", "b", "old")
            }

            test("the date of the transaction decides the order, not the order of the ids") {
                val z = entry("z", 10_00, at = at(9, 9))
                val a = entry("a", 10_00, at = at(1, 9))

                count(scoped(), a, z).map { it.entry.transaction.meta.id.value } shouldContainExactly listOf("z", "a")
            }

            test("keeps the entry's lines whole even when only some of them count") {
                val e = entry("t", 500_00, lines = listOf(L(200_00, "food"), L(300_00, "fuel")))

                val counted = count(scoped(categories = setOf("food")), e).single()

                counted.entry shouldBe e
                counted.counted.value shouldBe 200_00
            }
        }
    })
