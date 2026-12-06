package dev.imagh.pft.app.ui.budgets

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
import dev.imagh.pft.app.ui.common.CategoryGlyph
import dev.imagh.pft.app.ui.common.EmptyState
import dev.imagh.pft.app.ui.common.PftBottomSheet
import dev.imagh.pft.app.ui.common.TileGrid
import dev.imagh.pft.app.ui.common.selectionRing
import dev.imagh.pft.app.ui.common.toGlyphSource
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.ledger.category.Category
import dev.imagh.pft.ledger.category.CategoryLists
import dev.imagh.pft.ledger.ids.CategoryId

/** The least width of one cell: four fit a 393dp phone, and a long name wraps to two lines. */
private val CELL_WIDTH = 88.dp

/** The least height of a cell, so a one-line cell is still a 48dp touch target. */
private val CELL_MIN_HEIGHT = 48.dp

/**
 * The sheet that asks "which categories does this budget count?" (plan BD12): a **multi-select** over top-level
 * categories **and** sub-categories, built on [PftBottomSheet] and stateless towards its consumer. It lives in
 * `ui/budgets` because the budget form is its only consumer (the transaction form's picker chooses one category
 * and the filter sheet's offers top-level ones only); it is not shared.
 *
 * - **What is offered.** Every active category in core's order (each top-level category, then its own
 *   sub-categories), and **only** those. **The one exception** is an archived category that is already in
 *   [selected] (the budget counts it): it is still drawn, selected and marked "Archived", after its parent when
 *   the parent is drawn, so the user sees it and can remove it on purpose; an edit cannot drop it silently. No
 *   other archived category is offered. A [selected] id that is no category any more (deleted since) is not drawn
 *   but is handed back untouched by [onDone], so the picker never discards what it cannot show.
 * - **Layout.** A grid of [CategoryGlyph] badges with the name under each. A top-level category and its
 *   sub-categories form one group that starts on a new row; a sub-category's second line, "Under <parent>", tells
 *   two same-named sub-categories apart.
 * - **TalkBack.** The cells are one selectable group and each is a checkbox-style selectable. The badge is
 *   decorative, so a cell speaks its name once from its text ("Snacks", "Under Food", "Archived" where that
 *   applies), and a chosen cell is announced as checked. The title is a heading. Each cell and Done are at least
 *   48dp.
 * - **Choosing.** A tap toggles a cell and the sheet stays open. **Done** calls [onDone] once with the ids chosen
 *   (an empty set is valid), then slides the sheet out and calls [onDismiss]; taps on Done while it slides out
 *   are ignored. Dismissing without Done (Back, the scrim, a swipe down) calls [onDismiss] only.
 * - **Empty.** With nothing to offer the sheet says so and has no Done.
 *
 * The consumer shows it with `if (open) CategoryScopePicker(...)`. It logs nothing: a category's name is never
 * logged.
 *
 * @param categories the expense categories: [CategoryLists.active] is offered, [CategoryLists.archived] only where
 *   chosen already.
 * @param selected the ids chosen now, archived and no-longer-existing ones included.
 * @param onDone called with the chosen ids when Done is tapped.
 * @param onDismiss called once when the sheet has closed, whether or not Done was tapped.
 */
@Composable
fun CategoryScopePicker(
    categories: CategoryLists,
    selected: Set<CategoryId>,
    onDone: (Set<CategoryId>) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PftBottomSheet(
        title = stringResource(R.string.category_scope_title),
        onDismiss = onDismiss,
        modifier = modifier,
    ) { close ->
        val shown = categories.active + categories.archived.filter { it.meta.id in selected }
        if (shown.isEmpty()) {
            EmptyState(stringResource(R.string.category_picker_empty))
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
                val names = (categories.active + categories.archived).associate { it.meta.id to it.name }
                val archivedIds = categories.archived.map { it.meta.id }.toSet()
                shown.groups().forEach { group ->
                    TileGrid(group, CELL_WIDTH) { category ->
                        val id = category.meta.id
                        val parentName = category.parentId?.let(names::get)
                        ScopeCell(category, parentName, archived = id in archivedIds, selected = id in chosen) {
                            chosen = if (id in chosen) chosen - id else chosen + id
                        }
                    }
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
                Text(stringResource(R.string.category_scope_done))
            }
        }
    }
}

/**
 * The grids to draw, in order: one per category that has no drawn parent (a top-level one, or a sub-category whose
 * parent is not drawn), holding it and its drawn children, so a sub-category sits next to its parent.
 */
private fun List<Category>.groups(): List<List<Category>> {
    val drawn = map { it.meta.id }.toSet()
    val childrenOf = filter { it.parentId in drawn }.groupBy { it.parentId }
    return filter { it.parentId !in drawn }.map { top -> listOf(top) + childrenOf[top.meta.id].orEmpty() }
}

@Composable
private fun ScopeCell(
    category: Category,
    parentName: String?,
    archived: Boolean,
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
        // Decorative: the text below says the name, so the badge must not say it again.
        CategoryGlyph(category.iconKey.toGlyphSource(category.name), name = null, colourKey = category.colour.key)
        Text(
            category.name,
            modifier = Modifier.padding(top = spacing.xs),
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (parentName != null) {
            Text(
                stringResource(R.string.category_under_parent, parentName),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (archived) {
            Text(
                stringResource(R.string.category_scope_archived),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}
