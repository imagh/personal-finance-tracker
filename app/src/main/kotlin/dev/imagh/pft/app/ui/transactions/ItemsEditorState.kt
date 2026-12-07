package dev.imagh.pft.app.ui.transactions

import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.app.ui.common.checkAmount
import dev.imagh.pft.app.ui.common.positive
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.ids.TransactionLineId
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.validation.LedgerLimits
import dev.imagh.pft.money.Paise
import dev.imagh.pft.money.PaiseFormat

/**
 * One item of an itemised transaction as the form holds it (slice C D9).
 *
 * @property key what identifies the item on screen and in a [ItemsChange]; never reused and never read from the
 *   item's position, so removing one item leaves the others' keys alone.
 * @property id the stored item this edits, or null for a new one; an item that keeps its id is updated, not
 *   rewritten, so the audit trail shows only what changed.
 * @property amount the item's amount in rupees as typed, with its error.
 * @property categoryId the item's category, or null for none.
 * @property tagIds the item's tags.
 * @property note the item's optional note as typed, with its error.
 */
internal data class ItemState(
    val key: Int,
    val id: TransactionLineId? = null,
    val amount: FieldState = FieldState(),
    val categoryId: CategoryId? = null,
    val tagIds: Set<TagId> = emptySet(),
    val note: FieldState = FieldState(),
)

/** How far the items are from adding up to the amount. */
internal sealed interface ItemsBalance {
    /** The amount is not a positive amount yet, so there is nothing to split. */
    data object NoTotal : ItemsBalance

    /** The items add up to [amount] less than the total (zero: they add up exactly). */
    data class Left(
        val amount: Paise,
    ) : ItemsBalance

    /** The items add up to more than the total, by [magnitude] (never negative). */
    data class Over(
        val magnitude: Paise,
    ) : ItemsBalance
}

/** What the user did in the items editor. */
internal sealed interface ItemsChange {
    /** Split the plain form into items. */
    data object Split : ItemsChange

    /** Add an empty item. */
    data object Add : ItemsChange

    /** Remove the item with [key]. */
    data class Remove(
        val key: Int,
    ) : ItemsChange

    /** The amount text of item [key] was edited. */
    data class Amount(
        val key: Int,
        val text: String,
    ) : ItemsChange

    /** The note text of item [key] was edited. */
    data class Note(
        val key: Int,
        val text: String,
    ) : ItemsChange

    /** A category was picked for item [key]. */
    data class Category(
        val key: Int,
        val id: CategoryId,
    ) : ItemsChange

    /** The tag picker's Done for item [key]. */
    data class Tags(
        val key: Int,
        val ids: Set<TagId>,
    ) : ItemsChange

    /** Set item [key]'s amount to what is left. */
    data class Fill(
        val key: Int,
    ) : ItemsChange
}

/** True while the form is split into items (two or more); false for the plain form with its one item. */
internal val TransactionEditUiState.itemised: Boolean get() = items.isNotEmpty()

/**
 * How far this form's items are from adding up to its amount, computed in exact [Paise]: [ItemsBalance.NoTotal]
 * while the amount is not a positive amount, [ItemsBalance.Over] with a **non-negative** magnitude when they add up
 * to more (a negative `Paise` would make `MoneyText` throw), else [ItemsBalance.Left]. An item whose text is blank
 * or not an amount counts as nothing: its own error says why. Display only: core's `Breakdown` makes the real
 * check on save.
 */
internal val TransactionEditUiState.balance: ItemsBalance
    get() {
        val total = total() ?: return ItemsBalance.NoTotal
        val sum = items.fold(Paise.ZERO) { acc, item -> acc + (item.paise() ?: Paise.ZERO) }
        return if (sum > total) ItemsBalance.Over(sum - total) else ItemsBalance.Left(total - sum)
    }

/** True for a split form whose items do not add up to its amount exactly: Save is disabled. */
internal val TransactionEditUiState.itemsUnbalanced: Boolean
    get() = itemised && balance != ItemsBalance.Left(Paise.ZERO)

/**
 * The types the user may switch to now: [TransactionEditUiState.typeOptions], less Transfer while the form is
 * split (a transfer's legs have exactly one item each, so a split form cannot become one).
 */
internal val TransactionEditUiState.selectableTypes: List<TransactionType>
    get() = typeOptions.filter { !(itemised && it == TransactionType.TRANSFER) }

