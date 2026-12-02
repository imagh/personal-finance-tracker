package dev.imagh.pft.app.data

import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.runSuspending
import dev.imagh.pft.budget.BudgetCounting
import dev.imagh.pft.budget.BudgetDraft
import dev.imagh.pft.budget.BudgetEdit
import dev.imagh.pft.budget.BudgetScope
import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.money.Paise
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * Budgets through the real stack (plan BD4, BD6): `BudgetService` over the Room repositories,
 * `AuditedWriter`, the real audit log and in-memory SQLite. Create, the limit-revision upsert, archive,
 * delete and restore each round-trip and are audited; `assignable(date)` reads the stored rows. The
 * progress and counting cases land in D2c (after D3b), so they are not here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RoomBudgetLifecycleTest {
    private val database = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val budgets get() = kit.budgets

    @After
    fun closeDatabase() = database.close()

    private val anchor = LocalDate.of(2026, 11, 1)

    private fun draft(
        name: String = "Food",
        schedule: BudgetSchedule = BudgetSchedule(PeriodType.MONTHLY, anchor),
        limit: Long = 800_00,
        counting: BudgetCounting = BudgetCounting.Auto(),
    ) = BudgetDraft(name, schedule, Paise(limit), counting)

    private suspend fun trail(id: BudgetId) = kit.trailOf("budget", id.value)

    @Test
    fun `create stores the budget and revision 1, each audited as a CREATE`() =
        runSuspending {
            val who = kit.initialise()

            val created = budgets.create(draft())

            kit.budgetRepository.get(created.meta.id) shouldBe created
            val revisions = kit.budgetRevisionRepository.forBudget(created.meta.id)
            revisions shouldHaveSize 1
            revisions.single().effectiveFrom shouldBe anchor
            revisions.single().limitAmount shouldBe Paise(800_00)
            trail(created.meta.id).single().let {
                it.action shouldBe AuditAction.CREATE
                it.userId shouldBe who.user.id
            }
            kit
                .trailOf(
                    "budget_revision",
                    revisions
                        .single()
                        .meta.id.value,
                ).single()
                .action shouldBe AuditAction.CREATE
        }

    @Test
    fun `editing the limit inserts a revision for a later period and updates it within that period`() =
        runSuspending {
            kit.initialise()
            val created = budgets.create(draft(limit = 800_00))

            suspend fun editLimit(
                limit: Long,
                today: LocalDate,
            ) = BudgetEdit("Food", Paise(limit), BudgetScope(), 8_000).let { budgets.edit(created.meta.id, it, today) }

            // December is a later period than the November anchor, so a changed limit inserts revision 2.
            editLimit(900_00, LocalDate.of(2026, 12, 15))
            kit.budgetRevisionRepository.forBudget(created.meta.id) shouldHaveSize 2

            // A second edit in the same December period updates that same revision, not a third row.
            editLimit(1_000_00, LocalDate.of(2026, 12, 20))
            val revisions = kit.budgetRevisionRepository.forBudget(created.meta.id)
            revisions shouldHaveSize 2
            revisions.first { it.effectiveFrom == LocalDate.of(2026, 12, 1) }.limitAmount shouldBe Paise(1_000_00)
            // The November revision keeps its original limit (B-4: a past period is never rewritten).
            revisions.first { it.effectiveFrom == anchor }.limitAmount shouldBe Paise(800_00)
        }

    @Test
    fun `archive, delete and restore each round-trip and are audited`() =
        runSuspending {
            kit.initialise()
            val created = budgets.create(draft())

            budgets.archive(created.meta.id)
            kit.budgetRepository
                .get(created.meta.id)!!
                .meta.isArchived shouldBe true

            budgets.delete(created.meta.id)
            kit.budgetRepository.getLive(created.meta.id) shouldBe null
            kit.budgetRepository
                .get(created.meta.id)!!
                .meta.isDeleted shouldBe true

            budgets.restore(created.meta.id)
            kit.budgetRepository
                .getLive(created.meta.id)!!
                .meta.isArchived shouldBe true

            trail(created.meta.id).map { it.action } shouldBe
                listOf(AuditAction.CREATE, AuditAction.ARCHIVE, AuditAction.DELETE, AuditAction.RESTORE)
        }

    @Test
    fun `assignable returns the active MANUAL budgets whose period contains the date`() =
        runSuspending {
            kit.initialise()
            val manual = budgets.create(draft("Trip", counting = BudgetCounting.Manual))
            budgets.create(draft("Auto", counting = BudgetCounting.Auto()))
            val archived = budgets.create(draft("Old trip", counting = BudgetCounting.Manual))
            budgets.archive(archived.meta.id)

            // Inside the November period: only the active MANUAL budget is offered.
            budgets.assignable(LocalDate.of(2026, 11, 15)).map { it.meta.id } shouldBe listOf(manual.meta.id)
            // Before the anchor: no budget has a period that contains the date.
            budgets.assignable(LocalDate.of(2026, 10, 1)).shouldHaveSize(0)
        }
}
