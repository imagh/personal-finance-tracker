package dev.imagh.pft.app.ui.transactions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.common.PftBottomSheet
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.ledger.query.TransactionSort
import dev.imagh.pft.ledger.query.TransactionSort.Key

/** The sort keys in the order the sheet lists them: written out, not read from the enum's position. */
private val KEYS = listOf(Key.OCCURRED, Key.CREATED, Key.UPDATED, Key.AMOUNT, Key.TITLE)

private fun keyLabel(key: Key): Int =
    when (key) {
        Key.OCCURRED -> R.string.sort_key_date
        Key.CREATED -> R.string.sort_key_created
        Key.UPDATED -> R.string.sort_key_updated
        Key.AMOUNT -> R.string.sort_key_amount
        Key.TITLE -> R.string.sort_key_title
    }

/**
 * The sort sheet of the Transactions tab (slice C C5d, D5, D7), a [PftBottomSheet] over a **draft**, like
 * [FilterSheet]: choosing a key or a direction edits the draft, and nothing reaches the tab until **Apply**, which
 * hands the draft to [onApply] once and closes the sheet. **Clear** puts the draft back to
 * [TransactionSort.DEFAULT] (Date, newest first) and leaves the sheet open;
 * leaving any other way (Back, the scrim, a swipe) abandons the draft.
 *
 * - **Key.** Date, Date added, Date updated, Amount and Title, single choice: each is a `RadioButton`-role selectable
 *   inside one `selectableGroup`, speaking its name once.
 * - **Direction.** A two-segment control, Ascending and Descending.
 *
 * @param initial the tab's current sort, which the draft starts from.
 * @param onApply called once with the draft when Apply is tapped.
 * @param onDismiss called once when the sheet has closed, whether or not Apply was tapped.
 */
@Composable
internal fun SortSheet(
    initial: TransactionSort,
    onApply: (TransactionSort) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PftBottomSheet(stringResource(R.string.sort_sheet_title), onDismiss, modifier) { close ->
        var draft by remember { mutableStateOf(initial) }
        var finished by remember { mutableStateOf(false) }
        val spacing = PftTheme.spacing
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = spacing.gutter),
        ) {
            KeySection(draft.key) { draft = draft.copy(key = it) }
            DirectionSection(draft.descending) { draft = draft.copy(descending = it) }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.gutter, vertical = spacing.md),
            horizontalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            OutlinedButton(
                onClick = { draft = TransactionSort.DEFAULT },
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

@Composable
private fun SortHeading(text: String) {
    Text(
        text,
        modifier = Modifier.padding(top = PftTheme.spacing.lg, bottom = PftTheme.spacing.xs).semantics { heading() },
        style = MaterialTheme.typography.titleSmall,
    )
}

/** The five keys as one single-choice group of radio rows, each a 48dp target. */
@Composable
private fun KeySection(
    chosen: Key,
    onChoose: (Key) -> Unit,
) {
    SortHeading(stringResource(R.string.sort_key_heading))
    Column(Modifier.selectableGroup()) {
        KEYS.forEach { key ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = PftTheme.spacing.huge)
                    .selectable(selected = key == chosen, role = Role.RadioButton, onClick = { onChoose(key) }),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PftTheme.spacing.sm),
            ) {
                // The row is the control and speaks its text once; the button only draws the state.
                RadioButton(selected = key == chosen, onClick = null)
                Text(stringResource(keyLabel(key)), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

/** Ascending and Descending as a two-segment single-choice control. */
@Composable
private fun DirectionSection(
    descending: Boolean,
    onChoose: (Boolean) -> Unit,
) {
    val choices = listOf(false to R.string.sort_ascending, true to R.string.sort_descending)
    SortHeading(stringResource(R.string.sort_direction_heading))
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(bottom = PftTheme.spacing.sm)) {
        choices.forEachIndexed { index, (isDescending, label) ->
            SegmentedButton(
                selected = descending == isDescending,
                onClick = { onChoose(isDescending) },
                shape = SegmentedButtonDefaults.itemShape(index, choices.size),
                icon = {},
            ) { Text(stringResource(label), style = MaterialTheme.typography.labelLarge) }
        }
    }
}
