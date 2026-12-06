package dev.imagh.pft.app.ui.transactions

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.common.EmptyState
import dev.imagh.pft.app.ui.common.PftBottomSheet
import dev.imagh.pft.app.ui.common.TileGrid
import dev.imagh.pft.app.ui.common.selectionRing
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.budget.Budget
import dev.imagh.pft.budget.BudgetLists
import dev.imagh.pft.budget.CountingMode
import dev.imagh.pft.ledger.ids.BudgetId

/** The least width of one cell: three fit a 393dp phone, and a long name wraps to two lines. */
private val CELL_WIDTH = 110.dp

/** The least height of a cell, so a one-line cell is still a 48dp touch target. */
private val CELL_MIN_HEIGHT = 48.dp

/** Why a budget that is chosen but not on offer is still drawn. */
private enum class Kept {
    /** Archived since it was assigned. */
    ARCHIVED,

    /** Active, but its period does not contain the transaction's date, so it does not count there. */
    OUTSIDE,
}

/** A budget the picker draws: what it is called, and whether it is only there because it is already chosen. */
private class Cell(
    val budget: Budget,
    val kept: Kept?,
)

/**
 * The sheet that asks "which budgets does this expense count in?" (plan BD16): the transaction form's multi-select
 * over the MANUAL budgets it can be assigned to. It lives in `ui/transactions` because the form is its only
 * consumer (the budget form's category picker is `CategoryScopePicker`); it is stateless towards its consumer.
 *
 * - **What is offered.** [offered], exactly and in the order given (the active MANUAL budgets whose period contains
 *   the transaction's date; the ViewModel reads them from `BudgetService.assignable`), and only those. **The one
 *   exception** is a budget already in [selected]: it is still drawn, selected, and marked, so the user sees it,
 *   can remove it on purpose, and an edit cannot drop it silently. An archived one reads "Archived"; an active
 *   MANUAL one that is not on offer (the date moved outside its period) reads "Outside its dates, not counted".
 *   Kept budgets follow the offered ones, in the order of [lists]. A [selected] id that is no live budget (deleted
 *   since), or that counts by scope (which core never lets a transaction be assigned to), is not drawn but is
 *   handed back untouched by [onDone], so the picker never discards what it cannot show.
 * - **Layout.** A grid of cells, each the budget's name, with its marker under it, wrapping to two lines.
 * - **TalkBack.** The cells are one selectable group (a set of choices) and each is a checkbox-style selectable that
 *   speaks its name and marker once from its text; a chosen cell is announced as checked. The title is a heading.
 *   Each cell and Done are at least 48dp.
 * - **Choosing.** A tap toggles a cell and the sheet stays open. **Done** calls [onDone] once with the ids chosen
 *   (an empty set is valid), then slides the sheet out and calls [onDismiss]; taps on Done while it slides out are
 *   ignored. Dismissing without Done (Back, the scrim, a swipe down) calls [onDismiss] only.
 * - **Empty.** With nothing to show the sheet says so and has no Done.
 *
 * The consumer shows it with `if (open) BudgetPicker(...)`. It logs nothing: a budget's name is never logged.
 *
 * @param offered the budgets the transaction can be assigned to, in order.
 * @param lists every live budget, active and archived, so a chosen one that is not on offer can still be drawn.
 * @param selected the ids chosen now, kept and no-longer-existing ones included.
 * @param onDone called with the chosen ids when Done is tapped.
 * @param onDismiss called once when the sheet has closed, whether or not Done was tapped.
 */
@Composable
internal fun BudgetPicker(
    offered: List<Budget>,
    lists: BudgetLists,
    selected: Set<BudgetId>,
    onDone: (Set<BudgetId>) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PftBottomSheet(
        title = stringResource(R.string.budget_picker_title),
        onDismiss = onDismiss,
        modifier = modifier,
    ) { close ->
        val cells = cellsOf(offered, lists, selected)
        if (cells.isEmpty()) {
            EmptyState(stringResource(R.string.budget_picker_empty))
        } else {
            var chosen by remember { mutableStateOf(selected) }
            var finished by remember { mutableStateOf(false) }
            val spacing = PftTheme.spacing
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .selectableGroup()
                    .padding(horizontal = spacing.gutter),
            ) {
                TileGrid(cells, CELL_WIDTH) { cell ->
                    val id = cell.budget.meta.id
                    BudgetCell(cell, selected = id in chosen) { chosen = chosen.toggled(id) }
                }
            }
            Button(
                onClick = {
                    if (!finished) {
                        finished = true
                        onDone(chosen)
                        close()
                    }
                },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.gutter, vertical = spacing.md)
                        .heightIn(min = spacing.huge + spacing.sm),
            ) {
                Text(stringResource(R.string.budget_picker_done))
            }
        }
    }
}

/** This selection with [id] added, or removed if it was in it. */
private fun Set<BudgetId>.toggled(id: BudgetId): Set<BudgetId> = if (id in this) this - id else this + id

/** What to draw: the [offered] budgets, then the chosen MANUAL ones that are not on offer, marked by why. */
private fun cellsOf(
    offered: List<Budget>,
    lists: BudgetLists,
    selected: Set<BudgetId>,
): List<Cell> {
    val onOffer = offered.map { it.meta.id }.toSet()
    val kept =
        (lists.active + lists.archived)
            .filter { it.meta.id in selected && it.meta.id !in onOffer && it.countingMode == CountingMode.MANUAL }
            .map { Cell(it, if (it.meta.isArchived) Kept.ARCHIVED else Kept.OUTSIDE) }
    return offered.map { Cell(it, null) } + kept
}

@Composable
private fun BudgetCell(
    cell: Cell,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val spacing = PftTheme.spacing
    val shape = PftTheme.shapes.glyph
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = CELL_MIN_HEIGHT)
            .selectionRing(selected, shape)
            .clip(shape)
            .selectable(selected = selected, role = Role.Checkbox, onClick = onClick)
            .padding(horizontal = spacing.xs, vertical = spacing.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            cell.budget.name,
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        val marker =
            when (cell.kept) {
                Kept.ARCHIVED -> R.string.budget_picker_archived
                Kept.OUTSIDE -> R.string.budget_picker_outside
                null -> null
            }
        if (marker != null) {
            Text(
                stringResource(marker),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}
