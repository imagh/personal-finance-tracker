package dev.imagh.pft.budget

import dev.imagh.pft.budget.fakes.InMemoryBudgetRepository
import dev.imagh.pft.budget.fakes.InMemoryBudgetRevisionRepository
import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.budget.scope.BudgetScopeCheck
import dev.imagh.pft.ledger.category.Category
import dev.imagh.pft.ledger.category.CategoryColour
import dev.imagh.pft.ledger.category.CategoryDraft
import dev.imagh.pft.ledger.category.CategoryKind
import dev.imagh.pft.ledger.fakes.LedgerTestKit
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.settings.AppSettingsRepository
import dev.imagh.pft.ledger.settings.SettingsService
import dev.imagh.pft.ledger.tag.Tag
import dev.imagh.pft.money.Paise
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import java.time.LocalDate

/** The wiring every budget service test starts from: the ledger kit's fakes, the budget fakes and shorthand writers. */
internal class BudgetFixture {
    val kit = LedgerTestKit()
    val budgetRepository = InMemoryBudgetRepository(kit.store)
    val revisionRepository = InMemoryBudgetRevisionRepository(kit.store)
    private val scopeCheck = BudgetScopeCheck(kit.categoryRepository, kit.tagRepository)
    val service = serviceWith(budgetRepository, revisionRepository)
    val trail get() = kit.store.auditLog.entries

    /**
     * A service over the same fakes but the given repositories (to inject a failing store) and, optionally, a
     * settings store (to inject a failing one: the pin list is written in the same transaction as a budget change).
     */
    fun serviceWith(
        budgets: BudgetRepository,
        revisions: BudgetRevisionRepository,
        settingsRepository: AppSettingsRepository = kit.settingsRepository,
    ) = BudgetService(
        kit.store,
        kit.writer,
        BudgetStores(budgets, revisions),
        scopeCheck,
        SettingsService(kit.store, settingsRepository, kit.identity, kit.recorder, kit.clock),
        kit.ids,
    )

    fun date(
        year: Int,
        month: Int,
        day: Int,
    ): LocalDate = LocalDate.of(year, month, day)

    /** A monthly schedule anchored on 1 Nov 2026 unless told otherwise. */
    fun monthly(anchor: LocalDate = date(2026, 11, 1)) = BudgetSchedule(PeriodType.MONTHLY, anchor)

    fun draft(
        name: String = "Food",
        schedule: BudgetSchedule = monthly(),
        limit: Long = 800_00,
        counting: BudgetCounting = BudgetCounting.Auto(),
        threshold: Int = BudgetLimits.DEFAULT_ALERT_THRESHOLD_BPS,
    ) = BudgetDraft(name, schedule, Paise(limit), counting, threshold)

    /** An edit that changes nothing about [of] except what is passed (the limit defaults to the 800_00 of `draft`). */
    fun edit(
        of: Budget,
        name: String = of.name,
        limit: Long = 800_00,
        scope: BudgetScope? = of.scope,
        threshold: Int = of.alertThresholdBps,
    ) = BudgetEdit(name, Paise(limit), scope, threshold)

    suspend fun createMonthly(
        name: String = "Food",
        limit: Long = 800_00,
    ): Budget = service.create(draft(name = name, limit = limit))

    /** The stored rows themselves (tombstones included), not the service's view. */
    fun stored() = budgetRepository.all()

    fun storedRevisions() = revisionRepository.all()

    suspend fun category(
        name: String = "Groceries",
        kind: CategoryKind = CategoryKind.EXPENSE,
    ): Category = kit.categories.create(null, kind, CategoryDraft(name, CategoryColour.CORAL))

    suspend fun subCategory(
        parent: Category,
        name: String,
    ): Category = kit.categories.create(parent.meta.id, parent.kind, CategoryDraft(name, CategoryColour.ROSE))

    suspend fun tag(name: String = "Travel"): Tag = kit.tags.create(name)

    /**
     * A budget written straight through the writer with a chosen id, bypassing the service's name rule: the
     * way a second device's budget, or a restore that raced a create, could end up in the table.
     */
    suspend fun raw(
        id: String,
        name: String,
        counting: BudgetCounting = BudgetCounting.Auto(),
        schedule: BudgetSchedule = monthly(),
    ): Budget =
        kit.writer.create(budgetRepository, BudgetId(id)) { meta -> Budget(meta, name, schedule, counting, 8_000) }

    suspend fun archive(budget: Budget) = kit.writer.archive(budgetRepository, budget.meta.id)
}

/**
 * Runs [block], which must be refused with an [E], and checks the refusal changed nothing: no budget
 * or revision row written (tombstones and all) and no audit entry appended. Returns the error.
 */
internal suspend inline fun <reified E : Throwable> BudgetFixture.shouldRefuse(block: () -> Any?): E {
    val budgets = stored()
    val revisions = storedRevisions()
    val trailSize = trail.size
    val error = shouldThrow<E> { block() }
    stored() shouldBe budgets
    storedRevisions() shouldBe revisions
    trail shouldHaveSize trailSize
    return error
}
