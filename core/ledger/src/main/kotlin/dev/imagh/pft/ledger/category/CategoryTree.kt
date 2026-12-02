package dev.imagh.pft.ledger.category

import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.ledger.validation.Validation

/**
 * The tree's plain functions: sorting, sibling sets, the picker's order and the name rule, over the
 * list `CategoryRepository.allLive()` returns (tombstoned categories are not in it). Pure and
 * without I/O, so they are unit-tested directly and their results never depend on the order the
 * repository returned the rows in. [CategoryService] builds on them.
 *
 * The object is public for **one** function, [withChildren], which `:core:budget` shares (and
 * `TransactionFilter.categoryScope` uses) so the "a parent covers its children" rule is written once; every
 * other member is `internal`.
 */
object CategoryTree {
    /** The order siblings are shown in: `sort_order`, ties broken by id so it is total and stable. */
    internal val ORDER: Comparator<Category> = compareBy<Category>({ it.sortOrder }, { it.meta.id.value })

    /** The categories of [kind] under [parentId] (null for top level), in [ORDER]. */
    internal fun siblings(
        all: List<Category>,
        parentId: CategoryId?,
        kind: CategoryKind,
    ): List<Category> = all.filter { it.parentId == parentId && it.kind == kind }.sortedWith(ORDER)

    /**
     * [parent] if a new category of [kind] may go under it: it exists, is neither deleted nor archived,
     * is top-level and has the same kind.
     *
     * @throws LedgerError.NotFound / [LedgerError.Deleted] / [LedgerError.Archived] if it is not live.
     * @throws LedgerError.DepthExceeded if it is itself a sub-category.
     * @throws LedgerError.KindMismatch if its kind is not [kind].
     */
    internal fun requireParent(
        parent: Category?,
        kind: CategoryKind,
    ): Category {
        val live = Validation.requireLive(parent, "category")
        if (live.parentId != null) throw LedgerError.DepthExceeded()
        if (live.kind != kind) throw LedgerError.KindMismatch()
        return live
    }

    /** The `sort_order` for a new category that goes after [siblings]: one past the largest, or 0. */
    internal fun nextSortOrder(siblings: List<Category>): Int = (siblings.maxOfOrNull { it.sortOrder } ?: -1) + 1

    /**
     * What the picker offers for [kind], depth-first: each top-level category that is not archived,
     * immediately followed by its own children that are not archived, both in [ORDER]. A child of an
     * archived or missing parent, or of a different kind than its parent, is left out.
     */
    internal fun pickable(
        all: List<Category>,
        kind: CategoryKind,
    ): List<Category> =
        siblings(all, null, kind)
            .filterNot { it.meta.isArchived }
            .flatMap { top -> listOf(top) + siblings(all, top.meta.id, kind).filterNot { it.meta.isArchived } }

    /**
     * What a list screen shows for [kind], depth-first: every top-level category of [kind] in [ORDER],
     * each followed by its own children in [ORDER]. A category goes to the archived list when it is
     * archived or its parent is (the picker hides it either way); everything else is active. A child
     * of a parent that is not in [all], or of a different kind than its parent, is in neither list.
     */
    internal fun lists(
        all: List<Category>,
        kind: CategoryKind,
    ): CategoryLists {
        val active = mutableListOf<Category>()
        val archived = mutableListOf<Category>()
        siblings(all, null, kind).forEach { top ->
            (if (top.meta.isArchived) archived else active) += top
            siblings(all, top.meta.id, kind).forEach { child ->
                (if (top.meta.isArchived || child.meta.isArchived) archived else active) += child
            }
        }
        return CategoryLists(active, archived)
    }

    /**
     * [ids] plus every category in [all] whose parent is one of [ids]: what a filter on a parent category
     * means (the parent's own lines and its children's). Archived children are included, since their
     * transactions are history; an id that is not in [all] stays in the result. Two levels only, so one
     * step reaches every descendant. Shared with `:core:budget` (a budget's category scope) and
     * `TransactionFilter.categoryScope`, so it is the one definition of "a parent covers its children".
     */
    fun withChildren(
        all: List<Category>,
        ids: Set<CategoryId>,
    ): Set<CategoryId> = ids + all.filter { it.parentId in ids }.map { it.meta.id }

    /** True if [ids] names every one of [siblings] exactly once and nothing else. */
    internal fun isExactly(
        siblings: List<Category>,
        ids: List<CategoryId>,
    ): Boolean = ids.size == siblings.size && ids.toSet() == siblings.map { it.meta.id }.toSet()

    /**
     * True if one of [siblings], other than the category [except] (the one being renamed), already
     * has [name] by [Validation.nameKey].
     */
    internal fun isNameTaken(
        siblings: List<Category>,
        name: String,
        except: CategoryId? = null,
    ): Boolean {
        val key = Validation.nameKey(name)
        return siblings.any { it.meta.id != except && Validation.nameKey(it.name) == key }
    }
}
