package dev.imagh.pft.app.ui.transactions

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.common.CategoryGlyph
import dev.imagh.pft.app.ui.common.GlyphSource
import dev.imagh.pft.app.ui.common.MoneySemantic
import dev.imagh.pft.app.ui.common.MoneyText
import dev.imagh.pft.app.ui.common.PftBottomSheet
import dev.imagh.pft.app.ui.common.TileGrid
import dev.imagh.pft.app.ui.common.selectionRing
import dev.imagh.pft.app.ui.common.toGlyphSource
import dev.imagh.pft.app.ui.theme.PftSymbol
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.ledger.category.Category
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.money.Paise
import dev.imagh.pft.money.PaiseFormat
import kotlin.math.roundToLong

/** The width of one category tile: a glyph with its name under it. */
private val TILE_WIDTH = 88.dp

/** The least height of a tile or chip, so each is a 48dp touch target. */
private val CELL_MIN_HEIGHT = 48.dp

/** The least width of one chip in a group; chips share the row equally. */
private val CHIP_WIDTH = 120.dp

private val CHIP_ICON_SIZE = 18.dp

/** The transaction types in the order the sheet lists them: written out, not read from the enum's position. */
private val TYPES = listOf(TransactionType.EXPENSE, TransactionType.INCOME, TransactionType.TRANSFER)

/**
 * The filters sheet of the Transactions tab (slice C C5c, D5, D7), a [PftBottomSheet] over a **draft**: every part
 * edits the draft, and nothing reaches the tab until **Apply**, which hands the draft to [onApply] once and closes the
 * sheet.
 * **Clear** empties the draft and leaves the sheet open (Apply then clears the tab's filter); leaving the sheet any
 * other way (Back, the scrim, a swipe) abandons the draft. The draft is plain state: if the screen is recreated while
 * the sheet is open (a rotation), the sheet comes back on the tab's active filter.
 *
 * - **Category.** A row of tiles, "All" and then each top-level category (a parent stands for its children in core),
 *   multi-select: each tile is a `Checkbox`-role selectable inside one `selectableGroup`, and "All" is selected while
 *   none is chosen. A tile speaks its name once (its glyph is decorative).
 * - **Amount.** A `RangeSlider` in whole rupees from 0 to [amountCeilingRupees], its two ends drawn with `MoneyText`.
 *   The slider's float position is rounded to rupees at once and only the rupees are kept
 *   ([FilterState.withAmountRange]), so no float ever becomes money. The ends are read out as one description,
 *   "Amount from ₹X to ₹Y".
 * - **Type, account, person.** Checkbox chips, one group each. Person chips show only with two or more people.
 * - **Title and notes.** Text fields that cut what is typed to core's length ([FilterState.withTitle]); the text is
 *   untrusted and never logged.
 *
 * @param initial the tab's current filter, which the draft starts from.
 * @param options the categories, accounts and people to choose from.
 * @param amountCeilingRupees where the slider ends, in rupees (at least 1).
 * @param onApply called once with the draft when Apply is tapped.
 * @param onDismiss called once when the sheet has closed, whether or not Apply was tapped.
 */
@Composable
internal fun FilterSheet(
    initial: FilterState,
    options: FilterOptions,
    amountCeilingRupees: Long,
    onApply: (FilterState) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PftBottomSheet(stringResource(R.string.filter_sheet_title), onDismiss, modifier) { close ->
        var draft by remember { mutableStateOf(initial) }
        var finished by remember { mutableStateOf(false) }
        val spacing = PftTheme.spacing
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = spacing.gutter),
        ) {
            CategorySection(options.categories, draft.categoryIds) { draft = draft.copy(categoryIds = it) }
            AmountSection(draft, amountCeilingRupees) { draft = it }
            ChipSection(R.string.filter_type_heading, TYPES, draft.types, { stringResource(typeLabel(it)) }) {
                draft = draft.copy(types = draft.types.toggled(it))
            }
            ChipSection(
                R.string.filter_account_heading,
                options.accounts.map { it.meta.id },
                draft.accountIds,
                { id -> options.accounts.first { it.meta.id == id }.name },
            ) { draft = draft.copy(accountIds = draft.accountIds.toggled(it)) }
            // One person's own entries are everything, so a person filter needs a second person.
            if (options.people.size >= 2) {
                ChipSection(
                    R.string.filter_person_heading,
                    options.people.map { it.id },
                    draft.people,
                    { id -> options.people.first { it.id == id }.displayName },
                ) { draft = draft.copy(people = draft.people.toggled(it)) }
            }
            TextFilters(draft) { draft = it }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.gutter, vertical = spacing.md),
            horizontalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            OutlinedButton(
                onClick = { draft = draft.cleared() },
                modifier = Modifier.weight(1f).heightIn(min = spacing.huge + spacing.sm),
            ) { Text(stringResource(R.string.filter_clear)) }
            Button(
                onClick = {
                    if (!finished) {
                        finished = true
                        onApply(draft)
                        close()
                    }
                },
                modifier = Modifier.weight(1f).heightIn(min = spacing.huge + spacing.sm),
            ) { Text(stringResource(R.string.filter_apply)) }
        }
    }
}

/** A section's heading: announced as a heading, so TalkBack can jump between sections. */
@Composable
private fun FilterHeading(text: String) {
    Text(
        text,
        modifier = Modifier.padding(top = PftTheme.spacing.lg, bottom = PftTheme.spacing.xs).semantics { heading() },
        style = MaterialTheme.typography.titleSmall,
    )
}

