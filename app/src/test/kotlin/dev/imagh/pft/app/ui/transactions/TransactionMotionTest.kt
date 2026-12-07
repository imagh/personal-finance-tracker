@file:OptIn(ExperimentalSharedTransitionApi::class)

package dev.imagh.pft.app.ui.transactions

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.common.RowAction
import dev.imagh.pft.app.ui.nav.LocalSharedBoundsTransform
import dev.imagh.pft.app.ui.nav.SharedElementHost
import dev.imagh.pft.app.ui.nav.SharedElements
import dev.imagh.pft.app.ui.nav.SharedScreen
import dev.imagh.pft.app.ui.theme.PftMotion
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.app.ui.transactions.EntryFixtures.groceries
import dev.imagh.pft.app.ui.transactions.EntryFixtures.line
import dev.imagh.pft.app.ui.transactions.EntryFixtures.names
import dev.imagh.pft.app.ui.transactions.EntryFixtures.single
import dev.imagh.pft.app.ui.transactions.EntryFixtures.txn
import dev.imagh.pft.ledger.query.MonthSpan
import dev.imagh.pft.ledger.query.Totals
import dev.imagh.pft.money.Paise
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.YearMonth

/**
 * The motion of the Transactions tab (slice C C6), at the real call sites: the add button grows into the
 * new-transaction form, a row grows into its detail, and a day removed from the list fades out instead of
 * vanishing; with reduced motion on ([PftMotion.reducedMotion]) none of it runs and the screens just appear. The
 * mechanism itself is `SharedElementsTest`; the clock is driven by hand and nothing waits. A day sliding into place is
 * read from its bounds; a shared element, which is laid out at its final place while it is drawn moving, from the two
 * rectangles its transition is asked to animate between.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
class TransactionMotionTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val animated = mutableListOf<Pair<Rect, Rect>>()
    private val fullHeight = 851f * 3f
    private var second by mutableStateOf(false)
    private var state by mutableStateOf(tab("g-1"))

    /** The month with one entry on each day given: "g-1" is today (15 Nov), "g-2" yesterday (14 Nov). */
    private fun tab(vararg ids: String) =
        TransactionsUiState(
            month = YearMonth.of(2026, 11),
            span = MonthSpan(YearMonth.of(2026, 9), YearMonth.of(2026, 11)),
            today = LocalDate.of(2026, 11, 15),
            days =
                ids.map { id ->
                    DayEntries(
                        LocalDate.of(2026, 11, if (id == "g-1") 15 else 14),
                        listOf(
                            single(
                                txn(id, amount = 48_600, title = "Big Basket"),
                                line(id, amount = 48_600, category = groceries),
                            ),
                        ),
                        Paise(-48_600),
                    )
                },
            totals = Totals(expense = Paise(48_600), income = Paise.ZERO),
            names = names,
            loaded = true,
        )

    private fun reduceMotion(reduced: Boolean) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Settings.Global.putFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            if (reduced) 0f else 1f,
        )
    }

    /** Frames of about 16 ms, with recomposition run between them, as a display would. */
    private fun frames(count: Int) =
        repeat(count) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        }

    private val editActions =
        TransactionEditActions({}, { _, _ -> }, {}, TransactionPickActions({}, {}, {}, {}, {}), {})

    private val editState =
        TransactionEditUiState(loaded = true, names = names, date = LocalDate.of(2026, 11, 15))

    private fun detailState() =
        TransactionDetailUiState(
            loaded = true,
            detail = TransactionDetail(txn("g-1", title = "Big Basket"), listOf(line("g-1")), null),
            names = names,
        )

    @Composable
    private fun tabScreen(fab: Boolean = true) {
        TransactionsScreen(
            state,
            onSelectMonth = {},
            onPreviousMonth = {},
            onNextMonth = {},
            add = if (fab) RowAction("Add transaction") {} else null,
            onOpen = {},
        )
    }

    private val watcher =
        BoundsTransform { initial, target ->
            animated += initial to target
            PftMotion.gentleBounds
        }

    /** The tab and a second screen that grows out of it, switched by [second] with the container fade. */
    private fun showTabAnd(
        next: @Composable () -> Unit,
        fab: Boolean = true,
    ) {
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                CompositionLocalProvider(LocalSharedBoundsTransform provides watcher) {
                    SharedElementHost {
                        AnimatedContent(
                            second,
                            transitionSpec = {
                                (PftMotion.containerEnter togetherWith PftMotion.containerExit).using(
                                    null,
                                )
                            },
                            label = "test",
                        ) { showSecond ->
                            SharedScreen { if (showSecond) next() else tabScreen(fab) }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
    }

    // --- FAB to add. A shared element is laid out at its final place while it is drawn moving, so the tests watch
    // --- the two rectangles its transition is asked to animate between (`LocalSharedBoundsTransform`).

    private val addForm: @Composable () -> Unit = {
        TransactionEditScreen(editState, editActions, onBack = {}, sharedKey = SharedElements.ADD)
    }

    private fun assertGrewFromASmallerRectangleToTheFullScreen() {
        val (initial, target) = animated.first()
        assertTrue(
            "the transition started from ${initial.height} px tall, not from a small element",
            initial.height < 300f,
        )
        assertEquals(fullHeight, target.height, 2f)
    }

    @Test
    fun `the add form grows out of the add button`() {
        showTabAnd(addForm)

        second = true
        frames(10)

        assertGrewFromASmallerRectangleToTheFullScreen()
    }

    @Test
    fun `with reduced motion the add form is no shared element`() {
        reduceMotion(true)
        showTabAnd(addForm)

        second = true
        frames(10)

        assertEquals(emptyList<Pair<Rect, Rect>>(), animated)
    }

    @Test
    fun `an add form without the add button's key is no shared element`() {
        showTabAnd({ TransactionEditScreen(editState, editActions, onBack = {}) })

        second = true
        frames(10)

        assertEquals(emptyList<Pair<Rect, Rect>>(), animated)
    }

    // --- Row to detail

    private fun detail(key: String): @Composable () -> Unit =
        {
            TransactionDetailScreen(
                detailState(),
                DetailActions({}, {}, {}, {}, {}),
                sharedKey = SharedElements.transaction(key),
            )
        }

    @Test
    fun `the detail grows out of its row`() {
        showTabAnd(detail("g-1"), fab = false)

        second = true
        frames(10)

        assertGrewFromASmallerRectangleToTheFullScreen()
    }

    @Test
    fun `with reduced motion the detail is no shared element`() {
        reduceMotion(true)
        showTabAnd(detail("g-1"), fab = false)

        second = true
        frames(10)

        assertEquals(emptyList<Pair<Rect, Rect>>(), animated)
    }

    @Test
    fun `a detail whose key is not its row's is no shared element`() {
        showTabAnd(detail("another"), fab = false)

        second = true
        frames(10)

        assertEquals(emptyList<Pair<Rect, Rect>>(), animated)
    }

    // --- Days in and out of the list

    private fun showList() {
        state = tab("g-1", "g-2")
        compose.setContent { PftTheme(ThemePrefs(dynamicColor = false)) { tabScreen() } }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
    }

    private fun top(text: String) =
        compose
            .onNodeWithText(text)
            .fetchSemanticsNode()
            .boundsInRoot.top

    @Test
    fun `when a day above is removed the days below slide up into place instead of jumping`() {
        showList()
        val before = top("Yesterday")

        state = tab("g-2")
        frames(10)
        val midway = top("Yesterday")
        frames(80)
        val after = top("Yesterday")

        assertTrue("the day did not move up: $before to $after", after < before - 1f)
        assertTrue("the day jumped: $before, midway $midway, then $after", midway < before - 1f && midway > after + 1f)
    }

    @Test
    fun `with reduced motion the days below jump into place at once`() {
        reduceMotion(true)
        showList()
        val before = top("Yesterday")

        state = tab("g-2")
        frames(10)
        val midway = top("Yesterday")
        frames(80)
        val after = top("Yesterday")

        assertTrue("the day did not move up: $before to $after", after < before - 1f)
        assertEquals(after, midway, 0.5f)
    }
}
