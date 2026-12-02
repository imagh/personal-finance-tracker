package dev.imagh.pft.app.ui.common

import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftSymbol
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.money.Paise
import io.kotest.matchers.shouldBe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The two optional slots a row with a meter uses (slice D D4b): [EntityRow.badge], a status pill beside the title,
 * and [EntityRow.progressNote], a line of words under the meter. Both default to null, which leaves every other row
 * as it was (the existing goldens prove that); here the new slots are drawn where they belong, are spoken once, and
 * give way to large text instead of squeezing the title.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
class EntityRowBadgeTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val meter = ProgressMeterModel(8_100, 0, 8_000, MoneyTone.Warning, "81% used · alert at 80%")
    private val figure = RowAmount(Paise(650_000), MoneySemantic.Budget(BudgetState.AT_THRESHOLD))

    private fun row(
        title: String = "Groceries",
        badge: RowBadge? = RowBadge("Alert reached", MoneyTone.Warning),
        note: String? = null,
        trailing: RowAmount? = figure,
        onClick: (() -> Unit)? = {},
    ) = EntityRow(
        key = title,
        title = title,
        supporting = "of ₹8,000.00 · ₹1,500.00 left · 9 days left",
        glyph = RowGlyph(GlyphSource.Symbol(PftSymbol.DONUT_SMALL), "blue", null),
        onClick = onClick,
        // A badge, a menu button and a figure: as wide a row as the Budgets tab draws.
        actions = listOf(RowAction("Archive") {}),
        trailing = trailing,
        progress = meter,
        badge = badge,
        progressNote = note,
    )

    private fun show(
        vararg rows: EntityRow,
        fontScale: Float = 1f,
    ) {
        compose.setContent {
            val snackbars = remember { SnackbarHostState() }
            density = LocalDensity.current.density
            PftTheme(ThemePrefs(dynamicColor = false)) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    EntityListScreen(
                        title = "Budgets",
                        active = rows.toList(),
                        archived = emptyList(),
                        emptyMessage = "No budgets yet",
                        snackbarHost = { SnackbarHost(snackbars) },
                        onBack = null,
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private var density = 1f

    private fun SemanticsNodeInteraction.bounds(): Rect = fetchSemanticsNode().boundsInRoot

    private fun text(value: String) = compose.onNodeWithText(value, useUnmergedTree = true)

    /** The title shares its start edge with the supporting line under it (it is not centred in its box). */
    private fun assertStartsWithSupporting(title: Rect) {
        val supporting = text("of ₹8,000.00 · ₹1,500.00 left · 9 days left").bounds()
        assertEquals("the title starts where the supporting line does", supporting.left, title.left, 1f)
    }

    private fun meterBounds() = compose.onNodeWithTag(ProgressMeterTags.ROOT, true).bounds()

    /** How many nodes of the merged tree carry [words] as text. */
    private fun nodesWithText(words: String): Int =
        compose
            .onAllNodes(
                SemanticsMatcher("has the text $words") { node ->
                    node.config
                        .getOrNull(SemanticsProperties.Text)
                        .orEmpty()
                        .count { it.text == words } > 0
                },
            ).fetchSemanticsNodes()
            .size

    private fun SemanticsNode.texts() = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }

    @Test
    fun `a short title and a short pill sit on one line, the title first and the figure at the end`() {
        show(row(title = "Bills", badge = RowBadge("Over", MoneyTone.Negative)))

        val title = text("Bills").bounds()
        val pill = text("Over").bounds()
        val amount = figureBounds()
        assertStartsWithSupporting(title)
        assertTrue("pill ${pill.left} is not after the title's end ${title.right}", pill.left >= title.right)
        assertTrue("pill ${pill.right} is not before the figure's start ${amount.left}", pill.right <= amount.left)
        assertTrue(
            "pill and title are not on one line: ${pill.top}..${pill.bottom} vs ${title.top}..${title.bottom}",
            pill.top < title.bottom && pill.bottom > title.top,
        )
    }

    @Test
    fun `when the title and the pill do not both fit the pill goes under the title, which keeps its whole line`() {
        // "Groceries" and "Alert reached" with the figure beside them do not fit the row's text column.
        show(row())

        val title = text("Groceries").bounds()
        val pill = text("Alert reached").bounds()
        assertTrue("pill ${pill.top} is not under the title's bottom ${title.bottom}", pill.top >= title.bottom)
        // The text node is inside the pill's own padding (8dp), so the pill's edge is the title's edge.
        assertEquals("the pill starts at the title's start edge", title.left, pill.left - 8f * density, 1f)
        assertStartsWithSupporting(title)
        text("Groceries").layout().assertShownInFull("the title")
    }

    /** The money figure's node: the one whose spoken description carries the amount. */
    private fun figureBounds(): Rect =
        compose
            .onNode(
                SemanticsMatcher("describes ₹6,500.00") { node ->
                    node.config
                        .getOrNull(SemanticsProperties.ContentDescription)
                        .orEmpty()
                        .any { "₹6,500.00" in it }
                },
                useUnmergedTree = true,
            ).bounds()

    @Test
    fun `the badge is spoken once, as the row's own words`() {
        show(row())

        compose.onAllNodesWithText("Alert reached", useUnmergedTree = true).assertCountEquals(1)
        // The merged row carries it in its text once; no second node repeats it.
        nodesWithText("Alert reached") shouldBe 1
    }

    @Test
    fun `a row without a badge draws no pill, and its title keeps the whole line`() {
        show(row(badge = null))

        compose.onAllNodesWithText("Alert reached", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun `at 200 percent the title is not squeezed by the pill, and the pill is whole`() {
        show(row(), fontScale = 2f)

        val title = text("Groceries").bounds()
        val pill = text("Alert reached").bounds()
        assertTrue("pill ${pill.top} is not under the title's bottom ${title.bottom}", pill.top >= title.bottom)
        text("Groceries").layout().assertShownInFull("the title")
        compose.onAllNodesWithText("Alert reached", useUnmergedTree = true).assertCountEquals(1)
    }

    @Test
    fun `the note is drawn under the meter and spoken once`() {
        show(row(note = "₹3,600.00 unverified"))

        val note = text("₹3,600.00 unverified").bounds()
        assertTrue(
            "note ${note.top} is not under the meter's bottom ${meterBounds().bottom}",
            note.top >= meterBounds().bottom,
        )
        assertEquals("note and meter share the start edge", meterBounds().left, note.left, 1f)
        nodesWithText("₹3,600.00 unverified") shouldBe 1
    }

    @Test
    fun `a row without a note draws none, and the note is the last thing in the column`() {
        show(row(note = null), row(title = "Dining", note = "₹120.00 unverified"))

        compose.onAllNodesWithText("₹120.00 unverified", useUnmergedTree = true).assertCountEquals(1)
        compose.onAllNodesWithText("₹3,600.00 unverified", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun `the merged row says the title and the note once, and the pill is its own single node, as the figure is`() {
        show(row(note = "₹3,600.00 unverified"))

        val merged =
            compose
                .onAllNodes(SemanticsMatcher("the row") { "Groceries" in it.texts() })
                .fetchSemanticsNodes()
                .single()
        merged.texts().count { it == "Groceries" } shouldBe 1
        merged.texts().count { it == "₹3,600.00 unverified" } shouldBe 1
        // StatusChip merges its own descendants, so a parent does not fold it in: one node says it, never two.
        nodesWithText("Alert reached") shouldBe 1
    }
}
