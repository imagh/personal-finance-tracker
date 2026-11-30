package dev.imagh.pft.app.ui.transactions

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.common.MoneyTone
import dev.imagh.pft.app.ui.common.chipColors
import dev.imagh.pft.app.ui.theme.PftSymbol
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.ledger.transaction.TransactionType

/** The drawn size of the X inside a chip. */
private val CHIP_ICON = 16.dp

/** The widest a chip's label draws before it is cut with an ellipsis (a typed text can be 256 characters). */
private val CHIP_LABEL_MAX = 200.dp

/**
 * The row of active-filter chips under the Transactions header (slice C C5c): one chip for each [chips] entry and,
 * first, an X that clears every filter. It scrolls sideways when the chips do not fit. With no [chips] it draws
 * nothing.
 *
 * - **A chip is one button.** It shows its label and a small X, and speaks one description, "Remove filter: Groceries":
 *   the label and the X are not nodes of their own, so the name is not read twice. Tapping it calls [onRemove] with its
 *   key and nothing else changes. It is at least 48dp tall; the drawn pill is smaller.
 * - **Colour.** The neutral pill colours of `StatusChip` (checked for contrast by `ColorContrastTest`); the X is the
 *   non-colour cue that a chip can be removed.
 *
 * @param chips what to show, already in order ([FilterState.chips]).
 * @param onRemove called with the filter a tapped chip stands for.
 * @param onClearAll called when the all-clear X is tapped.
 */
@Composable
internal fun ActiveFilterChips(
    chips: List<ActiveChip>,
    onRemove: (FilterKey) -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (chips.isEmpty()) return
    val spacing = PftTheme.spacing
    Row(
        modifier
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClearAll) {
            Icon(
                painterResource(PftSymbol.CLOSE.res),
                contentDescription = stringResource(R.string.filter_chips_clear_all),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        chips.forEach { chip -> FilterChipButton(chip) { onRemove(chip.key) } }
    }
}

@Composable
private fun FilterChipButton(
    chip: ActiveChip,
    onRemove: () -> Unit,
) {
    val colors = chipColors(MoneyTone.Neutral, PftTheme.money, MaterialTheme.colorScheme)
    val spacing = PftTheme.spacing
    val spoken = stringResource(R.string.filter_chip_remove, chip.label)
    Box(
        Modifier
            .heightIn(min = spacing.huge)
            .clip(MaterialTheme.shapes.extraLarge)
            .clickable(role = Role.Button, onClick = onRemove)
            // One node that speaks what the chip does; its label and X are decoration for it.
            .clearAndSetSemantics { contentDescription = spoken },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier
                .clip(MaterialTheme.shapes.extraLarge)
                .background(colors.container)
                .padding(start = spacing.md, end = spacing.sm, top = spacing.xs, bottom = spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            Text(
                chip.label,
                modifier = Modifier.widthIn(max = CHIP_LABEL_MAX).padding(vertical = spacing.xs),
                color = colors.content,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(
                painterResource(PftSymbol.CLOSE.res),
                contentDescription = null,
                modifier = Modifier.size(CHIP_ICON),
                tint = colors.content,
            )
        }
    }
}

/** The words around a chip's value in the current locale, rebuilt when it changes; read from string resources. */
@Composable
internal fun filterTexts(): FilterTexts {
    val resources = LocalContext.current.resources
    val types = TransactionType.entries.associateWith { stringResource(typeLabel(it)) }
    val unknown = stringResource(R.string.filter_chip_unknown)
    return remember(resources, types, unknown) {
        FilterTexts(
            type = { types.getValue(it) },
            amount = { low, high ->
                when {
                    low != null && high != null -> resources.getString(R.string.filter_chip_amount_between, low, high)
                    low != null -> resources.getString(R.string.filter_chip_amount_from, low)
                    else -> resources.getString(R.string.filter_chip_amount_up_to, high.orEmpty())
                }
            },
            title = { resources.getString(R.string.filter_chip_title, it) },
            notes = { resources.getString(R.string.filter_chip_notes, it) },
            unknown = unknown,
        )
    }
}
