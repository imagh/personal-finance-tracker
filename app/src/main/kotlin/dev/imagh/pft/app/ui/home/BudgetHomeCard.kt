package dev.imagh.pft.app.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.budgets.BudgetDetailMapper
import dev.imagh.pft.app.ui.budgets.detailWords
import dev.imagh.pft.app.ui.common.MoneySemantic
import dev.imagh.pft.app.ui.common.MoneySize
import dev.imagh.pft.app.ui.common.MoneyText
import dev.imagh.pft.app.ui.common.ProgressMeter
import dev.imagh.pft.app.ui.theme.PftTheme
import java.time.format.TextStyle

/**
 * One pinned budget as a page of Home's pager (plan D4f, BD17): the same surface and on-card colours as the month
 * card ([CardSurface]), with the budget's name and period, what has been spent as the hero, "of" its limit, the
 * [ProgressMeter] on the card and "left · days left" (or "over by"). Tapping it opens the budget.
 *
 * **Spoken as one.** The whole page is one node: [BudgetCardModel.description] is its only description, and its
 * parts (the hero's own "Expense, …", the meter's label) are cleared, so nothing is said twice. It is a button
 * ([onOpen]); [semantics] adds the page's position and its Next and Previous card actions.
 *
 * **Meaning is words, never colour.** Every text is solid `onCard` (never faded), the hero is neutral and the bar is
 * `onCard`: status is "left" or "over by", not red or amber (the money colours do not clear on the blue; see
 * [dev.imagh.pft.app.ui.common.cardMeterColors]).
 *
 * @param model what to show.
 * @param onOpen what tapping the page does.
 * @param fillHeight fill the height given, so every page of the pager is as tall as the tallest.
 * @param semantics more semantics for the page's node (its position and card actions), set with the description.
 */
@Composable
internal fun BudgetHomeCard(
    model: BudgetCardModel,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    fillHeight: Boolean = false,
    semantics: SemanticsPropertyReceiver.() -> Unit = {},
) {
    val onCard = PftTheme.brand.onCard
    val spacing = PftTheme.spacing
    val open = stringResource(R.string.home_budget_open)
    CardSurface(
        modifier,
        fillHeight,
        cardModifier =
            Modifier
                .clickable(onClickLabel = open, role = Role.Button, onClick = onOpen)
                .clearAndSetSemantics {
                    contentDescription = model.description
                    semantics()
                },
    ) {
        Text(model.title, color = onCard, style = MaterialTheme.typography.labelLarge)
        // Transfer is the sign-free, neutral semantic: the figure is what the budget counted, not "money out" with a
        // minus, and it must be neutral to be drawn in onCard. The page's own description is what is spoken.
        MoneyText(
            model.spent,
            MoneySemantic.Transfer,
            Modifier.padding(top = spacing.md),
            size = MoneySize.Hero,
            onColor = onCard,
            fadeDecimals = true,
        )
        Text(model.limit, color = onCard, style = MaterialTheme.typography.bodySmall)
        ProgressMeter(model.meter, Modifier.padding(top = spacing.md), onCard = true)
        Text(
            model.standing,
            color = onCard,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = spacing.xs),
        )
    }
}

/**
 * The words a budget page adds to the row's, in the current locale and rebuilt when it changes: the month's name, a
 * period as its dates (the budget detail's subtitle), "no end, since …" and the one spoken line.
 */
@Composable
internal fun budgetCardWords(): BudgetCardWords {
    val resources = LocalContext.current.resources
    val detail = detailWords()
    val locale = LocalConfiguration.current.locales[0]
    return remember(resources, detail, locale) {
        BudgetCardWords(
            monthName = { it.getDisplayName(TextStyle.FULL_STANDALONE, locale) },
            range = { BudgetDetailMapper.subtitle(it, detail) },
            noEndSince = { resources.getString(R.string.home_budget_no_end_since, it) },
            spoken = { name, period, spent, limit, percent, standing ->
                resources.getString(R.string.home_budget_spoken, name, period, spent, limit, percent, standing)
            },
        )
    }
}
