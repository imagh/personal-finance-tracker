package dev.imagh.pft.app.ui.transactions

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.theme.PftSymbol
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.pressScale
import dev.imagh.pft.app.ui.transactions.KeypadKey.Backspace
import dev.imagh.pft.app.ui.transactions.KeypadKey.Digit
import dev.imagh.pft.app.ui.transactions.KeypadKey.Point

/** The keys in reading order: three to a row, the point, zero and backspace at the bottom (the phone dial pad). */
private val KEY_ROWS: List<List<KeypadKey>> =
    listOf("123", "456", "789", ".0<").map { row -> row.map(::keyOf) }

/** The key a layout character stands for: a digit, `.` the point, `<` backspace. */
private fun keyOf(layout: Char): KeypadKey =
    when (layout) {
        '.' -> Point
        '<' -> Backspace
        else -> Digit(layout - '0')
    }

/**
 * The amount keypad (slice C C6, Q5; design system §4): big keys for the transaction form's amount, in a 3 by 4
 * grid (1 to 9, then the point, 0 and backspace), in place of the soft keyboard. Each key reports a [KeypadKey]
 * through [onKey]; [keypadPress] turns that into the next text.
 *
 * - **Targets.** Every key is at least 56dp tall (the 48dp floor with room to spare) and shares the row's width, so
 *   it is far larger than 48dp across; it grows with the font scale.
 * - **Feedback.** A key shrinks a little while pressed (`pressScale`) and gives a light haptic tick when tapped.
 * - **TalkBack.** Each key is one button with its spoken name: the digit, "Decimal point" or "Backspace"; the
 *   drawn symbol is decorative.
 *
 * It holds no state and knows no form: the caller decides where the text goes. Local to `ui/transactions` until a
 * second screen needs a keypad.
 *
 * @param onKey called with the key tapped.
 */
@Composable
internal fun AmountKeypad(
    onKey: (KeypadKey) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = PftTheme.spacing
    Column(
        modifier
            .fillMaxWidth()
            .background(PftTheme.surfaces.canvas)
            .padding(horizontal = spacing.gutter, vertical = spacing.sm),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        KEY_ROWS.forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                row.forEach { key -> KeyButton(key, onKey, Modifier.weight(1f)) }
            }
        }
    }
}

/** One key: a rounded island with the digit, the point or the backspace symbol, spoken as one button. */
@Composable
private fun KeyButton(
    key: KeypadKey,
    onKey: (KeypadKey) -> Unit,
    modifier: Modifier,
) {
    val spacing = PftTheme.spacing
    val haptic = LocalHapticFeedback.current
    val spoken = spokenName(key)
    Box(
        modifier
            .heightIn(min = spacing.huge + spacing.sm)
            .pressScale()
            .clip(PftTheme.shapes.island)
            .background(PftTheme.surfaces.island)
            .clickable(role = Role.Button) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onKey(key)
            }.clearAndSetSemantics { contentDescription = spoken },
        contentAlignment = Alignment.Center,
    ) {
        val colour = MaterialTheme.colorScheme.onSurface
        when (key) {
            is Digit -> Text(key.digit.toString(), color = colour, style = MaterialTheme.typography.headlineSmall)
            Point -> Text(".", color = colour, style = MaterialTheme.typography.headlineSmall)
            Backspace -> Icon(painterResource(PftSymbol.BACKSPACE.res), contentDescription = null, tint = colour)
        }
    }
}

/** What a screen reader says for [key]. */
@Composable
private fun spokenName(key: KeypadKey): String =
    when (key) {
        is Digit -> key.digit.toString()
        Point -> stringResource(R.string.keypad_point)
        Backspace -> stringResource(R.string.keypad_backspace)
    }
