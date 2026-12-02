package dev.imagh.pft.budget

import dev.imagh.pft.budget.period.BudgetPeriod
import dev.imagh.pft.ledger.transaction.TxnState
import dev.imagh.pft.money.Paise
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.arbitrary.choice
import io.kotest.property.arbitrary.constant
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.long
import io.kotest.property.checkAll
import java.math.BigInteger
import java.time.LocalDate

private val november = BudgetPeriod(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30))
private val bps10k = BigInteger.valueOf(10_000)

/** A counted entry of [amount] paise; only the amount and state matter to the arithmetic. */
private fun counted(
    amount: Long,
    state: TxnState = TxnState.VERIFIED,
) = BudgetEntry(entry("t$amount-$state", amount, state = state), Paise(amount))

private fun progress(
    spent: Long,
    limit: Long = 10_000,
    thresholdBps: Int = 8_000,
    today: LocalDate? = null,
) = BudgetCalculator.progress(
    budgetOf(thresholdBps = thresholdBps),
    november,
    Paise(limit),
    if (spent == 0L) emptyList() else listOf(counted(spent)),
    today,
)

private fun referenceUsed(
    spent: Long,
    limit: Long,
): Int =
    BigInteger
        .valueOf(spent)
        .multiply(bps10k)
        .divide(BigInteger.valueOf(limit))
        .min(BigInteger.valueOf(BudgetLimits.MAX_USED_BPS.toLong()))
        .toInt()

private fun referenceThreshold(
    limit: Long,
    bps: Int,
): Long {
    val (q, r) = BigInteger.valueOf(limit).multiply(BigInteger.valueOf(bps.toLong())).divideAndRemainder(bps10k)
    return (if (r.signum() == 0) q else q.add(BigInteger.ONE)).toLong()
}

