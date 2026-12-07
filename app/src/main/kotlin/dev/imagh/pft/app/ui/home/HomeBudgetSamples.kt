@file:Suppress("MagicNumber") // sample amounts are fake literals by definition

package dev.imagh.pft.app.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.PreviewLightDark
import dev.imagh.pft.app.ui.common.MoneyTone
import dev.imagh.pft.app.ui.common.ProgressMeterModel
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.money.Paise

private const val PAISE_PER_RUPEE = 100L

private fun meter(
    verified: Int,
    unverified: Int = 0,
) = ProgressMeterModel(verified, unverified, 8_000, MoneyTone.Neutral, "$verified basis points used")

/** Fake budget pages: under its alert level, at it, over its limit, and one with no end and some unverified spend. */
private val SampleBudgets =
    listOf(
        BudgetCardModel(
            BudgetId("b-1"),
            "Groceries · November",
            Paise(5_100 * PAISE_PER_RUPEE),
            "of ₹8,000.00",
            meter(6_375),
            "₹2,900.00 left · 5 days left",
            "Groceries, November",
        ),
        BudgetCardModel(
            BudgetId("b-2"),
            "Dining · November",
            Paise(6_500 * PAISE_PER_RUPEE),
            "of ₹8,000.00",
            meter(8_125),
            "₹1,500.00 left · 5 days left",
            "Dining, November",
        ),
        BudgetCardModel(
            BudgetId("b-3"),
            "Shopping · November",
            Paise(9_200 * PAISE_PER_RUPEE),
            "of ₹8,000.00",
            meter(11_500),
            "over by ₹1,200.00 · 5 days left",
            "Shopping, November",
        ),
        BudgetCardModel(
            BudgetId("b-4"),
            "Goa trip · no end, since 3 Nov",
            Paise(14_200 * PAISE_PER_RUPEE),
            "of ₹50,000.00",
            meter(2_480, unverified = 360),
            "₹35,800.00 left",
            "Goa trip, no end",
        ),
    )

/**
 * `BudgetHomeCard` with fake data, four times: a budget under its alert level, at it, over its limit, and one with no
 * end and some unverified spend (the hatched part of the bar). The debug catalogue and the preview show all four; the
 * goldens show them in two halves ([BudgetHomeCardUnderSamples], [BudgetHomeCardOverSamples]) to stay under the
 * large-file limit. Release builds drop it (R8; see `verifyReleaseShrink`).
 */
@Composable
internal fun BudgetHomeCardSamples() {
    Column(verticalArrangement = Arrangement.spacedBy(PftTheme.spacing.xl)) {
        SampleBudgets.forEach { BudgetHomeCard(it, onOpen = {}) }
    }
}

/** The first half of [BudgetHomeCardSamples]: a budget under its alert level and one at it (golden source). */
@Composable
internal fun BudgetHomeCardUnderSamples() {
    Column(verticalArrangement = Arrangement.spacedBy(PftTheme.spacing.xl)) {
        SampleBudgets.take(2).forEach { BudgetHomeCard(it, onOpen = {}) }
    }
}

/** The second half of [BudgetHomeCardSamples]: a budget over its limit and one with no end (golden source). */
@Composable
internal fun BudgetHomeCardOverSamples() {
    Column(verticalArrangement = Arrangement.spacedBy(PftTheme.spacing.xl)) {
        SampleBudgets.drop(2).forEach { BudgetHomeCard(it, onOpen = {}) }
    }
}

/**
 * `HomeCardPager` with fake data: "This month" first, then two budgets, with the dots under it. The single source for
 * the preview, the debug catalogue and the goldens. Release builds drop it (R8; see `verifyReleaseShrink`).
 */
@Composable
internal fun HomeCardPagerSamples() {
    HomeCardPager(SampleCard, SampleBudgets.take(2), onOpenBudget = {})
}

@PreviewLightDark
@Composable
internal fun BudgetHomeCardPreview() {
    PftTheme(ThemePrefs(dynamicColor = false)) { Surface(color = PftTheme.surfaces.canvas) { BudgetHomeCardSamples() } }
}

@PreviewLightDark
@Composable
internal fun HomeCardPagerPreview() {
    PftTheme(ThemePrefs(dynamicColor = false)) { Surface(color = PftTheme.surfaces.canvas) { HomeCardPagerSamples() } }
}
