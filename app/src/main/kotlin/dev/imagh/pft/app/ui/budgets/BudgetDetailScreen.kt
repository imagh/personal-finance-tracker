package dev.imagh.pft.app.ui.budgets

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.common.BottomActionBar
import dev.imagh.pft.app.ui.common.BottomBarAction
import dev.imagh.pft.app.ui.common.CollapsingHeaderScaffold
import dev.imagh.pft.app.ui.common.HeaderIconButton
import dev.imagh.pft.app.ui.common.HeaderPeriod
import dev.imagh.pft.app.ui.common.HeaderStyle
import dev.imagh.pft.app.ui.common.MoneySemantic
import dev.imagh.pft.app.ui.common.MoneySize
import dev.imagh.pft.app.ui.common.MoneyText
import dev.imagh.pft.app.ui.theme.PftSymbol
import dev.imagh.pft.budget.BudgetDetail
import dev.imagh.pft.budget.BudgetSettingKeys

/**
 * One budget in one period, drawn from [state] alone (slice D D4d, plan BD11).
 *
 * - **Header.** A dashboard header on the plain canvas: the budget's name, the period under it, the **spent** figure
 *   as the hero in the status tone and "of ₹8,000.00 · ₹1,500.00 left" (or "over by") as its caption. A repeating
 *   budget has the period stepper at the end of the caption row (and a sideways swipe on the header does the same);
 *   its chevron is **disabled** at the ends (the first period; the current one) rather than hidden. A fixed-range or
 *   no-end budget has one period, so it draws **no stepper and its swipe does nothing**.
 * - **Body.** The meter with its "Alert reached" or "Over" pill and the unverified amount in words (only when there
 *   is some); the facts (period, covers, alert level, daily pace when there is one); "Past periods" (repeating
 *   budgets, each row opens that period); and the expenses that count, grouped by day, each at the **counted** amount
 *   with "of ₹2,000.00" when only part of it counts, so the list adds up to the hero.
 * - **Actions.** An active budget has Archive and Edit in the bottom bar and "Show on Home" or "Remove from Home" in
 *   the overflow (disabled with "Up to 6 budgets on Home" when six are pinned); an archived one offers **Unarchive
 *   only**, and no Home item.
 *
 * @param state what to show; nothing is drawn but the header until [BudgetDetailUiState.loaded].
 * @param actions what the screen can do.
 * @param snackbarHost the host the route shows its messages on.
 */
@Composable
internal fun BudgetDetailScreen(
    state: BudgetDetailUiState,
    actions: BudgetDetailActions,
    snackbarHost: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    val detail = state.detail
    val today = state.today
    val texts = budgetTexts()
    val words = detailWords()
    val subtitle = detail?.let { BudgetDetailMapper.subtitle(it.progress.period, words) }
    val caption =
        if (detail != null &&
            today != null
        ) {
            BudgetDetailMapper.caption(detail.progress, today, texts)
        } else {
            null
        }
    CollapsingHeaderScaffold(
        title = detail?.budget?.name ?: stringResource(R.string.budget_detail_title),
        modifier = modifier,
        style = HeaderStyle.Dashboard,
        subtitle = subtitle,
        hero = detail?.let { { MoneyText(it.progress.spent, spentSemantic(it), size = MoneySize.Hero) } },
        heroCaption = caption,
        period = detail?.takeIf { it.budget.periodType.repeats }?.let { stepper(it, actions) },
        actions = { DetailHeaderActions(state, actions) },
        bottomBar = detail?.let { { DetailBottomBar(it, actions) } },
        snackbarHost = { SnackbarHost(snackbarHost) },
    ) {
        detailBody(state, actions, texts, words)
    }
}

private fun spentSemantic(detail: BudgetDetail) = MoneySemantic.Budget(BudgetRowMapper.state(detail.progress.status))

private fun stepper(
    detail: BudgetDetail,
    actions: BudgetDetailActions,
) = HeaderPeriod(
    onPrevious = { actions.onStep(PeriodStep.Previous) },
    onNext = { actions.onStep(PeriodStep.Next) },
    canPrevious = detail.canPrevious,
    canNext = detail.canNext,
)

/** Back at the start, and for an active budget the overflow with the Home pin at the end. */
@Composable
private fun RowScope.DetailHeaderActions(
    state: BudgetDetailUiState,
    actions: BudgetDetailActions,
) {
    HeaderIconButton(PftSymbol.BACK, stringResource(R.string.form_back), actions.onBack)
    val active =
        state.detail
            ?.budget
            ?.meta
            ?.isArchived == false
    if (!active) return
    Spacer(Modifier.weight(1f))
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    Box {
        HeaderIconButton(
            PftSymbol.OVERFLOW,
            stringResource(R.string.budget_detail_more_options),
            onClick = { menuOpen = true },
        )
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            val blocked = !state.pinned && state.homeFull
            DropdownMenuItem(
                text = { PinItemText(state.pinned, blocked) },
                enabled = !blocked,
                onClick = {
                    menuOpen = false
                    actions.onShowOnHome(!state.pinned)
                },
            )
        }
    }
}

/** "Show on Home" or "Remove from Home", with the reason under it when it is disabled. */
@Composable
private fun PinItemText(
    pinned: Boolean,
    blocked: Boolean,
) {
    Column {
        Text(
            stringResource(
                if (pinned) R.string.budget_detail_remove_from_home else R.string.budget_detail_show_on_home,
            ),
        )
        if (blocked) {
            Text(
                stringResource(R.string.budget_detail_home_full, BudgetSettingKeys.MAX_HOME_BUDGETS),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/** An active budget: Archive and (when the screen can open the form) Edit; an archived one: Unarchive only. */
@Composable
private fun DetailBottomBar(
    detail: BudgetDetail,
    actions: BudgetDetailActions,
) {
    if (detail.budget.meta.isArchived) {
        BottomActionBar(
            BottomBarAction(stringResource(R.string.entity_action_unarchive), onClick = actions.onUnarchive),
        )
        return
    }
    val archive = BottomBarAction(stringResource(R.string.entity_action_archive), onClick = actions.onArchive)
    val edit = actions.onEdit
    if (edit == null) {
        BottomActionBar(archive)
    } else {
        BottomActionBar(
            BottomBarAction(stringResource(R.string.entity_action_edit), onClick = edit),
            secondary = archive,
        )
    }
}
