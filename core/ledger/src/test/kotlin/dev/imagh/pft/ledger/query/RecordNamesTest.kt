package dev.imagh.pft.ledger.query

import dev.imagh.pft.ledger.account.AccountDraft
import dev.imagh.pft.ledger.account.AccountType
import dev.imagh.pft.ledger.category.CategoryColour
import dev.imagh.pft.ledger.category.CategoryDraft
import dev.imagh.pft.ledger.category.CategoryKind
import dev.imagh.pft.ledger.fakes.LedgerTestKit
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.money.Paise
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class RecordNamesTest :
    FunSpec({
        suspend fun world(): Pair<LedgerTestKit, RecordNames> {
            val kit = LedgerTestKit()
            kit.initialise()
            return Pair(kit, RecordNames(kit.accountRepository, kit.categoryRepository, kit.tagRepository))
        }

        test("a live record's name resolves") {
            val (kit, names) = world()
            val account = kit.accounts.create(AccountDraft("HDFC", AccountType.BANK, Paise(0)))
            val category =
                kit.categories.create(
                    null,
                    CategoryKind.EXPENSE,
                    CategoryDraft("Groceries", CategoryColour.CORAL),
                )
            val tag = kit.tags.create("Trip")

            names.account(account.meta.id) shouldBe "HDFC"
            names.category(category.meta.id) shouldBe "Groceries"
            names.tag(tag.meta.id) shouldBe "Trip"
        }

        test("an archived record's name still resolves") {
            val (kit, names) = world()
            val tag = kit.tags.create("Trip")
            val account = kit.accounts.create(AccountDraft("HDFC", AccountType.BANK, Paise(0)))
            kit.tags.archive(tag.meta.id)
            kit.accounts.archive(account.meta.id)

            names.tag(tag.meta.id) shouldBe "Trip"
            names.account(account.meta.id) shouldBe "HDFC"
        }

        test("a deleted record's name still resolves, because history names what it once pointed at") {
            val (kit, names) = world()
            val category =
                kit.categories.create(
                    null,
                    CategoryKind.EXPENSE,
                    CategoryDraft("Groceries", CategoryColour.CORAL),
                )
            val tag = kit.tags.create("Trip")
            val account = kit.accounts.create(AccountDraft("HDFC", AccountType.BANK, Paise(0)))
            kit.categories.delete(category.meta.id)
            kit.tags.delete(tag.meta.id)
            kit.accounts.delete(account.meta.id)

            names.category(category.meta.id) shouldBe "Groceries"
            names.tag(tag.meta.id) shouldBe "Trip"
            names.account(account.meta.id) shouldBe "HDFC"
        }

        test("an unknown id has no name, for each kind of record") {
            val (_, names) = world()

            names.account(AccountId("nope")) shouldBe null
            names.category(CategoryId("nope")) shouldBe null
            names.tag(TagId("nope")) shouldBe null
        }
    })
