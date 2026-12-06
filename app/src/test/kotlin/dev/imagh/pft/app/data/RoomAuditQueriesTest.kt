package dev.imagh.pft.app.data

import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.runSuspending
import dev.imagh.pft.budget.Budget
import dev.imagh.pft.budget.BudgetCounting
import dev.imagh.pft.budget.BudgetDraft
import dev.imagh.pft.budget.BudgetEdit
import dev.imagh.pft.budget.BudgetScope
import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.audit.AuditSource
import dev.imagh.pft.ledger.ids.AuditEntryId
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.money.Paise
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/**
 * `AuditQueries.forBudget` through the real stack (slice D D4e): a budget's own entries and those of all its limit
 * revisions, oldest first with a total order, and nothing from another budget or another kind of record.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RoomAuditQueriesTest {
    private val database = TestDatabase.create()
    private val kit = RoomTestKit(database)

    @After
    fun closeDatabase() = database.close()

    private val anchor = LocalDate.of(2026, 11, 1)

    private suspend fun create(name: String): Budget =
        kit.budgets.create(
            BudgetDraft(name, BudgetSchedule(PeriodType.MONTHLY, anchor), Paise(800_00), BudgetCounting.Auto()),
        )

    private suspend fun editLimit(
        budget: Budget,
        limit: Long,
        today: LocalDate,
    ) = kit.budgets.edit(budget.meta.id, BudgetEdit(budget.name, Paise(limit), BudgetScope(), 8_000), today)

    private suspend fun history(id: String) = kit.auditQueries.forBudget(BudgetId(id))

    /** Appends an empty UPDATE row for [type] and [entityId] with a chosen entry [id] and time [at]. */
    private suspend fun entry(
        id: String,
        type: String,
        entityId: String,
        at: Instant,
    ) {
        val me = kit.identity.requireIdentity()
        kit.auditLog.append(
            AuditEntry(
                AuditEntryId(id),
                type,
                entityId,
                AuditAction.UPDATE,
                emptyMap(),
                me.user.id,
                me.device.id,
                AuditSource.MANUAL,
                at,
            ),
        )
    }

    @Test
    fun `returns the budget's and its revisions' entries, oldest first, and nothing of another budget`() =
        runSuspending {
            kit.initialise()
            val food = create("Food")
            val other = create("Travel")
            kit.clock.advance(Duration.ofMinutes(1))
            // December is a later period: revision 2 is inserted (a CREATE of a second revision row).
            editLimit(food, 900_00, LocalDate.of(2026, 12, 15))
            // Another budget's edit lands between this budget's two edits, so store order and time order differ.
            kit.clock.advance(Duration.ofMinutes(1))
            editLimit(other, 700_00, LocalDate.of(2026, 12, 16))
            kit.clock.advance(Duration.ofMinutes(1))
            // The same period again: revision 2 is updated.
            editLimit(food, 950_00, LocalDate.of(2026, 12, 20))

            val trail = history(food.meta.id.value)

            trail.map { it.entityType to it.action } shouldContainExactlyInAnyOrder
                listOf(
                    "budget" to AuditAction.CREATE,
                    "budget_revision" to AuditAction.CREATE,
                    "budget_revision" to AuditAction.CREATE,
                    "budget_revision" to AuditAction.UPDATE,
                )
            trail.map { it.at } shouldContainExactly trail.map { it.at }.sorted()
            trail.last().let { it.entityType to it.action } shouldBe ("budget_revision" to AuditAction.UPDATE)
            // Every revision entry belongs to this budget: the other budget's revisions are not among them.
            val otherRevisions = kit.budgetRevisionRepository.forBudget(other.meta.id).map { it.meta.id.value }
            trail.none { it.entityId == other.meta.id.value || it.entityId in otherRevisions } shouldBe true
        }

    @Test
    fun `a time tie is broken by the entry id, whatever order the rows were stored in`() =
        runSuspending {
            kit.initialise()
            val food = create("Food")
            val revision =
                kit.budgetRevisionRepository
                    .forBudget(food.meta.id)
                    .single()
                    .meta.id.value
            val at = Instant.parse("2030-01-01T00:00:00Z")
            entry("zz-late-id", "budget", food.meta.id.value, at)
            entry("aa-early-id", "budget_revision", revision, at)
            entry("mm-older-time", "budget", food.meta.id.value, at.minusSeconds(1))

            history(food.meta.id.value).takeLast(3).map { it.id.value } shouldContainExactly
                listOf("mm-older-time", "aa-early-id", "zz-late-id")
        }

    @Test
    fun `a deleted budget keeps its history, its revisions' entries included`() =
        runSuspending {
            kit.initialise()
            val food = create("Food")
            kit.clock.advance(Duration.ofMinutes(1))
            kit.budgets.delete(food.meta.id)

            val trail = history(food.meta.id.value)

            trail.map { it.entityType to it.action } shouldContainExactlyInAnyOrder
                listOf(
                    "budget" to AuditAction.CREATE,
                    "budget_revision" to AuditAction.CREATE,
                    "budget" to AuditAction.DELETE,
                )
        }

    @Test
    fun `an entry about another kind of record that happens to share the id is not returned`() =
        runSuspending {
            kit.initialise()
            val food = create("Food")
            val revision =
                kit.budgetRevisionRepository
                    .forBudget(food.meta.id)
                    .single()
                    .meta.id.value
            val at = Instant.parse("2030-01-01T00:00:00Z")
            entry("x-category", "category", food.meta.id.value, at)
            entry("x-revision-as-budget", "budget_revision", food.meta.id.value, at)
            entry("x-budget-as-revision", "budget", revision, at)
            entry("x-category-as-revision", "category", revision, at)

            history(food.meta.id.value).map { it.id.value }.any { it.startsWith("x-") } shouldBe false
        }

    @Test
    fun `an unknown budget has an empty history`() =
        runSuspending {
            kit.initialise()
            create("Food")

            history("no-such-budget") shouldContainExactly emptyList()
        }
}
