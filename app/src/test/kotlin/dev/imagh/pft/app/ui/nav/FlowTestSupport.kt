package dev.imagh.pft.app.ui.nav

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso
import dev.imagh.pft.app.data.PftDatabase
import dev.imagh.pft.app.testing.awaitMain

/** The number of rows in [table], read straight from the database (the persisted outcome, not a mock). */
internal fun PftDatabase.rowCount(table: String): Long =
    openHelper.readableDatabase.query("SELECT COUNT(*) FROM $table").use { cursor ->
        cursor.moveToFirst()
        cursor.getLong(0)
    }

/** Home's "Recent transactions" heading: on screen exactly when Home has been drawn after its first read. */
internal const val HOME_MARKER = "Recent transactions"

/**
 * True once Home is on screen **and** its first read has finished: `HomeViewModel` draws nothing, greeting
 * ("Good morning" and its siblings) included, until the identity, the month's totals and the recent entries have
 * all been read, in one update. A test that tore the database down on seeing the heading alone could close the
 * connection pool under an in-flight read, and the error would surface in the next test.
 *
 * It says nothing about a **later** read: Home reads again on every resume after the first, and its old state stays
 * on screen meanwhile. A test that comes back to Home must wait for something its own write changed.
 */
internal fun SemanticsNodeInteractionsProvider.homeLoaded(): Boolean =
    onAllNodesWithText(HOME_MARKER).fetchSemanticsNodes().isNotEmpty() &&
        onAllNodesWithText("Good ", substring = true).fetchSemanticsNodes().isNotEmpty()

/** Waits (driving the main looper, no sleeps beyond [awaitMain]'s) until [homeLoaded]. */
internal fun ComposeTestRule.awaitHomeLoaded() =
    awaitMain {
        waitForIdle()
        homeLoaded()
    }

/**
 * True once the More tab's root is on screen **and** its attribution subtitle ("<name> · <phone>") has
 * loaded: `MoreViewModel` reads the identity after the rows are drawn, so the same teardown race as
 * [homeLoaded] applies. The "Categories" and "Tags" rows are More's own; a " · " text appears only once
 * the identity read has finished.
 */
internal fun SemanticsNodeInteractionsProvider.moreLoaded(): Boolean =
    onAllNodesWithText("Categories").fetchSemanticsNodes().isNotEmpty() &&
        onAllNodesWithText("Tags").fetchSemanticsNodes().isNotEmpty() &&
        onAllNodesWithText(" · ", substring = true).fetchSemanticsNodes().isNotEmpty()

/** Waits until [moreLoaded]. */
internal fun ComposeTestRule.awaitMoreLoaded() =
    awaitMain {
        waitForIdle()
        moreLoaded()
    }

/** Taps the More tab and waits until More's identity read has finished (see [moreLoaded]). */
internal fun ComposeTestRule.openMore() {
    tab("More").performClick()
    awaitMoreLoaded()
}

/** The text a transaction detail shows once its read has finished (who added it and where from); manual entries. */
internal const val DETAIL_MARKER = "Added by Akash on Pixel · Entered by hand"

/** From an open transaction detail: taps Edit and waits for the form's title ("Edit entry" unless [formTitle]). */
internal fun ComposeTestRule.editFromDetail(formTitle: String = "Edit entry") {
    awaitMain {
        waitForIdle()
        onAllNodesWithText(DETAIL_MARKER).fetchSemanticsNodes().isNotEmpty()
    }
    onNodeWithText("Edit").performClick()
    awaitMain {
        waitForIdle()
        onAllNodesWithText(formTitle).fetchSemanticsNodes().isNotEmpty()
    }
}

/** From a transaction detail (shown again after a form saved): waits for it to have read, then taps Back. */
internal fun ComposeTestRule.leaveDetail() {
    awaitMain {
        waitForIdle()
        onAllNodesWithText(DETAIL_MARKER).fetchSemanticsNodes().isNotEmpty()
    }
    onNodeWithContentDescription("Back").performClick()
}

/** Matches the tab bar's tabs (`Role.Tab`). */
internal val isTab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

/** The tab named [label]: the active one speaks its visible text, an inactive one its content description. */
internal fun SemanticsNodeInteractionsProvider.tab(label: String): SemanticsNodeInteraction =
    onNode(isTab and (hasText(label) or hasContentDescription(label)))

/** How many tabs the bar shows right now (zero when it is hidden). */
internal fun SemanticsNodeInteractionsProvider.tabCount(): Int = onAllNodes(isTab).fetchSemanticsNodes().size

/** The labels of every tab, left to right, as TalkBack would speak them. */
internal fun SemanticsNodeInteractionsProvider.tabLabels(): List<String> =
    onAllNodes(isTab)
        .fetchSemanticsNodes()
        .sortedBy { it.boundsInRoot.left }
        .map { it.spokenName() }

/** The labels of the tabs that are selected, as TalkBack would speak them. */
internal fun SemanticsNodeInteractionsProvider.selectedTabs(): List<String> =
    onAllNodes(isTab)
        .fetchSemanticsNodes()
        .filter { it.config.getOrNull(SemanticsProperties.Selected) == true }
        .map { it.spokenName() }

private fun SemanticsNode.spokenName(): String =
    (
        config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
    ).single()

// --- The transaction form's amount (slice C C6): a read-only field that opens the keypad, never the soft keyboard

/** The form's amount field: one button that speaks "Amount", then the typed text once there is some. */
internal fun SemanticsNodeInteractionsProvider.amountField() = onNodeWithContentDescription("Amount", substring = true)

/** True once the form's amount field is on screen. */
internal fun SemanticsNodeInteractionsProvider.hasAmountField(): Boolean =
    onAllNodesWithContentDescription("Amount", substring = true).fetchSemanticsNodes().isNotEmpty()

/** Waits until the transaction form's amount field is drawn (the form draws nothing until it has loaded). */
internal fun ComposeTestRule.awaitAmountField() =
    awaitMain {
        waitForIdle()
        hasAmountField()
    }

/** The error the amount field reports, or null. */
internal fun SemanticsNodeInteractionsProvider.amountError(): String? =
    amountField().fetchSemanticsNode().config.getOrNull(SemanticsProperties.Error)

private fun SemanticsNodeInteractionsProvider.tapKey(character: Char) {
    val name = if (character == '.') "Decimal point" else character.toString()
    onNodeWithContentDescription(name).performClick()
}

/**
 * Types [amount] on the keypad: taps the amount field to open it, taps each character, then presses Back, which
 * closes the keypad first (so the rest of the form is in view again).
 */
internal fun ComposeTestRule.typeAmount(amount: String) {
    amountField().performClick()
    waitForIdle()
    amount.forEach { tapKey(it) }
    waitForIdle()
    Espresso.pressBack()
    waitForIdle()
}

/** Replaces the amount [old] (as the field holds it, e.g. "250.00") with [new]: backspace over it, then type. */
internal fun ComposeTestRule.retypeAmount(
    old: String,
    new: String,
) {
    amountField().performClick()
    waitForIdle()
    repeat(old.length) { onNodeWithContentDescription("Backspace").performClick() }
    new.forEach { tapKey(it) }
    waitForIdle()
    Espresso.pressBack()
    waitForIdle()
}