/** Exact money arithmetic of a budget (plan BD7): spent, split, remaining, threshold, status and the display bps. */
class BudgetArithmeticTest :
    FunSpec({
        context("spent, verified, unverified and remaining") {
            test("spent is the sum of the counted amounts, split by the transaction's state, and they add up") {
                val entries =
                    listOf(
                        counted(300_00, TxnState.VERIFIED),
                        counted(120_00, TxnState.UNVERIFIED),
                        counted(50_00, TxnState.VERIFIED),
                    )

                val p = BudgetCalculator.progress(budgetOf(), november, Paise(800_00), entries, null)

                p.spent shouldBe Paise(470_00)
                p.verified shouldBe Paise(350_00)
                p.unverified shouldBe Paise(120_00)
                p.remaining shouldBe Paise(330_00)
                p.limit shouldBe Paise(800_00)
                p.period shouldBe november
            }

            test("nothing counted is zero spent and the whole limit remaining") {
                val p = progress(spent = 0)

                p.spent shouldBe Paise.ZERO
                p.remaining shouldBe Paise(10_000)
                p.status shouldBe BudgetStatus.UNDER
                p.usedBps shouldBe 0
            }

            test("remaining can be negative: over by the difference") {
                progress(spent = 12_500, limit = 10_000).remaining shouldBe Paise(-2_500)
            }

            test("a non-positive limit is refused: a revision can never be zero, so stored data is damaged") {
                shouldThrow<IllegalStateException> {
                    BudgetCalculator.progress(budgetOf(), november, Paise.ZERO, emptyList(), null)
                }
                shouldThrow<IllegalStateException> {
                    BudgetCalculator.progress(budgetOf(), november, Paise(-1), emptyList(), null)
                }
            }
        }

        context("status compares paise at each boundary") {
            // limit 10,000 paise at 80%: the threshold amount is 8,000 paise.
            test("one paisa under the threshold amount is UNDER") {
                progress(spent = 7_999).status shouldBe BudgetStatus.UNDER
            }

            test("exactly at the threshold amount is AT_THRESHOLD") {
                progress(spent = 8_000).status shouldBe BudgetStatus.AT_THRESHOLD
            }

            test("between the threshold and the limit is AT_THRESHOLD") {
                progress(spent = 9_999).status shouldBe BudgetStatus.AT_THRESHOLD
            }

            test("exactly at the limit is AT_THRESHOLD, not OVER") {
                progress(spent = 10_000).status shouldBe BudgetStatus.AT_THRESHOLD
            }

            test("one paisa over the limit is OVER") {
                progress(spent = 10_001).status shouldBe BudgetStatus.OVER
            }

            test("a 100% threshold has no AT_THRESHOLD band below the limit: 9,999 is UNDER, 10,000 is AT_THRESHOLD") {
                progress(spent = 9_999, thresholdBps = 10_000).status shouldBe BudgetStatus.UNDER
                progress(spent = 10_000, thresholdBps = 10_000).status shouldBe BudgetStatus.AT_THRESHOLD
            }

            test("the status follows paise, not the rounded percentage: 79.99% used can still be UNDER") {
                // limit 10,001 at 80% is 8,000.8, so 8,001 paise: 8,000 spent reads 7,999 bps and is below it.
                val p = progress(spent = 8_000, limit = 10_001)

                p.usedBps shouldBe 7_999
                p.thresholdAmount shouldBe Paise(8_001)
                p.status shouldBe BudgetStatus.UNDER
            }
        }

        context("the threshold amount") {
            test("rounds up: limit Rs 0.99 at 80% is 80 paise, not 79") {
                BudgetCalculator.thresholdAmount(Paise(99), 8_000) shouldBe Paise(80)
            }

            test("an exact share is not rounded up") {
                BudgetCalculator.thresholdAmount(Paise(10_000), 8_000) shouldBe Paise(8_000)
            }

            test("the smallest share of the smallest limit is one paisa") {
                BudgetCalculator.thresholdAmount(Paise(1), 1) shouldBe Paise(1)
            }

            test("the largest limit at 100% is the limit, with no overflow") {
                BudgetCalculator.thresholdAmount(Paise.MAX_AMOUNT, 10_000) shouldBe Paise.MAX_AMOUNT
            }

            test("matches a BigInteger ceiling for any limit up to the maximum and any threshold") {
                checkAll(300, Arb.long(1L..Paise.MAX_AMOUNT.value), Arb.int(1..10_000)) { limit, bps ->
                    BudgetCalculator.thresholdAmount(Paise(limit), bps).value shouldBe referenceThreshold(limit, bps)
                }
            }
        }

        context("usedBps") {
            test("floors: 2 of 3 is 6,666 bps, not 6,667") {
                BudgetCalculator.usedBps(Paise(2), Paise(3)) shouldBe 6_666
            }

            test("zero spent is zero, the limit is 10,000 and double the limit is 20,000") {
                BudgetCalculator.usedBps(Paise.ZERO, Paise(500)) shouldBe 0
                BudgetCalculator.usedBps(Paise(500), Paise(500)) shouldBe 10_000
                BudgetCalculator.usedBps(Paise(1_000), Paise(500)) shouldBe 20_000
            }

            test("caps at 100,000 from ten times the limit on: the capped branch, not a multiplication") {
                BudgetCalculator.usedBps(Paise(9_999), Paise(1_000)) shouldBe 99_990
                BudgetCalculator.usedBps(Paise(10_000), Paise(1_000)) shouldBe BudgetLimits.MAX_USED_BPS
                BudgetCalculator.usedBps(Paise(10_001), Paise(1_000)) shouldBe BudgetLimits.MAX_USED_BPS
            }

            test("does not overflow when spent is as large as a Long can be") {
                BudgetCalculator.usedBps(Paise(Long.MAX_VALUE), Paise(1)) shouldBe BudgetLimits.MAX_USED_BPS
                BudgetCalculator.usedBps(Paise(Long.MAX_VALUE), Paise.MAX_AMOUNT) shouldBe BudgetLimits.MAX_USED_BPS
            }

            test("matches a BigInteger reference for MAX_AMOUNT-sized limits and spends, floor and cap alike") {
                val limits = Arb.choice(Arb.long(1L..Paise.MAX_AMOUNT.value), Arb.constant(Paise.MAX_AMOUNT.value))
                val spends =
                    Arb.choice(
                        Arb.long(0L..Paise.MAX_AMOUNT.value),
                        Arb.long(0L..Long.MAX_VALUE),
                        Arb.constant(Paise.MAX_AMOUNT.value),
                    )
                checkAll(500, limits, spends) { limit, spent ->
                    BudgetCalculator.usedBps(Paise(spent), Paise(limit)) shouldBe referenceUsed(spent, limit)
                }
            }

            test("matches the reference around the cap: ten times the limit, one under and one over") {
                checkAll(200, Arb.long(1L..Paise.MAX_AMOUNT.value)) { limit ->
                    listOf(10 * limit - 1, 10 * limit, 10 * limit + 1).forEach {
                        BudgetCalculator.usedBps(Paise(it), Paise(limit)) shouldBe referenceUsed(it, limit)
                    }
                }
            }
        }

        test("progress carries usedBps and the threshold amount of its limit") {
            val p = progress(spent = 8_000, limit = 10_000)

            p.usedBps shouldBe 8_000
            p.thresholdAmount shouldBe Paise(8_000)
        }

        test("progress carries the daily pace only for a period that holds today") {
            progress(spent = 1_000, limit = 10_000, today = LocalDate.of(2026, 11, 21)).dailyPace shouldBe Paise(900)
            progress(spent = 1_000, limit = 10_000, today = null).dailyPace shouldBe null
            progress(spent = 1_000, limit = 10_000, today = LocalDate.of(2026, 12, 1)).dailyPace shouldBe null
        }
    })
