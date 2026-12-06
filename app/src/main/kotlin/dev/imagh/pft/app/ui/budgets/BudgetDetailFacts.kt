package dev.imagh.pft.app.ui.budgets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import dev.imagh.pft.app.ui.common.GroupedSection
import dev.imagh.pft.app.ui.common.STACK_FONT_SCALE
import dev.imagh.pft.app.ui.theme.PftTheme

/**
 * The detail's facts as one grouped island of label-and-value rows (the period, what it covers, the alert level and,
 * when there is one, the daily pace). Each row is one merged node spoken as "label, value". Below a font scale of
 * [STACK_FONT_SCALE] the value sits at the end of the row; from it the value goes under its label, so a long value
 * ("No end, since 1 Dec 2026") is never squeezed.
 */
@Composable
internal fun BudgetFacts(facts: List<DetailFact>) {
    GroupedSection { facts.forEach { fact -> row { FactRow(fact) } } }
}

@Composable
private fun FactRow(fact: DetailFact) {
    val spacing = PftTheme.spacing
    val stacked = LocalDensity.current.fontScale >= STACK_FONT_SCALE
    val modifier =
        Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.lg, vertical = spacing.md)
            .semantics(mergeDescendants = true) {}
    val label = MaterialTheme.colorScheme.onSurfaceVariant
    val value = MaterialTheme.colorScheme.onSurface
    if (stacked) {
        Column(modifier) {
            Text(fact.label, color = label, style = MaterialTheme.typography.bodySmall)
            Text(fact.value, color = value, style = MaterialTheme.typography.bodyLarge)
        }
    } else {
        Row(
            modifier,
            horizontalArrangement = Arrangement.spacedBy(spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(fact.label, color = label, style = MaterialTheme.typography.bodyMedium)
            Text(
                fact.value,
                Modifier.weight(1f),
                color = value,
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.End,
            )
        }
    }
}
