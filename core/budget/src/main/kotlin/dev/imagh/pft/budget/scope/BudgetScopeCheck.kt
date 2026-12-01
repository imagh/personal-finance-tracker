package dev.imagh.pft.budget.scope

import dev.imagh.pft.budget.BudgetScope
import dev.imagh.pft.ledger.category.CategoryKind
import dev.imagh.pft.ledger.category.CategoryRepository
import dev.imagh.pft.ledger.tag.TagRepository
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.ledger.validation.Validation

/**
 * Checks the categories and tags a budget's scope points at (plan BD4), and **only where they change**:
 * a reference already in the scope may since have been archived or deleted and stays, while one being
 * added must be a live, unarchived record (as `TransactionLines` does for a line's references).
 *
 * Public with `internal` operations so [dev.imagh.pft.budget.BudgetService]'s public constructor can
 * take it, which keeps that constructor at six parameters.
 *
 * @param categories where categories are read.
 * @param tags where tags are read.
 */
class BudgetScopeCheck(
    private val categories: CategoryRepository,
    private val tags: TagRepository,
) {
    /**
     * Checks the references in [wanted] that are not already in [current] (an empty scope for a new budget).
     *
     * @throws LedgerError.NotFound for an unknown category or tag.
     * @throws LedgerError.Deleted for a deleted one.
     * @throws LedgerError.Archived for an archived one.
     * @throws LedgerError.KindMismatch for an income category.
     */
    internal suspend fun requireValid(
        current: BudgetScope,
        wanted: BudgetScope,
    ) {
        // Sorted, so which error a bad scope reports never depends on set order.
        for (id in (wanted.categoryIds - current.categoryIds).sortedBy { it.value }) {
            val category = Validation.requireLive(categories.get(id), CATEGORY)
            if (category.kind != CategoryKind.EXPENSE) throw LedgerError.KindMismatch()
        }
        for (id in (wanted.tagIds - current.tagIds).sortedBy { it.value }) {
            Validation.requireLive(tags.get(id), TAG)
        }
    }

    private companion object {
        /** The kinds of record, for errors (never a name). */
        const val CATEGORY = "category"
        const val TAG = "tag"
    }
}
