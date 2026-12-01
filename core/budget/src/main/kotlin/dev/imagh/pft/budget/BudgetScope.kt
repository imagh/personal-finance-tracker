package dev.imagh.pft.budget

import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.TagId

/**
 * What an AUTO budget counts (plan BD5): the categories and tags whose spending it adds up. An empty
 * scope is **overall**: every expense counts. A category in the scope covers its sub-categories (that
 * expansion happens when spending is counted, not here); a line counts once if its category is in scope
 * **or** it carries a scoped tag (BD8).
 *
 * Plain data: [dev.imagh.pft.budget.BudgetService] validates the ids it is given where they change.
 *
 * @param categoryIds the categories counted.
 * @param tagIds the tags counted.
 */
data class BudgetScope(
    val categoryIds: Set<CategoryId> = emptySet(),
    val tagIds: Set<TagId> = emptySet(),
) {
    /** True when both sets are empty: the budget counts all spending. */
    val isOverall: Boolean get() = categoryIds.isEmpty() && tagIds.isEmpty()

    /** How many categories and tags the scope names in total (at most [BudgetLimits.MAX_SCOPE_ITEMS]). */
    val size: Int get() = categoryIds.size + tagIds.size

    /** How the scope is stored: [ScopeKind.OVERALL] when empty, else [ScopeKind.SELECTED]. */
    val kind: ScopeKind get() = if (isOverall) ScopeKind.OVERALL else ScopeKind.SELECTED
}

/**
 * Whether an AUTO budget's scope is everything or a chosen set. Stored beside the scope's ids so a
 * lost id row cannot silently widen a category budget to all spending (plan BD5): the two must agree.
 */
enum class ScopeKind {
    /** Counts all spending; the scope has no ids. */
    OVERALL,

    /** Counts the chosen categories and tags; the scope has at least one id. */
    SELECTED,
}
