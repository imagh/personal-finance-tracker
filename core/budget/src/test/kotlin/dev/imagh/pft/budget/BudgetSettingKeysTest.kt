package dev.imagh.pft.budget

import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.validation.LedgerLimits
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.ints.shouldBeLessThanOrEqual
import io.kotest.matchers.shouldBe

private const val UUID_A = "0192f3a0-0000-7000-8000-00000000000a"
private const val UUID_B = "0192f3a0-0000-7000-8000-00000000000b"
private const val UUID_C = "0192f3a0-0000-7000-8000-00000000000c"

private fun ids(vararg raw: String) = raw.map(::BudgetId)

private fun uuid(n: Int) = "0192f3a0-0000-7000-8000-%012d".format(n)

/** The pinned-budget list setting (plan BD17): strict parse and format, so a bad stored value is never trusted. */
class BudgetSettingKeysTest :
    FunSpec({
        test("the key is home_budget_ids and at most six budgets can be pinned") {
            BudgetSettingKeys.HOME_BUDGET_IDS shouldBe "home_budget_ids"
            BudgetSettingKeys.MAX_HOME_BUDGETS shouldBe 6
        }

        context("parseHomeIds") {
            test("nothing stored, or an empty value, is no pins") {
                BudgetSettingKeys.parseHomeIds(null) shouldBe emptyList()
                BudgetSettingKeys.parseHomeIds("") shouldBe emptyList()
            }

            test("keeps the stored order, which is the pin order") {
                BudgetSettingKeys.parseHomeIds("$UUID_C,$UUID_A,$UUID_B") shouldBe ids(UUID_C, UUID_A, UUID_B)
            }

            test("drops a repeated id and keeps its first place") {
                BudgetSettingKeys.parseHomeIds("$UUID_A,$UUID_B,$UUID_A,$UUID_B") shouldBe ids(UUID_A, UUID_B)
            }

            test("drops blank entries, however the commas fall") {
                BudgetSettingKeys.parseHomeIds(",$UUID_A,,$UUID_B,") shouldBe ids(UUID_A, UUID_B)
                BudgetSettingKeys.parseHomeIds(" , ,\t") shouldBe emptyList()
            }

            test("drops an entry that is not a plain id: spaces, line breaks, punctuation, non-ASCII, too long") {
                val tooLong = "a".repeat(41)
                val raw = listOf(" $UUID_A", "$UUID_A ", "a b", "a\nb", "a/b", "a;b", "é1", "a$", tooLong, UUID_B)
                BudgetSettingKeys.parseHomeIds(raw.joinToString(",")) shouldBe ids(UUID_B)
            }

            test("accepts the whole id alphabet: letters, digits, hyphen and underscore") {
                BudgetSettingKeys.parseHomeIds("aZ09_-x") shouldBe ids("aZ09_-x")
                BudgetSettingKeys.parseHomeIds("a_b,c-d") shouldBe ids("a_b", "c-d")
            }

            test("accepts an id of exactly 40 characters and refuses one of 41") {
                val edge = "b".repeat(40)
                BudgetSettingKeys.parseHomeIds(edge) shouldBe ids(edge)
                BudgetSettingKeys.parseHomeIds("b".repeat(41)) shouldBe emptyList()
            }

            test("keeps the first six good ids; bad entries before them do not use up places") {
                val good = (1..8).map { uuid(it) }
                val raw = listOf("bad id", good[0], good[1], "", good[2], good[3], good[4], good[5], good[6], good[7])
                BudgetSettingKeys.parseHomeIds(raw.joinToString(",")) shouldBe good.take(6).map(::BudgetId)
            }

            test("a value of any other shape, however long, gives nothing and never throws") {
                BudgetSettingKeys.parseHomeIds("," + "x".repeat(5_000)) shouldBe emptyList()
                BudgetSettingKeys.parseHomeIds("{\"ids\":[1]}") shouldBe emptyList()
            }
        }

        context("formatHomeIds") {
            test("joins with commas in order, and an empty list is the empty text") {
                BudgetSettingKeys.formatHomeIds(ids(UUID_B, UUID_A)) shouldBe "$UUID_B,$UUID_A"
                BudgetSettingKeys.formatHomeIds(emptyList()) shouldBe ""
            }

            test("applies the same rules: no repeats and at most six") {
                val seven = (1..7).map { BudgetId(uuid(it)) }
                BudgetSettingKeys.formatHomeIds(seven) shouldBe seven.take(6).joinToString(",") { it.value }
                BudgetSettingKeys.formatHomeIds(ids(UUID_A, UUID_A, UUID_B)) shouldBe "$UUID_A,$UUID_B"
            }

            test("leaves out an id that parse would refuse, so what is written always reads back") {
                BudgetSettingKeys.formatHomeIds(ids("a b", UUID_A, "x,y")) shouldBe UUID_A
            }

            test("six real ids fit the setting's length limit, with room to spare") {
                val six = (1..6).map { BudgetId(uuid(it)) }
                BudgetSettingKeys.formatHomeIds(six).length shouldBeLessThanOrEqual
                    LedgerLimits.MAX_SETTING_VALUE_LENGTH
                // The longest list the rules allow also fits: six ids of the longest accepted length.
                val longest = (1..6).map { BudgetId("c".repeat(39) + it) }
                BudgetSettingKeys.formatHomeIds(longest).length shouldBeLessThanOrEqual
                    LedgerLimits.MAX_SETTING_VALUE_LENGTH
            }

            test("whatever is formatted parses back to the same ids") {
                val six = (1..6).map { BudgetId(uuid(it)) }
                BudgetSettingKeys.parseHomeIds(BudgetSettingKeys.formatHomeIds(six)) shouldBe six
            }
        }
    })
