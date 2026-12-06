package dev.imagh.pft.budget

import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.matchers.shouldHaveAudited
import dev.imagh.pft.ledger.validation.LedgerError
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe

private const val KEY = BudgetSettingKeys.HOME_BUDGET_IDS

private fun List<AuditEntry>.settingRows() = filter { it.entityType == "app_setting" && it.entityId == KEY }

private suspend fun BudgetFixture.pinned(): List<BudgetId> = BudgetSettingKeys.parseHomeIds(kit.settings.get(KEY))

private suspend fun BudgetFixture.storedPins(): String? = kit.settings.get(KEY)

/** Pinning budgets to Home (plan BD17, Q12): the audited `home_budget_ids` setting, set through the service. */
class BudgetServiceHomePinsTest :
    FunSpec({
        context("setShownOnHome") {
            test("a pin is appended to the end of the list, in the order the owner pinned") {
                val f = BudgetFixture()
                f.kit.initialise()
                val a = f.createMonthly("A")
                val b = f.createMonthly("B")
                val c = f.createMonthly("C")

                f.service.setShownOnHome(b.meta.id, true)
                f.service.setShownOnHome(c.meta.id, true)
                f.service.setShownOnHome(a.meta.id, true)

                f.pinned() shouldBe listOf(b.meta.id, c.meta.id, a.meta.id)
            }

            test("removing a pin removes only that budget and keeps the others in order") {
                val f = BudgetFixture()
                f.kit.initialise()
                val budgets = listOf("A", "B", "C", "D").map { f.createMonthly(it) }
                budgets.forEach { f.service.setShownOnHome(it.meta.id, true) }

                f.service.setShownOnHome(budgets[1].meta.id, false)

                f.pinned() shouldBe listOf(budgets[0], budgets[2], budgets[3]).map { it.meta.id }
            }

            test("each change writes one audited app_setting row: a CREATE first, then UPDATEs, attributed") {
                val f = BudgetFixture()
                val me = f.kit.initialise()
                val a = f.createMonthly("A")
                val b = f.createMonthly("B")

                f.service.setShownOnHome(a.meta.id, true)
                f.trail.settingRows().map { it.action } shouldBe listOf(AuditAction.CREATE)
                f.service.setShownOnHome(b.meta.id, true)
                f.service.setShownOnHome(a.meta.id, false)

                f.trail.settingRows().map { it.action } shouldBe
                    listOf(AuditAction.CREATE, AuditAction.UPDATE, AuditAction.UPDATE)
                f.trail.shouldHaveAudited("app_setting", KEY, AuditAction.UPDATE, userId = me.user.id)
                f.storedPins() shouldBe b.meta.id.value
            }

            test("pinning a pinned budget, or unpinning one that is not pinned, changes and audits nothing") {
                val f = BudgetFixture()
                f.kit.initialise()
                val a = f.createMonthly("A")
                val b = f.createMonthly("B")
                f.service.setShownOnHome(a.meta.id, true)
                val rows = f.trail.settingRows().size
                val stored = f.storedPins()

                f.service.setShownOnHome(a.meta.id, true)
                f.service.setShownOnHome(b.meta.id, false)

                f.trail.settingRows() shouldHaveSize rows
                f.storedPins() shouldBe stored
            }

            test("a stored value with junk is cleaned by the next real change, never by a no-op") {
                val f = BudgetFixture()
                f.kit.initialise()
                val a = f.createMonthly("A")
                val b = f.createMonthly("B")
                f.kit.settings.set(KEY, "bad id,${a.meta.id.value},${a.meta.id.value}")
                val rows = f.trail.settingRows().size

                f.service.setShownOnHome(a.meta.id, true)
                f.trail.settingRows() shouldHaveSize rows
                f.service.setShownOnHome(b.meta.id, true)

                f.storedPins() shouldBe "${a.meta.id.value},${b.meta.id.value}"
            }

            test("a seventh pin is refused with InvalidRange and writes nothing") {
                val f = BudgetFixture()
                f.kit.initialise()
                val six = (1..6).map { f.createMonthly("Budget $it") }
                six.forEach { f.service.setShownOnHome(it.meta.id, true) }
                val seventh = f.createMonthly("Budget 7")
                val stored = f.storedPins()
                val trailSize = f.trail.size

                shouldThrow<LedgerError.InvalidRange> { f.service.setShownOnHome(seventh.meta.id, true) }

                f.storedPins() shouldBe stored
                f.trail shouldHaveSize trailSize
            }

            test("with six pinned, pinning one of them again is still a no-op, and a freed place can be used") {
                val f = BudgetFixture()
                f.kit.initialise()
                val six = (1..6).map { f.createMonthly("Budget $it") }
                six.forEach { f.service.setShownOnHome(it.meta.id, true) }
                val seventh = f.createMonthly("Budget 7")

                f.service.setShownOnHome(six[2].meta.id, true)
                f.service.setShownOnHome(six[2].meta.id, false)
                f.service.setShownOnHome(seventh.meta.id, true)

                f.pinned() shouldBe (six.filterIndexed { i, _ -> i != 2 } + seventh).map { it.meta.id }
            }

            test(
                "an unknown budget is NotFound, a deleted one Deleted and an archived one Archived; nothing is written",
            ) {
                val f = BudgetFixture()
                f.kit.initialise()
                val deleted = f.createMonthly("Deleted")
                f.service.delete(deleted.meta.id)
                val archived = f.createMonthly("Archived")
                f.service.archive(archived.meta.id)

                f.shouldRefuse<LedgerError.NotFound> { f.service.setShownOnHome(BudgetId("nope"), true) }.what shouldBe
                    "budget"
                f.shouldRefuse<LedgerError.Deleted> { f.service.setShownOnHome(deleted.meta.id, true) }
                f.shouldRefuse<LedgerError.Archived> { f.service.setShownOnHome(archived.meta.id, true) }.what shouldBe
                    "budget"
                f.storedPins() shouldBe null
                f.trail.settingRows() shouldBe emptyList()
            }

            test("an id that no longer names a budget can still be unpinned, so a stale pin can be cleaned") {
                val f = BudgetFixture()
                f.kit.initialise()
                val a = f.createMonthly("A")
                f.kit.settings.set(KEY, "ghost,${a.meta.id.value}")

                f.service.setShownOnHome(BudgetId("ghost"), false)

                f.pinned() shouldBe listOf(a.meta.id)
            }
        }

        context("archive and delete drop the pin") {
            test("archive removes the budget from the list and leaves the other pins in order") {
                val f = BudgetFixture()
                f.kit.initialise()
                val (a, b, c) = listOf("A", "B", "C").map { f.createMonthly(it) }
                listOf(a, b, c).forEach { f.service.setShownOnHome(it.meta.id, true) }

                f.service.archive(b.meta.id)

                f.pinned() shouldBe listOf(a.meta.id, c.meta.id)
                f.trail
                    .settingRows()
                    .last()
                    .action shouldBe AuditAction.UPDATE
            }

            test("delete removes the budget from the list and leaves the other pins in order") {
                val f = BudgetFixture()
                f.kit.initialise()
                val (a, b, c) = listOf("A", "B", "C").map { f.createMonthly(it) }
                listOf(a, b, c).forEach { f.service.setShownOnHome(it.meta.id, true) }

                f.service.delete(a.meta.id)

                f.pinned() shouldBe listOf(b.meta.id, c.meta.id)
            }

            test("restore and unarchive do not pin the budget again") {
                val f = BudgetFixture()
                f.kit.initialise()
                val a = f.createMonthly("A")
                val b = f.createMonthly("B")
                f.service.setShownOnHome(a.meta.id, true)
                f.service.setShownOnHome(b.meta.id, true)
                f.service.archive(a.meta.id)
                f.service.delete(b.meta.id)

                f.service.unarchive(a.meta.id)
                f.service.restore(b.meta.id)

                f.pinned() shouldBe emptyList()
            }

            test("archiving or deleting a budget that is not pinned writes no setting") {
                val f = BudgetFixture()
                f.kit.initialise()
                val a = f.createMonthly("A")
                val b = f.createMonthly("B")
                val other = f.createMonthly("Other")
                // Junk in the stored text would be cleaned by any write, so a stray write would show.
                f.kit.settings.set(KEY, "junk id,${other.meta.id.value}")
                val rows = f.trail.settingRows().size

                f.service.archive(a.meta.id)
                f.service.delete(b.meta.id)

                f.trail.settingRows() shouldHaveSize rows
                f.storedPins() shouldBe "junk id,${other.meta.id.value}"
            }

            test("a pin that cannot be written undoes the archive: nothing changes") {
                val f = BudgetFixture()
                f.kit.initialise()
                val a = f.createMonthly("A")
                f.service.setShownOnHome(a.meta.id, true)
                val failing =
                    f.serviceWith(
                        f.budgetRepository,
                        f.revisionRepository,
                        FailingSettings(f.kit.settingsRepository),
                    )
                val stored = f.stored()
                val trailSize = f.trail.size

                shouldThrow<IllegalStateException> { failing.archive(a.meta.id) }

                f.stored() shouldBe stored
                f.trail shouldHaveSize trailSize
                f.pinned() shouldBe listOf(a.meta.id)
            }

            test("a pin that cannot be written undoes the delete: nothing changes") {
                val f = BudgetFixture()
                f.kit.initialise()
                val a = f.createMonthly("A")
                f.service.setShownOnHome(a.meta.id, true)
                val failing =
                    f.serviceWith(
                        f.budgetRepository,
                        f.revisionRepository,
                        FailingSettings(f.kit.settingsRepository),
                    )
                val stored = f.stored()
                val trailSize = f.trail.size

                shouldThrow<IllegalStateException> { failing.delete(a.meta.id) }

                f.stored() shouldBe stored
                f.trail shouldHaveSize trailSize
            }
        }
    })
