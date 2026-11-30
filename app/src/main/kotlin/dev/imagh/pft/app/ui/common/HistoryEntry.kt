package dev.imagh.pft.app.ui.common

import androidx.compose.runtime.Immutable

/**
 * One line of a record's history, **already resolved to text** (slice C D10): the screen's mapper turned the audit
 * rows into words, so this block never sees an id, an enum or an audit row.
 *
 * @property title what happened ("Edited", "Created", "Item 3 removed").
 * @property changes what changed, one line each ("Amount ₹200.00 → ₹250.00"); empty for an entry with no detail.
 * @property byline who did it and where ("by Akash on Pixel").
 * @property time when, already formatted in the user's zone.
 */
@Immutable
data class HistoryEntry(
    val title: String,
    val changes: List<String>,
    val byline: String,
    val time: String,
)
