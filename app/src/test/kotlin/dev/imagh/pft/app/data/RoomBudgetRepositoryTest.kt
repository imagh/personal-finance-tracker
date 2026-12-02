package dev.imagh.pft.app.data

import android.database.sqlite.SQLiteConstraintException
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.runSuspending
import dev.imagh.pft.budget.Budget
import dev.imagh.pft.budget.BudgetCounting
import dev.imagh.pft.budget.BudgetScope
import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.category.CategoryColour
import dev.imagh.pft.ledger.category.CategoryDraft
import dev.imagh.pft.ledger.category.CategoryKind
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.TagId
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * [RoomBudgetRepository] through the real stack: a budget and its scope join rows round-trip, every
 * period type round-trips, and a scope edit writes the budget row and its join rows in **one** Room
 * transaction, so a bad scope reference rolls the whole update back (plan §4, BD5, digest "all or
 * nothing"). The repository is driven directly, outside any service transaction, to prove it nests its
 * own. No test relies on the order Room returns rows in.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RoomBudgetRepositoryTest {
    private val database = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val repo get() = kit.budgetRepository

    @After
    fun closeDatabase() = database.close()

    private suspend fun category(name: String): CategoryId =
        kit.categories
            .create(null, CategoryKind.EXPENSE, CategoryDraft(name, CategoryColour.CORAL, null))
            .meta.id

    private suspend fun tag(name: String): TagId =
        kit.tags
            .create(name)
            .meta.id

    private suspend fun insert(
        name: String,
        schedule: BudgetSchedule = BudgetSchedule(PeriodType.MONTHLY, LocalDate.of(2026, 11, 1)),
        counting: BudgetCounting = BudgetCounting.Auto(),
    ): Budget =
        kit.writer.create(repo, BudgetId(kit.ids.next())) { meta ->
            Budget(meta, name, schedule, counting, 8_000)
        }

    private suspend fun storedCount(table: String): Int =
        database.openHelper.writableDatabase.query("SELECT COUNT(*) FROM $table").use {
            it.moveToFirst()
            it.getInt(0)
        }

    @Test
    fun `an overall, a selected and a manual budget each round-trip through the repository`() =
        runSuspending {
            kit.initialise()
            val cat = category("Food")
            val tg = tag("Work")

            val overall = insert("Overall", counting = BudgetCounting.Auto())
            val selected = insert("Selected", counting = BudgetCounting.Auto(BudgetScope(setOf(cat), setOf(tg))))
            val manual = insert("Manual", counting = BudgetCounting.Manual)

            repo.get(overall.meta.id) shouldBe overall
            repo.get(selected.meta.id) shouldBe selected
            repo.get(manual.meta.id) shouldBe manual
            // The scope lives in the join tables: one category row and one tag row, for the selected budget only.
            storedCount("budget_category") shouldBe 1
            storedCount("budget_tag") shouldBe 1
            repo.allLive().toSet() shouldBe setOf(overall, selected, manual)
        }

    @Test
    fun `every period type round-trips with its scope join rows, yearly and none included`() =
        runSuspending {
            kit.initialise()
            val cat = category("Food")
            val schedules =
                listOf(
                    BudgetSchedule(PeriodType.WEEKLY, LocalDate.of(2026, 11, 2)),
                    BudgetSchedule(PeriodType.MONTHLY, LocalDate.of(2026, 11, 1)),
                    BudgetSchedule(PeriodType.YEARLY, LocalDate.of(2026, 4, 1)),
                    BudgetSchedule(PeriodType.CUSTOM, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 31)),
                    BudgetSchedule(PeriodType.NONE, LocalDate.of(2026, 12, 1)),
                )

            val inserted =
                schedules.mapIndexed { i, schedule ->
                    insert("Budget $i", schedule, BudgetCounting.Auto(BudgetScope(setOf(cat))))
                }

            inserted.forEach { budget ->
                repo.get(budget.meta.id) shouldBe budget
                repo.get(budget.meta.id)!!.schedule shouldBe budget.schedule
            }
            // One category row per budget: the join write ran for each period type.
            storedCount("budget_category") shouldBe schedules.size
        }

    @Test
    fun `a scope edit that fails on a bad category leaves the budget row and its scope rows unchanged`() =
        runSuspending {
            kit.initialise()
            val cat = category("Food")
            val original = insert("Food", counting = BudgetCounting.Auto(BudgetScope(setOf(cat))))

            // The update writes the budget row first, then replaces the join rows; the new category does not
            // exist, so the foreign key refuses the join insert and the whole update must roll back.
            val bad = original.copy(name = "Changed", categoryIds = setOf(CategoryId("ghost-category")))
            shouldThrow<SQLiteConstraintException> { repo.update(bad) }

            repo.get(original.meta.id) shouldBe original
            storedCount("budget_category") shouldBe 1
        }

    @Test
    fun `a scope edit replaces the join rows in one transaction when it succeeds`() =
        runSuspending {
            kit.initialise()
            val food = category("Food")
            val travel = category("Travel")
            val work = tag("Work")
            val original = insert("Food", counting = BudgetCounting.Auto(BudgetScope(setOf(food))))

            val edited = original.copy(categoryIds = setOf(travel), tagIds = setOf(work))
            repo.update(edited)

            repo.get(original.meta.id) shouldBe edited
            repo.get(original.meta.id)!!.categoryIds shouldBe setOf(travel)
            repo.get(original.meta.id)!!.tagIds shouldBe setOf(work)
            storedCount("budget_category") shouldBe 1
            storedCount("budget_tag") shouldBe 1
        }
}
