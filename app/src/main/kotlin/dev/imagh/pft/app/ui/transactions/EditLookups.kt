package dev.imagh.pft.app.ui.transactions

import dev.imagh.pft.budget.Budget
import dev.imagh.pft.budget.BudgetService
import dev.imagh.pft.ledger.account.AccountService
import dev.imagh.pft.ledger.category.CategoryKind
import dev.imagh.pft.ledger.category.CategoryService
import dev.imagh.pft.ledger.tag.TagService
import java.time.LocalDate

/**
 * What the transaction form reads from the account, category, tag and budget services when it opens: the lists its
 * pickers offer and the names it shows. One class so the ViewModel stays within the constructor-size limit
 * and the reads are in one place; reads only, nothing is written or logged.
 *
 * @param accounts the accounts service.
 * @param categories the categories service.
 * @param tags the tags service.
 * @param budgets the budgets service (the "Budgets" field, slice D D4g).
 */
internal class EditLookups(
    private val accounts: AccountService,
    private val categories: CategoryService,
    private val tags: TagService,
    private val budgets: BudgetService,
) {
    /** What the pickers offer: only choices that can be made now, in core's order. */
    suspend fun choices(): EditChoices =
        EditChoices(
            accounts = accounts.active(),
            expenseCategories = categories.pickable(CategoryKind.EXPENSE),
            incomeCategories = categories.pickable(CategoryKind.INCOME),
            tags = tags.lists(),
            budgets = budgets.lists(),
        )

    /**
     * The names the form shows: every account, category, tag and budget, archived ones included (a deleted budget
     * is not named: the form can neither offer nor show one).
     */
    suspend fun names(): NameLookups {
        val lists = budgets.lists()
        return NameLookups
            .read(accounts, categories, tags)
            .copy(budgets = (lists.active + lists.archived).associate { it.meta.id to it.name })
    }

    /** The budgets a transaction dated [date] can be assigned to (core's rule, `BudgetService.assignable`). */
    suspend fun assignable(date: LocalDate): List<Budget> = budgets.assignable(date)
}
