package dev.imagh.pft.app.ui.transactions

import dev.imagh.pft.money.PaiseParser

/** One key of the amount keypad. */
internal sealed interface KeypadKey {
    /** A digit key, 0 to 9. */
    data class Digit(
        val digit: Int,
    ) : KeypadKey {
        init {
            require(digit in 0..MAX_DIGIT) { "a digit key is 0 to 9" }
        }
    }

    /** The decimal point. */
    data object Point : KeypadKey

    /** Deletes the last character. */
    data object Backspace : KeypadKey
}

private const val MAX_DIGIT = 9
private const val POINT = '.'

/**
 * The amount text after [key] is pressed on [text] (slice C Q5): the keypad's whole behaviour, as a pure function.
 *
 * - **Always parseable.** The result is empty, or text `PaiseParser` accepts (a trailing point is allowed while
 *   typing: `"7."`). A press that would break that is **refused** and returns [text] exactly as it was: a third
 *   decimal digit, a second point, or a digit that would take the amount past the largest one (the parser's own
 *   limit, so the keypad and the save rule cannot disagree).
 * - **Plain text.** A prefilled amount reads `"1,234.50"` (grouping commas). A key that is accepted re-types the
 *   amount without the commas, because the parser accepts grouping only in a fixed shape that an appended or
 *   deleted digit would break. A refused key leaves the commas alone.
 * - **Leading zeros.** A lone `0` is replaced by the next digit, so `0` then `5` is `5`; `0` then `.` is `0.`.
 * - **Point first.** A point on an empty amount makes `0.`.
 * - **Backspace** deletes the last character and never refuses.
 */
internal fun keypadPress(
    text: String,
    key: KeypadKey,
): String {
    val plain = text.replace(",", "")
    return when (key) {
        KeypadKey.Backspace -> plain.dropLast(1)
        KeypadKey.Point -> if (POINT in plain) text else accepted(text, plain.ifEmpty { "0" } + POINT)
        is KeypadKey.Digit -> accepted(text, plain.takeUnless { it == "0" }.orEmpty() + key.digit)
    }
}

/** [candidate] if the parser would take it (a trailing point aside), else [old]: the refusal. */
private fun accepted(
    old: String,
    candidate: String,
): String = if (PaiseParser.parse(candidate.removeSuffix(POINT.toString())) != null) candidate else old
