package dev.imagh.pft.app.ui.transactions

import dev.imagh.pft.app.ui.transactions.KeypadKey.Backspace
import dev.imagh.pft.app.ui.transactions.KeypadKey.Digit
import dev.imagh.pft.app.ui.transactions.KeypadKey.Point
import dev.imagh.pft.money.Paise
import dev.imagh.pft.money.PaiseParser
import io.kotest.matchers.shouldBe
import org.junit.Test

/**
 * What the amount keypad's keys do to the typed text (slice C C6, Q5), as a pure function: the text always stays
 * something `PaiseParser` accepts, and a key that would break that changes nothing.
 */
class AmountKeypadInputTest {
    private fun type(
        vararg keys: KeypadKey,
        from: String = "",
    ): String = keys.fold(from) { text, key -> keypadPress(text, key) }

    private fun digits(text: String) = text.map { Digit(it - '0') }.toTypedArray()

    // --- Building an amount

    @Test
    fun `digits build a whole amount the parser accepts`() {
        val text = type(*digits("250"))

        text shouldBe "250"
        PaiseParser.parse(text) shouldBe Paise(25_000)
    }

    @Test
    fun `a point starts decimals and two decimal digits fit`() {
        val text = type(Digit(2), Digit(5), Point, Digit(5), Digit(0))

        text shouldBe "25.50"
        PaiseParser.parse(text) shouldBe Paise(2_550)
    }

    @Test
    fun `a point on an empty amount makes it 0 point`() {
        type(Point) shouldBe "0."
        type(Point, Digit(5)) shouldBe "0.5"
    }

    @Test
    fun `a trailing point is allowed while typing`() {
        type(Digit(7), Point) shouldBe "7."
    }

    // --- Refusals change nothing

    @Test
    fun `a third decimal digit is refused`() {
        type(Digit(1), Point, Digit(2), Digit(3), Digit(4)) shouldBe "1.23"
    }

    @Test
    fun `a second point is refused after digits and after decimals`() {
        type(Digit(1), Point, Point) shouldBe "1."
        type(Digit(1), Point, Digit(5), Point) shouldBe "1.5"
    }

    @Test
    fun `a digit that would pass the largest amount is refused, and the largest amount itself is allowed`() {
        val largest = "100000000000"
        type(*digits(largest)) shouldBe largest
        PaiseParser.parse(largest) shouldBe Paise.MAX_AMOUNT

        type(*digits(largest), Digit(0)) shouldBe largest
        type(*digits(largest), Point, Digit(1)) shouldBe "$largest."
        type(
            Digit(9),
            Digit(9),
            Digit(9),
            Digit(9),
            Digit(9),
            Digit(9),
            Digit(9),
            Digit(9),
            Digit(9),
            Digit(9),
            Digit(9),
            Digit(9),
        ) shouldBe
            "99999999999"
    }

    @Test
    fun `a leading zero is replaced by the next digit, never stacked`() {
        type(Digit(0), Digit(0)) shouldBe "0"
        type(Digit(0), Digit(5)) shouldBe "5"
        type(Digit(0), Point, Digit(0), Digit(5)) shouldBe "0.05"
    }

    // --- Backspace

    @Test
    fun `backspace removes the last character, down to empty, and does nothing on empty`() {
        type(Backspace, from = "") shouldBe ""
        type(Backspace, from = "250") shouldBe "25"
        type(Backspace, Backspace, Backspace, from = "250") shouldBe ""
        type(Backspace, from = "2.50") shouldBe "2.5"
        type(Backspace, Backspace, from = "2.50") shouldBe "2."
        type(Backspace, Backspace, Backspace, from = "2.50") shouldBe "2"
    }

    // --- A prefilled amount

    @Test
    fun `a prefilled amount with grouping commas is re-typed plain when a key is pressed`() {
        type(Backspace, from = "1,234.50") shouldBe "1234.5"
        type(Digit(7), from = "1,234") shouldBe "12347"
        type(Digit(7), from = "12,34,567.8") shouldBe "1234567.87"
    }

    @Test
    fun `a refused key leaves a prefilled amount exactly as it was`() {
        type(Digit(1), from = "1,234.50") shouldBe "1,234.50"
        type(Point, from = "1,234.50") shouldBe "1,234.50"
    }

    // --- The invariant

    @Test
    fun `every sequence of up to four keys leaves text that is empty or parses`() {
        val keys = listOf<KeypadKey>(Point, Backspace) + (0..9).map { Digit(it) }

        fun walk(
            text: String,
            depth: Int,
        ) {
            val parseable = text.isEmpty() || PaiseParser.parse(text.removeSuffix(".")) != null
            if (!parseable) throw AssertionError("a keypad produced unparseable text of length ${text.length}")
            if (depth > 0) keys.forEach { walk(keypadPress(text, it), depth - 1) }
        }

        walk("", 4)
    }
}
