package dev.imagh.pft.app.ui.common

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import dev.imagh.pft.app.ui.theme.PftTheme

/**
 * A row's title with its status pill: the pill sits **beside** the title when the title (at its natural width) and the
 * pill both fit in the width given, and **under** the title, at the start edge, when they do not. The pill therefore
 * never squeezes the title: a title keeps the whole line, and wraps only when it is longer than the line on its own.
 * Internal to `EntityListScreen` (its one consumer).
 */
@Composable
internal fun TitleWithBadge(
    title: String,
    badge: RowBadge,
    modifier: Modifier = Modifier,
) {
    val gap = PftTheme.spacing.sm
    val below = PftTheme.spacing.xs
    Layout(
        content = {
            Text(title)
            StatusChip(badge.label, badge.tone)
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val titlePlaceable = measurables[0].measure(loose)
        val chipPlaceable = measurables[1].measure(loose)
        val gapPx = gap.roundToPx()
        val belowPx = below.roundToPx()
        val beside = titlePlaceable.width + gapPx + chipPlaceable.width <= loose.maxWidth

        // Report the whole width offered when there is one: a layout smaller than the width its parent forced is
        // centred in it, which would push the title off the start edge it shares with the supporting line.
        fun widthFor(content: Int) = if (constraints.hasBoundedWidth) constraints.maxWidth else content
        if (beside) {
            val height = maxOf(titlePlaceable.height, chipPlaceable.height)
            layout(widthFor(titlePlaceable.width + gapPx + chipPlaceable.width), height) {
                titlePlaceable.placeRelative(0, (height - titlePlaceable.height) / 2)
                chipPlaceable.placeRelative(titlePlaceable.width + gapPx, (height - chipPlaceable.height) / 2)
            }
        } else {
            val height = titlePlaceable.height + belowPx + chipPlaceable.height
            layout(widthFor(maxOf(titlePlaceable.width, chipPlaceable.width)), height) {
                titlePlaceable.placeRelative(0, 0)
                chipPlaceable.placeRelative(0, titlePlaceable.height + belowPx)
            }
        }
    }
}
