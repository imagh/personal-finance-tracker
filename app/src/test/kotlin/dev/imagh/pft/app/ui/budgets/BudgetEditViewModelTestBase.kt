package dev.imagh.pft.app.ui.budgets

import dev.imagh.pft.app.data.QueryWorld.Companion.ist
import dev.imagh.pft.app.data.audit.RoomAuditLog
import dev.imagh.pft.app.log.SafeLog
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.budget.Budget
import dev.imagh.pft.budget.BudgetCounting
import dev.imagh.pft.budget.BudgetDraft
import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.audit.AuditLog
import dev.imagh.pft.ledger.category.Category
import dev.imagh.pft.ledger.category.CategoryColour
import dev.imagh.pft.ledger.category.CategoryDraft
import dev.imagh.pft.ledger.category.CategoryIcon
import dev.imagh.pft.ledger.category.CategoryKind
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.tag.Tag
import dev.imagh.pft.money.Paise
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.time.Clock
import java.time.LocalDate

/**
 * The shared world of the budget form's ViewModel tests: real in-memory Room through the production wiring
 * ([RoomTestKit]) with an audit log that can be made to fail, "today" fixed at 22 Nov 2026 in Kolkata, and the
 * helpers that seed budgets, categories and tags and open the form. Not a test itself.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
abstract class BudgetEditViewModelTestBase {
    protected val database = TestDatabase.create()
    protected val audit = FailsOnDemand(RoomAuditLog(database.auditDao()))
    protected val kit = RoomTestKit(database, auditLog = audit)
    protected val now = Clock.fixed(ist(2026, 11, 22, 10), RoomTestKit.ZONE)
    protected val today = LocalDate.of(2026, 11, 22)

    @After
    fun closeDatabase() = database.close()

    protected fun <T> blocking(block: suspend () -> T): T = runBlocking { block() }

    /** The real audit log until a test sets [failure]; then every append throws it and Room rolls the write back. */
    protected class FailsOnDemand(
        protected val real: AuditLog,
    ) : AuditLog {
        var failure: Throwable? = null
        var failedAppends = 0
            private set

        override suspend fun append(entry: AuditEntry) {
            failure?.let {
                failedAppends++
                throw it
            }
            real.append(entry)
        }
    }

    protected fun auditRowCount(): Long =
        database.openHelper.readableDatabase.query("SELECT COUNT(*) FROM audit_entry").use { cursor ->
            cursor.moveToFirst()
            cursor.getLong(0)
        }

    protected fun budgetRows(): List<Budget> = blocking { kit.budgetRepository.allLive() }

    protected fun limits(id: BudgetId) =
        blocking { kit.budgetRevisionRepository.forBudget(id) }
            .sortedBy { it.effectiveFrom }
            .map { it.effectiveFrom to it.limitAmount.value }

    protected fun trail(id: BudgetId) = blocking { kit.trailOf("budget", id.value) }.map { it.action }

    protected fun ensureIdentity() {
        blocking { if (kit.identity.currentIdentity() == null) kit.initialise() }
    }

    protected fun category(
        name: String,
        parent: Category? = null,
    ): Category =
        blocking {
            ensureIdentity()
            kit.categories.create(
                parent?.meta?.id,
                CategoryKind.EXPENSE,
                CategoryDraft(name, CategoryColour.OLIVE, CategoryIcon.Symbol("shopping_cart")),
            )
        }

    protected fun tag(name: String): Tag =
        blocking {
            ensureIdentity()
            kit.tags.create(name)
        }

    protected fun create(
        name: String = "Groceries",
        limitRupees: Long = 8_000,
        schedule: BudgetSchedule = BudgetSchedule(PeriodType.MONTHLY, LocalDate.of(2026, 11, 1)),
        counting: BudgetCounting = BudgetCounting.Auto(),
    ): Budget {
        ensureIdentity()
        return blocking { kit.budgets.create(BudgetDraft(name, schedule, Paise(limitRupees * 100), counting)) }
    }

    protected fun newForm(): BudgetEditViewModel {
        ensureIdentity()
        return BudgetEditViewModel(kit.budgets, kit.categories, kit.tags, { now }, null)
            .also { vm -> awaitMain { vm.state.value.loaded } }
    }

    protected fun editForm(
        budget: Budget,
        idOverride: String? = null,
    ): BudgetEditViewModel =
        BudgetEditViewModel(kit.budgets, kit.categories, kit.tags, { now }, idOverride ?: budget.meta.id.value)
            .also { vm -> awaitMain { vm.state.value.loaded } }

    protected fun BudgetEditViewModel.fill(
        name: String = "Groceries",
        limit: String = "8,000",
    ) {
        onChange(BudgetEditChange.Name(name))
        onChange(BudgetEditChange.Limit(limit))
    }

    protected fun BudgetEditViewModel.saveAndWait() {
        submit()
        awaitMain { state.value.saved }
    }

    protected fun appLogs() = ShadowLog.getLogs().filter { it.tag == SafeLog.TAG }.map { it.msg }
}
