@file:Suppress("MagicNumber") // sample amounts and shares are fake literals by definition

package dev.imagh.pft.app.ui.common

import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.PreviewLightDark
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.money.Paise

private fun sampleRow(
    title: String,
    supporting: String,
    spentRupees: Long,
    state: BudgetState,
    progress: ProgressMeterModel,
) = EntityRow(
    key = title,
    title = title,
    supporting = supporting,
    trailing = RowAmount(Paise(spentRupees * 100), MoneySemantic.Budget(state)),
    progress = progress,
)

// Budget-style rows with fake data: a title, "of ₹8,000.00 · ₹x left" (or "Over by"), the spent figure and a meter
// with the alert tick at 80%. The single source for the preview, the debug catalogue and the goldens.

/** 35% used, below the alert level. */
internal val MeterUnderRow =
    sampleRow(
        "Groceries",
        "of ₹8,000.00 · ₹5,200.00 left · 9 days left",
        2_800,
        BudgetState.UNDER,
        ProgressMeterModel(3_500, 0, 8_000, MoneyTone.Positive, "35% used, alert at 80%"),
    )

/** 82% used, past the alert level and under the limit. */
internal val MeterAtThresholdRow =
    sampleRow(
        "Dining out",
        "of ₹8,000.00 · ₹1,440.00 left · 9 days left",
        6_560,
        BudgetState.AT_THRESHOLD,
        ProgressMeterModel(8_200, 0, 8_000, MoneyTone.Warning, "82% used, alert at 80%"),
    )

/** 120% used: a full track. */
internal val MeterOverRow =
    sampleRow(
        "Travel",
        "Over by ₹1,600.00 · 9 days left",
        9_600,
        BudgetState.OVER,
        ProgressMeterModel(12_000, 0, 8_000, MoneyTone.Negative, "120% used, alert at 80%"),
    )

/** 50% verified plus 20% unverified (the hatched segment). */
internal val MeterUnverifiedRow =
    sampleRow(
        "Shopping",
        "of ₹8,000.00 · ₹2,400.00 left · 9 days left",
        5_600,
        BudgetState.UNDER,
        ProgressMeterModel(5_000, 2_000, 8_000, MoneyTone.Positive, "50% used, 20% unverified, alert at 80%"),
    )

/**
 * The four sample rows in one list section: under its alert level, at it, over the limit and with an unverified
 * (hatched) segment. Fake data only: the single source for the preview and the debug catalogue. Release builds drop
 * it (R8; see `verifyReleaseShrink`).
 */
@Composable
internal fun ProgressMeterSamples() {
    EntitySection(listOf(MeterUnderRow, MeterAtThresholdRow, MeterOverRow, MeterUnverifiedRow))
}

@PreviewLightDark
@Composable
internal fun ProgressMeterPreview() {
    PftTheme(ThemePrefs(dynamicColor = false)) {
        Surface(color = PftTheme.surfaces.canvas) { ProgressMeterSamples() }
    }
}
