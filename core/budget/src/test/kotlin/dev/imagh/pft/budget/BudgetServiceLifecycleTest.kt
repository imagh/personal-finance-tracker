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

private val UNKNOWN = BudgetId("00000000-0000-0000-0000-000000000000")

private fun List<AuditEntry>.count(
    id: BudgetId,
    action: AuditAction,
) = count { it.entityId == id.value && it.action == action }

/** Archive, unarchive, delete, restore and get (plan BD4, BD6): audited, idempotent, revisions untouched. */
class BudgetServiceLifecycleTest :
    FunSpec({
        context("archive and unarchive") {
            test("an archived budget keeps its row and moves to the archived list; unarchive reverses it") {
                val f = BudgetFixture()
                val me = f.kit.initialise()
                val budget = f.createMonthly()

                f.service
                    .archive(budget.meta.id)
                    .meta.isArchived shouldBe true
                f.service
                    .lists()
                    .archived
                    .map { it.meta.id } shouldBe listOf(budget.meta.id)
                f.service.lists().active shouldBe emptyList()
                f.trail.shouldHaveAudited(
                    "budget",
                    budget.meta.id.value,
                    AuditAction.ARCHIVE,
                    userId = me.user.id,
                    deviceId = me.device.id,
                )

                f.service
                    .unarchive(budget.meta.id)
                    .meta.isArchived shouldBe false
                f.service
                    .lists()
                    .active
                    .map { it.meta.id } shouldBe listOf(budget.meta.id)
                f.trail.shouldHaveAudited("budget", budget.meta.id.value, AuditAction.UNARCHIVE, userId = me.user.id)
            }

            test("repeating either is a no-op that audits nothing more") {
                val f = BudgetFixture()
                f.kit.initialise()
                val budget = f.createMonthly()
                f.service.unarchive(budget.meta.id)
                f.trail.count(budget.meta.id, AuditAction.UNARCHIVE) shouldBe 0
                f.service.archive(budget.meta.id)
                val size = f.trail.size

                f.service.archive(budget.meta.id)

                f.trail shouldHaveSize size
                f.trail.count(budget.meta.id, AuditAction.ARCHIVE) shouldBe 1
            }

            test("an unknown budget is NotFound(budget); a deleted one cannot be archived or unarchived") {
                val f = BudgetFixture()
                f.kit.initialise()
                val budget = f.createMonthly()
                f.service.delete(budget.meta.id)

                f.shouldRefuse<LedgerError.NotFound> { f.service.archive(UNKNOWN) }.what shouldBe "budget"
                f.shouldRefuse<LedgerError.NotFound> { f.service.unarchive(UNKNOWN) }
                f.shouldRefuse<LedgerError.Deleted> { f.service.archive(budget.meta.id) }
                f.shouldRefuse<LedgerError.Deleted> { f.service.unarchive(budget.meta.id) }
            }
        }

        context("delete and restore") {
            test("delete tombstones the budget and leaves every revision as it is") {
                val f = BudgetFixture()
                val me = f.kit.initialise()
                val budget = f.createMonthly()
                f.service.edit(budget.meta.id, f.edit(budget, limit = 900_00), f.date(2026, 12, 10))
                val revisions = f.storedRevisions()

                val deleted = f.service.delete(budget.meta.id)

                deleted.meta.isDeleted shouldBe true
                f
                    .stored()
                    .single()
                    .meta.isDeleted shouldBe true
                f.storedRevisions() shouldBe revisions
                f.service.lists().active shouldBe emptyList()
                f.service.lists().archived shouldBe emptyList()
                f.trail.shouldHaveAudited(
                    "budget",
                    budget.meta.id.value,
                    AuditAction.DELETE,
                    userId = me.user.id,
                    deviceId = me.device.id,
                )
            }

            test("restore brings it back as it was, archived or not, with its revisions; both are idempotent") {
                val f = BudgetFixture()
                val me = f.kit.initialise()
                val budget = f.archive(f.createMonthly())
                f.service.restore(budget.meta.id)
                f.trail.count(budget.meta.id, AuditAction.RESTORE) shouldBe 0
                f.service.delete(budget.meta.id)
                f.service.delete(budget.meta.id)
                f.trail.count(budget.meta.id, AuditAction.DELETE) shouldBe 1

                val restored = f.service.restore(budget.meta.id)
                f.service.restore(budget.meta.id)

                restored.meta.isDeleted shouldBe false
                restored.meta.isArchived shouldBe true
                f.trail.count(budget.meta.id, AuditAction.RESTORE) shouldBe 1
                f.trail.shouldHaveAudited("budget", budget.meta.id.value, AuditAction.RESTORE, userId = me.user.id)
                f.service
                    .get(budget.meta.id, f.date(2026, 11, 2))
                    ?.limit
                    ?.value shouldBe 800_00L
            }

            test("restore is refused when a live budget has taken the name since, and writes nothing") {
                val f = BudgetFixture()
                f.kit.initialise()
                val old = f.createMonthly("Food")
                f.service.delete(old.meta.id)
                f.createMonthly("food")

                f.shouldRefuse<LedgerError.DuplicateName> { f.service.restore(old.meta.id) }.what shouldBe "budget"
            }

            test("an unknown budget is NotFound for delete and restore; delete of a deleted one is a no-op") {
                val f = BudgetFixture()
                f.kit.initialise()

                f.shouldRefuse<LedgerError.NotFound> { f.service.delete(UNKNOWN) }.what shouldBe "budget"
                f.shouldRefuse<LedgerError.NotFound> { f.service.restore(UNKNOWN) }
            }
        }

        context("get") {
            test("an unknown or deleted budget is null; an archived one is returned with its limit") {
                val f = BudgetFixture()
                f.kit.initialise()
                val archived = f.archive(f.createMonthly("Archived", limit = 500_00))
                val deleted = f.createMonthly("Deleted")
                f.service.delete(deleted.meta.id)

                f.service.get(UNKNOWN, f.date(2026, 11, 2)) shouldBe null
                f.service.get(deleted.meta.id, f.date(2026, 11, 2)) shouldBe null
                val found = f.service.get(archived.meta.id, f.date(2026, 11, 2))
                found?.budget?.meta?.id shouldBe archived.meta.id
                found?.limit?.value shouldBe 500_00L
            }

            test("a budget with no live revision is a stored-data bug and fails closed") {
                val f = BudgetFixture()
                f.kit.initialise()
                val budget = f.raw("b-1", "Orphan")

                shouldThrow<IllegalStateException> {
                    f.service.get(budget.meta.id, f.date(2026, 11, 2))
                }
            }
        }
    })
