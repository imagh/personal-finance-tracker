package dev.imagh.pft.app.ui.transactions

import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.app.ui.common.SelectField

/**
 * The transaction form's amount as a field the keypad types into (slice C C6, Q5): the look of the other form
 * fields, with the rupee sign drawn before the text, but **read-only and not a text input**, so the soft keyboard
 * never opens for it. Tapping it takes the focus, which is what opens the [AmountKeypad] (the form shows the keypad
 * while [onFocusChange] last reported true); another field taking the focus, or the form clearing it, closes it.
 *
 * - **TalkBack.** One button that says the label and the amount together ("Amount, ₹250"), with the error when
 *   there is one, like the other picker-backed fields ([SelectField]).
 * - **Errors.** [FieldState.error] is drawn under the field exactly as [dev.imagh.pft.app.ui.common.AmountField]
 *   draws it.
 * - **Focus.** [onFocusChange] is called with the field's focus (a field that leaves the screen loses it, so it
 *   reports false).
 *
 * @param label the field's name, "Amount".
 * @param state the typed text and the error to show.
 * @param onFocusChange called with true when the field takes the focus and false when it loses it.
 */
@Composable
internal fun KeypadAmountField(
    label: String,
    state: FieldState,
    onFocusChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val focus = remember { FocusRequester() }
    val latest by rememberUpdatedState(onFocusChange)
    SelectField(
        label = label,
        value = state.text,
        spoken = if (state.text.isBlank()) label else "$label, $RUPEE_SIGN${state.text}",
        trailing = null,
        onClick = { focus.requestFocus() },
        modifier = modifier,
        error = state.error,
        prefix = RUPEE_SIGN,
        // `focusable()`: a click target is not focusable in touch mode, and the focus is what the keypad follows.
        targetModifier = Modifier.onFocusChanged { latest(it.hasFocus) }.focusRequester(focus).focusable(),
    )
}
