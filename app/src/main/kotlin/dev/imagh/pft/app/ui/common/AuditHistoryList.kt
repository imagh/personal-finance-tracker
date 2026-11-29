package dev.imagh.pft.app.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import dev.imagh.pft.app.ui.theme.PftTheme

/**
 * A record's history as one [GroupedSection], one row per [HistoryEntry], in the order given (the caller sorts; a
 * detail screen passes newest first). The block draws no heading (the screen owns it) and, for an empty list, no
 * row.
 *
 * - **Spoken once.** Each row is one node whose description reads title, time, byline and then the changes; the
 *   visible text is hidden from the accessibility tree so nothing is read twice.
 * - **Text.** Drawn on the island, so each piece sets its own `onSurface` or `onSurfaceVariant` colour.
 *
 * Named consumers: the transaction detail (slice C), then the loan, goal, budget and recurring details.
 *
 * @param entries the history, in display order.
 */
@Composable
fun AuditHistoryList(
    entries: List<HistoryEntry>,
    modifier: Modifier = Modifier,
) {
    if (entries.isEmpty()) return
    GroupedSection(modifier) {
        entries.forEach { entry -> row { HistoryRow(entry) } }
    }
}

@Composable
private fun HistoryRow(entry: HistoryEntry) {
    val spacing = PftTheme.spacing
    val spoken = (listOf(entry.title, entry.time, entry.byline) + entry.changes).joinToString(", ")
    Column(
        Modifier
            .padding(horizontal = spacing.lg, vertical = spacing.md)
            .clearAndSetSemantics { contentDescription = spoken },
    ) {
        Text(entry.title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleSmall)
        entry.changes.forEach { change ->
            Text(
                change,
                Modifier.padding(top = spacing.xs),
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Text(
            entry.byline,
            Modifier.padding(top = spacing.xs),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
        Text(entry.time, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
}
