package dev.imagh.pft.budget.period

import dev.imagh.pft.ledger.validation.LedgerError
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class BudgetPeriodTest :
    FunSpec({
        test("a closed period contains its first and last day, not the days around it") {
            val p = period(d(2026, 11, 1), d(2026, 11, 30))
            (d(2026, 10, 31) in p) shouldBe false
            (d(2026, 11, 1) in p) shouldBe true
            (d(2026, 11, 30) in p) shouldBe true
            (d(2026, 12, 1) in p) shouldBe false
        }

        test("an open period contains every day from its start on") {
            val p = period(d(2026, 11, 1), null)
            (d(2026, 10, 31) in p) shouldBe false
            (d(2026, 11, 1) in p) shouldBe true
            (d(9999, 12, 31) in p) shouldBe true
        }

        test("days counts both ends, and is null for an open period") {
            period(d(2026, 11, 1), d(2026, 11, 1)).days shouldBe 1
            period(d(2026, 11, 1), d(2026, 11, 30)).days shouldBe 30
            period(d(2028, 2, 1), d(2028, 2, 29)).days shouldBe 29
            period(d(2026, 11, 1), null).days shouldBe null
        }

        test("a period that ends before it starts is refused") {
            shouldThrow<LedgerError.InvalidRange> { period(d(2026, 11, 2), d(2026, 11, 1)) }
        }
    })
