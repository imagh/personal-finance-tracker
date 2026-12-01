package dev.imagh.pft.budget.period

import dev.imagh.pft.ledger.validation.LedgerError
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class BudgetScheduleTest :
    FunSpec({
        val anchor = d(2026, 4, 1)
        val repeating = listOf(PeriodType.WEEKLY, PeriodType.MONTHLY, PeriodType.YEARLY)

        test("each repeating type and NONE is valid without an end date") {
            (repeating + PeriodType.NONE).forEach { type ->
                BudgetSchedule(type, anchor).customEnd shouldBe null
            }
        }

        test("CUSTOM with an end on or after the anchor is valid") {
            BudgetSchedule(PeriodType.CUSTOM, anchor, d(2026, 4, 1)).customEnd shouldBe d(2026, 4, 1)
            BudgetSchedule(PeriodType.CUSTOM, anchor, d(2027, 3, 31)).customEnd shouldBe d(2027, 3, 31)
        }

        test("CUSTOM without an end date is refused") {
            shouldThrow<LedgerError.InvalidRange> { BudgetSchedule(PeriodType.CUSTOM, anchor) }
        }

        test("an end date on any other type is refused, NONE included") {
            (repeating + PeriodType.NONE).forEach { type ->
                shouldThrow<LedgerError.InvalidRange> { BudgetSchedule(type, anchor, d(2027, 3, 31)) }
            }
        }

        test("a custom end before the anchor is refused") {
            shouldThrow<LedgerError.InvalidRange> { BudgetSchedule(PeriodType.CUSTOM, anchor, d(2026, 3, 31)) }
        }

        test("an anchor outside years 1 to 9999 is refused for every type") {
            PeriodType.entries.forEach { type ->
                val end = if (type == PeriodType.CUSTOM) d(9999, 12, 31) else null
                shouldThrow<LedgerError.InvalidRange> { BudgetSchedule(type, d(0, 12, 31), end) }
                shouldThrow<LedgerError.InvalidRange> { BudgetSchedule(type, d(10000, 1, 1), end?.plusYears(1)) }
            }
        }

        test("a custom end outside years 1 to 9999 is refused") {
            shouldThrow<LedgerError.InvalidRange> {
                BudgetSchedule(PeriodType.CUSTOM, d(9999, 1, 1), d(10000, 1, 1))
            }
        }

        test("the first and last representable days are valid") {
            BudgetSchedule(PeriodType.NONE, d(1, 1, 1)).anchor shouldBe d(1, 1, 1)
            BudgetSchedule(PeriodType.CUSTOM, d(1, 1, 1), d(9999, 12, 31)).customEnd shouldBe d(9999, 12, 31)
        }

        test("copy is checked too") {
            val valid = BudgetSchedule(PeriodType.MONTHLY, anchor)
            shouldThrow<LedgerError.InvalidRange> { valid.copy(customEnd = d(2027, 1, 1)) }
        }

        test("only the repeating types repeat") {
            PeriodType.entries.filter { it.repeats } shouldBe repeating
        }
    })
