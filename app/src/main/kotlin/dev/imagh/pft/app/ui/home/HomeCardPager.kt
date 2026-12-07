package dev.imagh.pft.app.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.ledger.ids.BudgetId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private val DotSize = 6.dp
private val DotGap = 6.dp

/** The share of `onSurface` the dots that are not the current page are drawn with (a quiet mark beside the bright). */
private const val QUIET_DOT_ALPHA = 0.3f

/**
 * Home's card pager (plan D4f, BD17): page 0 is always "This month" ([BalanceCard]), then one [BudgetHomeCard] per
 * pinned budget, in pin order, with a row of dots under it. Only drawn when there is at least one budget; with none
 * Home draws the month card alone and there is no pager, no dots and no swipe.
 *
 * - **Equal height.** Every page is as tall as the tallest, whatever the font size: the pages are measured once,
 *   unplaced and with no semantics, to find it, and the pager is given exactly that height. So swiping never makes the
 *   rest of Home jump, and every page fills the same card.
 * - **Accessibility.** Each page names its position ("Card 2 of 3", as its state) and offers "Next card" and
 *   "Previous card" as custom actions (only the ones that lead somewhere), so a TalkBack user moves between pages
 *   without a swipe. The dots are decoration: they have no semantics, because the position is spoken with the page.
 * - **State.** The page is remembered across configuration changes. Pages are keyed (the month card, then each budget's
 *   id), so a budget that is unpinned meanwhile does not hand its place to its neighbour mid-swipe.
 *
 * @param month the month card's model (page 0).
 * @param budgets the pinned budgets' pages, in pin order; the caller draws no pager when this is empty.
 * @param onOpenBudget opens the budget of a tapped page.
 */
@Composable
internal fun HomeCardPager(
    month: BalanceCardModel,
    budgets: List<BudgetCardModel>,
    onOpenBudget: (BudgetId) -> Unit,
    modifier: Modifier = Modifier,
) {
    val count = 1 + budgets.size
    val state = rememberPagerState { count }
    val scope = rememberCoroutineScope()
    val keys = remember(budgets) { listOf<Any>(MONTH_KEY) + budgets.map { it.budgetId.value } }
    val page: @Composable (Int, Boolean) -> Unit = { index, fill ->
        val actions = pageActions(state, scope, index, count)
        if (index == 0) {
            Box(Modifier.semantics(properties = actions)) { BalanceCard(month, fillHeight = fill) }
        } else {
            val model = budgets[index - 1]
            BudgetHomeCard(
                model,
                onOpen = { onOpenBudget(model.budgetId) },
                fillHeight = fill,
                semantics = actions,
            )
        }
    }
    Column(modifier) {
        EqualHeightPager(state, count, keys, page)
        PageDots(count, state.currentPage)
    }
}

/** The key of the month page. */
private const val MONTH_KEY = "month"

/**
 * The semantics a page adds to its node: where it is ("Card 2 of 3") and the card actions that lead somewhere.
 * An action scrolls the pager's own [state], the same movement as a swipe.
 */
@Composable
private fun pageActions(
    state: PagerState,
    scope: CoroutineScope,
    index: Int,
    count: Int,
): SemanticsPropertyReceiver.() -> Unit {
    val position = stringResource(R.string.home_card_position, index + 1, count)
    val next = stringResource(R.string.home_card_next)
    val previous = stringResource(R.string.home_card_previous)
    return {
        testTag = HomeCardTags.page(index)
        stateDescription = position
        val moves = mutableListOf<CustomAccessibilityAction>()
        if (index < count - 1) moves += CustomAccessibilityAction(next) { scrollTo(state, scope, index + 1) }
        if (index > 0) moves += CustomAccessibilityAction(previous) { scrollTo(state, scope, index - 1) }
        customActions = moves
    }
}

/** Scrolls the pager to [page], the same movement as a swipe; true because the action was taken. */
private fun scrollTo(
    state: PagerState,
    scope: CoroutineScope,
    page: Int,
): Boolean {
    scope.launch { state.animateScrollToPage(page) }
    return true
}

/**
 * The pager with every page the height of the tallest. Each page is composed once more as a probe (unplaced, and with
 * its semantics cleared so a screen reader and a test never meet it) and measured at the width given; the pager is then
 * measured at exactly the tallest probe's height, so each real page can fill it.
 */
@Composable
private fun EqualHeightPager(
    state: PagerState,
    count: Int,
    keys: List<Any>,
    page: @Composable (index: Int, fill: Boolean) -> Unit,
) {
    Layout(
        content = {
            repeat(count) { index -> Box(Modifier.clearAndSetSemantics {}) { page(index, false) } }
            HorizontalPager(state, Modifier.testTag(HomeCardTags.PAGER), key = { keys[it] }) { page(it, true) }
        },
    ) { measurables, constraints ->
        val probes = measurables.take(count)
        val loose = constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity)
        val tallest = probes.maxOf { it.measure(loose).height }
        val pager = measurables.last().measure(constraints.copy(minHeight = tallest, maxHeight = tallest))
        layout(pager.width, pager.height) { pager.placeRelative(0, 0) }
    }
}

/** One dot per page, the current one bright: decoration, since the page says its own position. */
@Composable
private fun PageDots(
    count: Int,
    current: Int,
) {
    val colour = MaterialTheme.colorScheme.onSurface
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = PftTheme.spacing.md)
            .testTag(HomeCardTags.INDICATOR)
            .clearAndSetSemantics {},
        horizontalArrangement = Arrangement.spacedBy(DotGap, Alignment.CenterHorizontally),
    ) {
        repeat(count) { index ->
            val fill = if (index == current) colour else colour.copy(alpha = QUIET_DOT_ALPHA)
            Box(Modifier.size(DotSize).clip(CircleShape).background(fill))
        }
    }
}
