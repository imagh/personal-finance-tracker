package dev.imagh.pft.budget

import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.ledger.validation.LedgerLimits
import dev.imagh.pft.money.Paise
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.time.LocalDate

private val SCHEDULE = BudgetSchedule(PeriodType.MONTHLY, LocalDate.of(2026, 11, 1))

private fun scopeOf(
    categories: Int,
    tags: Int,
) = BudgetScope(
    (1..categories).map { CategoryId("c$it") }.toSet(),
    (1..tags).map { TagId("t$it") }.toSet(),
)

private fun draft(
    name: String = "Food",
    limit: Paise = Paise(800_00),
    counting: BudgetCounting = BudgetCounting.Auto(),
    threshold: Int = 8_000,
) = BudgetDraft(name, SCHEDULE, limit, counting, threshold)

/** [BudgetDraft.validated]: the pure rules, before anything is read or written (plan BD5). */
class BudgetDraftTest :
    FunSpec({
        context("name") {
            test("is trimmed") {
                draft(name = "  Food  ").validated().name shouldBe "Food"
            }

            test("blank or whitespace is BlankName") {
                shouldThrow<LedgerError.BlankName> { draft(name = "").validated() }
                shouldThrow<LedgerError.BlankName> { draft(name = "   ").validated() }
            }

            test("101 characters is NameTooLong(100), 100 is fine") {
                draft(name = "a".repeat(LedgerLimits.MAX_NAME_LENGTH)).validated()
                val error = shouldThrow<LedgerError.NameTooLong> { draft(name = "a".repeat(101)).validated() }
                error.max shouldBe 100
            }
        }

        context("limit") {
            test("zero or negative is AmountNotPositive") {
                shouldThrow<LedgerError.AmountNotPositive> { draft(limit = Paise(0)).validated() }
                shouldThrow<LedgerError.AmountNotPositive> { draft(limit = Paise(-1)).validated() }
            }

            test("above the maximum is AmountTooLarge, the maximum itself is fine") {
                draft(limit = LedgerLimits.MAX_AMOUNT).validated()
                shouldThrow<LedgerError.AmountTooLarge> {
                    draft(limit = Paise(LedgerLimits.MAX_AMOUNT.value + 1)).validated()
                }
            }
        }

        context("alert threshold") {
            test("0, negative and 10_001 are InvalidRange; 1 and 10_000 are fine") {
                shouldThrow<LedgerError.InvalidRange> { draft(threshold = 0).validated() }
                shouldThrow<LedgerError.InvalidRange> { draft(threshold = -5).validated() }
                shouldThrow<LedgerError.InvalidRange> { draft(threshold = 10_001).validated() }
                draft(threshold = 1).validated().alertThresholdBps shouldBe 1
                draft(threshold = 10_000).validated().alertThresholdBps shouldBe 10_000
            }
        }

        context("scope") {
            test("51 ids in total (categories and tags together) is InvalidRange; 50 is fine") {
                draft(counting = BudgetCounting.Auto(scopeOf(30, 20))).validated()
                shouldThrow<LedgerError.InvalidRange> {
                    draft(
                        counting = BudgetCounting.Auto(scopeOf(26, 25)),
                    ).validated()
                }
                shouldThrow<LedgerError.InvalidRange> {
                    draft(
                        counting = BudgetCounting.Auto(scopeOf(51, 0)),
                    ).validated()
                }
                shouldThrow<LedgerError.InvalidRange> {
                    draft(
                        counting = BudgetCounting.Auto(scopeOf(0, 51)),
                    ).validated()
                }
            }

            test("a MANUAL draft has nothing to check and is returned unchanged") {
                draft(counting = BudgetCounting.Manual).validated().counting shouldBe BudgetCounting.Manual
            }
        }
    })

private fun edit(
    name: String = "Food",
    limit: Paise = Paise(800_00),
    scope: BudgetScope? = BudgetScope(),
    threshold: Int = 8_000,
) = BudgetEdit(name, limit, scope, threshold)

/** [BudgetEdit.validated]: the same value rules, plus the scope must match the budget's counting mode. */
class BudgetEditTest :
    FunSpec({
        test("the name is trimmed; blank and 101 characters are refused") {
            edit(name = " Food ").validated(CountingMode.AUTO).name shouldBe "Food"
            shouldThrow<LedgerError.BlankName> { edit(name = " ").validated(CountingMode.AUTO) }
            shouldThrow<LedgerError.NameTooLong> { edit(name = "a".repeat(101)).validated(CountingMode.AUTO) }
        }

        test("the limit must be positive and at most the maximum") {
            shouldThrow<LedgerError.AmountNotPositive> { edit(limit = Paise(0)).validated(CountingMode.AUTO) }
            shouldThrow<LedgerError.AmountTooLarge> {
                edit(limit = Paise(LedgerLimits.MAX_AMOUNT.value + 1)).validated(CountingMode.AUTO)
            }
        }

        test("the threshold must be 1 to 10_000") {
            shouldThrow<LedgerError.InvalidRange> { edit(threshold = 0).validated(CountingMode.AUTO) }
            shouldThrow<LedgerError.InvalidRange> { edit(threshold = 10_001).validated(CountingMode.AUTO) }
            edit(threshold = 10_000).validated(CountingMode.AUTO)
        }

        test("51 scope ids is InvalidRange, 50 is fine") {
            edit(scope = scopeOf(25, 25)).validated(CountingMode.AUTO)
            shouldThrow<LedgerError.InvalidRange> { edit(scope = scopeOf(25, 26)).validated(CountingMode.AUTO) }
        }

        test("a scope for a MANUAL budget is InvalidRange, even an empty one") {
            shouldThrow<LedgerError.InvalidRange> { edit(scope = scopeOf(1, 0)).validated(CountingMode.MANUAL) }
            shouldThrow<LedgerError.InvalidRange> { edit(scope = BudgetScope()).validated(CountingMode.MANUAL) }
            edit(scope = null).validated(CountingMode.MANUAL).scope shouldBe null
        }

        test("no scope for an AUTO budget is InvalidRange") {
            shouldThrow<LedgerError.InvalidRange> { edit(scope = null).validated(CountingMode.AUTO) }
        }
    })
