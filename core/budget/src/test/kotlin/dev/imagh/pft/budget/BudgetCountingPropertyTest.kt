package dev.imagh.pft.budget

import dev.imagh.pft.budget.period.BudgetPeriod
import dev.imagh.pft.ledger.query.LedgerEntry
import dev.imagh.pft.ledger.transaction.TxnState
import dev.imagh.pft.money.Paise
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.arbitrary.bind
import io.kotest.property.arbitrary.boolean
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.long
import io.kotest.property.arbitrary.set
import io.kotest.property.checkAll
import java.time.Instant
import java.time.LocalDate

private val tree = listOf(category("food"), category("veg", "food"), category("fuel"))
private val categoryNames = listOf(null, "food", "veg", "fuel", "gone")
private val tagNames = listOf("t1", "t2")
private val period = BudgetPeriod(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30))

private data class Spec(
    val lines: List<L>,
    val budgets: Set<String>,
    val verified: Boolean,
    val day: Int,
)

private val lineArb: Arb<L> =
    Arb.bind(Arb.long(1L..5_000_00L), Arb.element(categoryNames), Arb.set(Arb.element(tagNames), 0..2)) { a, c, t ->
        L(a, c, t)
    }

private val specArb: Arb<Spec> =
    Arb.bind(
        Arb.list(lineArb, 1..3),
        Arb.set(Arb.element("b-1", "b-2"), 0..2),
        Arb.boolean(),
        Arb.int(1..28),
    ) { lines, budgets, verified, day -> Spec(lines, budgets, verified, day) }

private val budgetsToTry: List<Budget> =
    listOf(
        scoped(),
        scoped(categories = setOf("food")),
        scoped(categories = setOf("veg")),
        scoped(categories = setOf("food", "fuel")),
        scoped(tags = setOf("t1")),
        scoped(categories = setOf("veg"), tags = setOf("t1", "t2")),
        budgetOf(BudgetCounting.Manual, id = "b-1"),
        budgetOf(BudgetCounting.Manual, id = "b-2"),
    )

private fun Spec.toEntry(index: Int): LedgerEntry.Single =
    entry(
        id = "t$index",
        amount = lines.sumOf { it.amount },
        at = Instant.parse("2026-11-%02dT06:00:00Z".format(day)),
        state = if (verified) TxnState.VERIFIED else TxnState.UNVERIFIED,
        budgets = budgets,
        lines = lines,
    )

/** The same rule as the calculator, written line by line over plain names, so the two can disagree. */
private fun expected(
    budget: Budget,
    spec: Spec,
): Long =
    when (val c = budget.counting) {
        BudgetCounting.Manual -> if (budget.meta.id.value in spec.budgets) spec.lines.sumOf { it.amount } else 0L
        is BudgetCounting.Auto ->
            if (c.scope.isOverall) {
                spec.lines.sumOf { it.amount }
            } else {
                val cats =
                    c.scope.categoryIds
                        .map { it.value }
                        .toSet()
                val tags =
                    c.scope.tagIds
                        .map { it.value }
                        .toSet()
                spec.lines
                    .filter { l ->
                        val inCategory = l.category in cats || (l.category == "veg" && "food" in cats)
                        inCategory || l.tags.any { it in tags }
                    }.sumOf { it.amount }
            }
    }

/** Σ counted = spent for every counting mode over random entries (plan IT D2 delta, BD8). */
class BudgetCountingPropertyTest :
    FunSpec({
        test("counted matches an independent per-line rule, and the entries sum to spent, verified plus unverified") {
            checkAll(200, Arb.list(specArb, 0..8)) { specs ->
                val entries = specs.mapIndexed { i, s -> s.toEntry(i) }
                budgetsToTry.forEach { budget ->
                    val counted = BudgetCalculator.count(budget, tree, entries)

                    counted.associate { it.entry.transaction.meta.id.value to it.counted.value } shouldBe
                        specs
                            .mapIndexed { i, s -> "t$i" to expected(budget, s) }
                            .filter { it.second > 0 }
                            .toMap()

                    val progress = BudgetCalculator.progress(budget, period, Paise(1_000_000_00), counted, null)
                    progress.spent.value shouldBe counted.total()
                    (progress.verified + progress.unverified) shouldBe progress.spent
                    progress.verified.value shouldBe
                        counted.filter { it.entry.transaction.state == TxnState.VERIFIED }.total()
                }
            }
        }

        test("the result is the same for any order of the input") {
            checkAll(100, Arb.list(specArb, 0..8), Arb.int()) { specs, seed ->
                val entries = specs.mapIndexed { i, s -> s.toEntry(i) }
                val shuffled = entries.shuffled(java.util.Random(seed.toLong()))
                budgetsToTry.forEach {
                    BudgetCalculator.count(it, tree, shuffled) shouldBe BudgetCalculator.count(it, tree, entries)
                }
            }
        }
    })