/** True while another item may be added: fewer than [LedgerLimits.MAX_LINES_PER_TRANSACTION] of them. */
internal val TransactionEditUiState.canAddItem: Boolean
    get() = items.size < LedgerLimits.MAX_LINES_PER_TRANSACTION

/**
 * What item [key] would be set to by Fill remaining: the amount less the other items' amounts, or null when
 * there is no such item, no amount to split, or nothing left for it (the others already take it all).
 */
internal fun TransactionEditUiState.fillAmount(key: Int): Paise? {
    val total = total()
    val others = items.filter { it.key != key }
    return if (total == null || others.size == items.size) {
        null
    } else {
        val left = total - others.fold(Paise.ZERO) { acc, item -> acc + (item.paise() ?: Paise.ZERO) }
        left.takeIf { it.value > 0 }
    }
}

/** This form's amount if it is a positive amount, else null. */
private fun TransactionEditUiState.total(): Paise? = amount.checkAmount().value?.takeIf { it.value > 0 }

/** This item's amount if its text is an amount, else null. */
private fun ItemState.paise(): Paise? = amount.checkAmount().value

/**
 * This form after [change] in the items editor. A change that has no effect (the item is not there, Add at the
 * limit, Fill with nothing left, Split on a transfer) returns the same form; any other change also clears a
 * "couldn't save" notice. Pure: no state outside the form is read or written.
 */
internal fun TransactionEditUiState.afterItems(change: ItemsChange): TransactionEditUiState {
    val next =
        when (change) {
            ItemsChange.Split -> split()
            ItemsChange.Add -> add()
            is ItemsChange.Remove -> remove(change.key)
            is ItemsChange.Amount -> edit(change.key) { it.copy(amount = typedAmount(change.text)) }
            is ItemsChange.Note -> edit(change.key) { it.copy(note = FieldState(change.text)) }
            is ItemsChange.Category -> edit(change.key) { it.copy(categoryId = change.id) }
            is ItemsChange.Tags -> edit(change.key) { it.copy(tagIds = change.ids) }
            is ItemsChange.Fill -> fill(change.key)
        }
    return if (next === this) this else next.copy(saveFailed = false)
}

/** The plain form's item becomes the first of two: it keeps its category, tags, note and id, and gets no amount. */
private fun TransactionEditUiState.split(): TransactionEditUiState {
    if (itemised || type == TransactionType.TRANSFER) return this
    val first = ItemState(nextItemKey, lineId, FieldState(), categoryId, tagIds, FieldState(lineNote.orEmpty()))
    return copy(
        items = listOf(first, ItemState(nextItemKey + 1)),
        nextItemKey = nextItemKey + 2,
        categoryId = null,
        tagIds = emptySet(),
        lineId = null,
        lineNote = null,
    )
}

private fun TransactionEditUiState.add(): TransactionEditUiState =
    if (itemised && canAddItem) copy(items = items + ItemState(nextItemKey), nextItemKey = nextItemKey + 1) else this

/** Removes item [key]; down to one item, the plain form returns with that item's category, tags, note and id. */
private fun TransactionEditUiState.remove(key: Int): TransactionEditUiState {
    val kept = items.filter { it.key != key }
    val survivor = kept.singleOrNull()
    return when {
        kept.size == items.size -> this
        survivor == null -> copy(items = kept)
        else ->
            copy(
                items = emptyList(),
                categoryId = survivor.categoryId,
                tagIds = survivor.tagIds,
                lineId = survivor.id,
                lineNote = survivor.note.text.takeIf { it.isNotBlank() },
            )
    }
}

/** Applies [edit] to item [key]; the same form if there is no such item. */
private fun TransactionEditUiState.edit(
    key: Int,
    edit: (ItemState) -> ItemState,
): TransactionEditUiState =
    if (items.any { it.key == key }) copy(items = items.map { if (it.key == key) edit(it) else it }) else this

private fun TransactionEditUiState.fill(key: Int): TransactionEditUiState {
    val left = fillAmount(key) ?: return this
    val text = PaiseFormat.format(left).removePrefix(RUPEE_SIGN)
    return edit(key) { it.copy(amount = FieldState(text)) }
}

/** [text] as typed, with an error at once if it is not a positive amount (blank is not an error until Save). */
private fun typedAmount(text: String): FieldState {
    val typed = FieldState(text)
    return if (text.isBlank()) typed else typed.checkAmount().positive().state
}
