package dev.imagh.pft.app.ui.transactions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.common.AmountField
import dev.imagh.pft.app.ui.common.CategoryPicker
import dev.imagh.pft.app.ui.common.GroupedSection
import dev.imagh.pft.app.ui.common.TagPicker
import dev.imagh.pft.app.ui.theme.PftSymbol
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.ledger.validation.LedgerLimits
import dev.imagh.pft.money.PaiseFormat

/**
 * The items editor of the transaction form (slice C D9), added to the form's list while the form is split: an
 * "Items" heading, one island per item, "Add item" and the Remaining or Over-by line. One ViewModel and one Save
 * serve it, so the whole write stays atomic.
 *
 * - **An item** has a heading "Item N", a remove button ("Remove item N"), its amount, category, tags, a note and
 *   "Fill remaining". Every control names its item ("Item 2 amount"), so a screen reader says which one it is on;
 *   "Fill remaining" is read in the order of the card it ends. N is the item's place on screen, never its key.
 * - **Remaining or Over by** is one polite live region under "Add item", so a change in what is left is announced
 *   without moving focus. The figure is a magnitude (see [ItemsBalance]); the words say which side of zero.
 * - **Add item** is disabled at [LedgerLimits.MAX_LINES_PER_TRANSACTION] items, and the limit is said.
 * - Every button is 48dp or more. The form's category and tags fields are not drawn while it is split.
 *
 * @param state the form; its [TransactionEditUiState.items] are drawn.
 * @param onChange what the items editor does.
 * @param open opens a picker sheet for the item with the given key.
 */
internal fun LazyListScope.itemsSection(
    state: TransactionEditUiState,
    onChange: (ItemsChange) -> Unit,
    open: (Sheet, Int) -> Unit,
) {
    item(key = ITEMS_HEADING_KEY) {
        Text(
            stringResource(R.string.transaction_items_title),
            modifier =
                Modifier
                    .padding(horizontal = PftTheme.spacing.gutter, vertical = PftTheme.spacing.sm)
                    .semantics { heading() },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.titleMedium,
        )
    }
    state.items.forEachIndexed { index, item ->
        item(key = "item-${item.key}") { ItemCard(index + 1, item, state, onChange, open) }
    }
    item(key = ITEMS_ADD_KEY) { AddItem(state.canAddItem) { onChange(ItemsChange.Add) } }
    item(key = ITEMS_REMAINING_KEY) { RemainingLine(state.balance) }
}

private const val ITEMS_HEADING_KEY = "items-heading"
private const val ITEMS_ADD_KEY = "items-add"
private const val ITEMS_REMAINING_KEY = "items-remaining"

/** The plain form's "Split into items" button; the form is split by [onClick]. */
@Composable
internal fun SplitAction(onClick: () -> Unit) {
    TextButton(onClick, Modifier.padding(horizontal = PftTheme.spacing.sm)) {
        Text(stringResource(R.string.transaction_split_action))
    }
}

@Composable
private fun ItemCard(
    number: Int,
    item: ItemState,
    state: TransactionEditUiState,
    onChange: (ItemsChange) -> Unit,
    open: (Sheet, Int) -> Unit,
) {
    val spacing = PftTheme.spacing
    val key = item.key
    Column(Modifier.padding(vertical = spacing.sm)) {
        GroupedSection {
            row { ItemHeader(number) { onChange(ItemsChange.Remove(key)) } }
            row {
                AmountField(
                    stringResource(R.string.transaction_item_amount_label, number),
                    item.amount,
                    onTextChange = { onChange(ItemsChange.Amount(key, it)) },
                )
            }
            row {
                val name = item.categoryId?.let { state.names.categories[it]?.name }.orEmpty()
                ValueField(stringResource(R.string.transaction_item_category_label, number), name) {
                    open(Sheet.ITEM_CATEGORY, key)
                }
            }
            row {
                val names = item.tagIds.mapNotNull(state.names.tags::get).sortedWith(TAG_ORDER)
                ValueField(stringResource(R.string.transaction_item_tags_label, number), names.joinToString(", ")) {
                    open(Sheet.ITEM_TAGS, key)
                }
            }
            row {
                PlainField(stringResource(R.string.transaction_item_note_label, number), item.note, singleLine = true) {
                    onChange(ItemsChange.Note(key, it))
                }
            }
            row {
                TextButton(
                    onClick = { onChange(ItemsChange.Fill(key)) },
                    modifier = Modifier.padding(horizontal = spacing.sm),
                    enabled = state.fillAmount(key) != null,
                ) { Text(stringResource(R.string.transaction_item_fill)) }
            }
        }
    }
}

@Composable
private fun ItemHeader(
    number: Int,
    onRemove: () -> Unit,
) {
    val spacing = PftTheme.spacing
    Row(
        Modifier.fillMaxWidth().padding(start = spacing.gutter, end = spacing.sm),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.transaction_item_title, number),
            modifier = Modifier.semantics { heading() },
            // An island Surface gives no content colour, so the heading names its own.
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.titleSmall,
        )
        IconButton(onRemove) {
            Icon(
                painterResource(PftSymbol.DELETE.res),
                contentDescription = stringResource(R.string.transaction_item_remove, number),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AddItem(
    enabled: Boolean,
    onAdd: () -> Unit,
) {
    val spacing = PftTheme.spacing
    Column(Modifier.padding(horizontal = spacing.gutter, vertical = spacing.sm)) {
        OutlinedButton(onAdd, enabled = enabled) {
            Icon(painterResource(PftSymbol.ADD.res), contentDescription = null)
            Text(stringResource(R.string.transaction_item_add), Modifier.padding(start = spacing.sm))
        }
        if (!enabled) {
            Text(
                stringResource(R.string.transaction_items_limit, LedgerLimits.MAX_LINES_PER_TRANSACTION),
                modifier = Modifier.padding(top = spacing.sm),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

/** What is left of the amount, or by how much the items overshoot it: one polite live region ([Notice]). */
@Composable
private fun RemainingLine(balance: ItemsBalance) {
    when (balance) {
        ItemsBalance.NoTotal -> Notice(stringResource(R.string.transaction_items_need_amount))
        is ItemsBalance.Left ->
            Notice(stringResource(R.string.transaction_items_remaining, PaiseFormat.format(balance.amount)))
        is ItemsBalance.Over ->
            Notice(stringResource(R.string.transaction_items_over, PaiseFormat.format(balance.magnitude)), error = true)
    }
}

/**
 * The picker sheet of the item with key [itemKey] when [sheet] is an item sheet, else nothing. An item that is no
 * longer there (removed while the sheet was open, or after a rotation) closes it without a pick.
 */
@Composable
internal fun ItemSheets(
    state: TransactionEditUiState,
    sheet: Sheet,
    itemKey: Int,
    onChange: (ItemsChange) -> Unit,
    close: () -> Unit,
) {
    val item = state.items.firstOrNull { it.key == itemKey }
    when {
        sheet != Sheet.ITEM_CATEGORY && sheet != Sheet.ITEM_TAGS -> Unit
        item == null -> LaunchedEffect(Unit) { close() }
        sheet == Sheet.ITEM_CATEGORY ->
            CategoryPicker(
                categoriesFor(state),
                item.categoryId,
                { onChange(ItemsChange.Category(itemKey, it)) },
                close,
            )
        else -> TagPicker(state.choices.tags, item.tagIds, { onChange(ItemsChange.Tags(itemKey, it)) }, close)
    }
}
