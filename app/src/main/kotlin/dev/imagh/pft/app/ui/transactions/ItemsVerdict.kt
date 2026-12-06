package dev.imagh.pft.app.ui.transactions

import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.app.ui.common.checkAmount
import dev.imagh.pft.app.ui.common.positive
import dev.imagh.pft.ledger.transaction.LineDraft
import dev.imagh.pft.ledger.transaction.TransactionLine
import dev.imagh.pft.ledger.validation.LedgerLimits
import dev.imagh.pft.ledger.validation.Validation
import dev.imagh.pft.money.PaiseFormat

/**
 * What checking a split form's items found: the items to show afterwards (each with its errors) and, only if every
 * item is valid, the lines to save, in the order shown.
 */
internal class ItemsVerdict(
    val items: List<ItemState>,
    val lines: List<LineDraft>?,
)

/**
 * These items checked with core's rules: each amount with the shared amount rule and then positive (core refuses
 * a zero line), each note with the optional-name rule at the item-note limit. Every error is set at once. Whether
 * the items add up to the amount is [itemsUnbalanced]'s question, and core's `Breakdown` asks it again on save.
 */
internal fun List<ItemState>.checked(): ItemsVerdict {
    val results = map { it.checked() }
    val lines = results.map { it.second }
    return ItemsVerdict(results.map { it.first }, if (lines.all { it != null }) lines.filterNotNull() else null)
}

private fun ItemState.checked(): Pair<ItemState, LineDraft?> {
    val paise = amount.checkAmount().positive()
    val noted = note.check { Validation.requireOptionalName(it, LedgerLimits.MAX_LINE_NOTE_LENGTH) }
    val value = paise.value
    val line =
        if (value != null && noted.state.error == null) LineDraft(id, value, categoryId, tagIds, noted.value) else null
    return copy(amount = paise.state, note = noted.state) to line
}

/**
 * [line] as an item of the form. [key] only has to be unique among the form's items: nothing reads meaning from
 * it, and the form's own `nextItemKey` carries on above them.
 */
internal fun storedItem(
    key: Int,
    line: TransactionLine,
): ItemState =
    ItemState(
        key = key,
        id = line.meta.id,
        amount = FieldState(PaiseFormat.format(line.amount).removePrefix(RUPEE_SIGN)),
        categoryId = line.categoryId,
        tagIds = line.tagIds,
        note = FieldState(line.note.orEmpty()),
    )