/** "All" and the top-level [categories] as one scrolling group of checkbox tiles. */
@Composable
private fun CategorySection(
    categories: List<Category>,
    chosen: Set<CategoryId>,
    onChange: (Set<CategoryId>) -> Unit,
) {
    FilterHeading(stringResource(R.string.filter_category_heading))
    Row(
        Modifier
            .horizontalScroll(rememberScrollState())
            .selectableGroup(),
    ) {
        CategoryTile(
            GlyphSource.Symbol(PftSymbol.MORE_HORIZ),
            stringResource(R.string.filter_category_all),
            colourKey = null,
            selected = chosen.isEmpty(),
        ) { onChange(emptySet()) }
        categories.forEach { category ->
            CategoryTile(
                category.iconKey.toGlyphSource(category.name),
                category.name,
                colourKey = category.colour.key,
                selected = category.meta.id in chosen,
            ) { onChange(chosen.toggled(category.meta.id)) }
        }
    }
}

@Composable
private fun CategoryTile(
    glyph: GlyphSource,
    name: String,
    colourKey: String?,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val spacing = PftTheme.spacing
    val shape = PftTheme.shapes.glyph
    Column(
        Modifier
            .width(TILE_WIDTH)
            .heightIn(min = CELL_MIN_HEIGHT)
            .selectionRing(selected, shape)
            .clip(shape)
            .selectable(selected = selected, role = Role.Checkbox, onClick = onClick)
            .padding(horizontal = spacing.xs, vertical = spacing.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Decorative: the text below says the name, so the badge must not say it again.
        CategoryGlyph(glyph, name = null, colourKey = colourKey)
        Text(
            name,
            modifier = Modifier.padding(top = spacing.xs),
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * The amount range slider and its read-out. The two ends are what the draft holds, in whole rupees (an unset end is the
 * slider's stop), clamped to the slider's range so a bound from a month with larger amounts still draws.
 */
@Composable
private fun AmountSection(
    draft: FilterState,
    ceiling: Long,
    onChange: (FilterState) -> Unit,
) {
    val low = (draft.amountMinRupees ?: 0L).coerceIn(0L, ceiling)
    val high = (draft.amountMaxRupees ?: ceiling).coerceIn(low, ceiling)
    val lowPaise = Paise(low * PAISE_PER_RUPEE)
    val highPaise = Paise(high * PAISE_PER_RUPEE)
    val spoken =
        stringResource(R.string.filter_amount_range, PaiseFormat.format(lowPaise), PaiseFormat.format(highPaise))
    FilterHeading(stringResource(R.string.filter_amount_heading))
    // One description for both figures: the figures draw as MoneyText but must not be read as two more nodes.
    Row(
        Modifier
            .fillMaxWidth()
            .clearAndSetSemantics { contentDescription = spoken },
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        MoneyText(lowPaise, MoneySemantic.Balance)
        MoneyText(highPaise, MoneySemantic.Balance)
    }
    RangeSlider(
        value = low.toFloat()..high.toFloat(),
        onValueChange = { range ->
            // The float position becomes whole rupees here and is never kept: only rupees reach the filter.
            onChange(draft.withAmountRange(range.start.roundToLong(), range.endInclusive.roundToLong(), ceiling))
        },
        valueRange = 0f..ceiling.toFloat(),
    )
}

/** A group of checkbox chips for [items], [chosen] ones selected; [onToggle] gets the item tapped. */
@Composable
private fun <T> ChipSection(
    headingRes: Int,
    items: List<T>,
    chosen: Set<T>,
    label: @Composable (T) -> String,
    onToggle: (T) -> Unit,
) {
    FilterHeading(stringResource(headingRes))
    Column(Modifier.selectableGroup()) {
        TileGrid(items, CHIP_WIDTH) { item ->
            val selected = item in chosen
            FilterChip(
                selected = selected,
                onClick = { onToggle(item) },
                label = { Text(label(item), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = CELL_MIN_HEIGHT)
                        .padding(horizontal = PftTheme.spacing.xs),
                // The tick is a second cue beside colour; it is decorative, the node's selected state speaks.
                leadingIcon =
                    if (selected) {
                        {
                            Icon(
                                painterResource(PftSymbol.CHECK.res),
                                contentDescription = null,
                                Modifier.size(CHIP_ICON_SIZE),
                            )
                        }
                    } else {
                        null
                    },
                shape = RoundedCornerShape(CHIP_CORNER),
            )
        }
    }
}

private val CHIP_CORNER = 12.dp

/** The "Title contains" and "Notes contains" fields; what is typed is cut to core's length as it is typed. */
@Composable
private fun TextFilters(
    draft: FilterState,
    onChange: (FilterState) -> Unit,
) {
    val spacing = PftTheme.spacing
    val options = KeyboardOptions(capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Done)
    OutlinedTextField(
        value = draft.title,
        onValueChange = { onChange(draft.withTitle(it)) },
        modifier = Modifier.fillMaxWidth().padding(top = spacing.lg),
        label = { Text(stringResource(R.string.filter_title_label)) },
        singleLine = true,
        keyboardOptions = options,
    )
    OutlinedTextField(
        value = draft.notes,
        onValueChange = { onChange(draft.withNotes(it)) },
        modifier = Modifier.fillMaxWidth().padding(top = spacing.sm, bottom = spacing.sm),
        label = { Text(stringResource(R.string.filter_notes_label)) },
        singleLine = true,
        keyboardOptions = options,
    )
}
