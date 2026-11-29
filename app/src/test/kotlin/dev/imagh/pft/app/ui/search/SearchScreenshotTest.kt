package dev.imagh.pft.app.ui.search

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import com.github.takahirom.roborazzi.captureRoboImage
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.app.ui.transactions.DayEntries
import dev.imagh.pft.app.ui.transactions.EntryFixtures.groceries
import dev.imagh.pft.app.ui.transactions.EntryFixtures.line
import dev.imagh.pft.app.ui.transactions.EntryFixtures.names
import dev.imagh.pft.app.ui.transactions.EntryFixtures.single
import dev.imagh.pft.app.ui.transactions.EntryFixtures.txn
import dev.imagh.pft.app.ui.transactions.TransactionsScreen
import dev.imagh.pft.app.ui.transactions.TransactionsUiState
import dev.imagh.pft.ledger.query.MonthSpan
import dev.imagh.pft.ledger.query.Totals
import dev.imagh.pft.money.Paise
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

/**
 * Golden screenshots for search (slice C C5b), light, on a 393x851dp xxhdpi screen: the search screen with its text
 * and two matches in two months, and the Transactions tab with the Search icon at the end of its header (the tab
 * without the icon is the C4a golden, which this change leaves alone). Hand-built entries, no database. Fake data only.
 *
 * Record with `./gradlew :app:recordRoborazziDebug --tests '*SearchScreenshotTest'`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-notnight-xxhdpi")
class SearchScreenshotTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val today = LocalDate.of(2026, 11, 15)

    private val november =
        single(
            txn("n-1", amount = 25_000, title = "Notebook", occurredAt = Instant.parse("2026-11-14T06:00:00Z")),
            line("n-1", amount = 25_000, category = groceries),
        )
    private val october =
        single(
            txn("o-1", amount = 4_000, title = "Notebook refill", occurredAt = Instant.parse("2026-10-03T06:00:00Z")),
            line("o-1", amount = 4_000, category = groceries),
        )

    @Test
    fun searchResultsLight() {
        val state =
            SearchUiState(
                today = today,
                query = "notebook",
                days =
                    listOf(
                        DayEntries(LocalDate.of(2026, 11, 14), listOf(november), Paise(-25_000)),
                        DayEntries(LocalDate.of(2026, 10, 3), listOf(october), Paise(-4_000)),
                    ),
                searched = true,
                names = names,
            )
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                Surface(Modifier.fillMaxSize().testTag("screen"), color = PftTheme.surfaces.canvas) {
                    SearchScreen(state, onQueryChange = {}, onBack = {}, onOpen = {})
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("screen").captureRoboImage("src/test/screenshots/search-results-light.png")
    }

    @Test
    fun transactionsTabWithSearchLight() {
        val state =
            TransactionsUiState(
                month = YearMonth.of(2026, 11),
                span = MonthSpan(YearMonth.of(2026, 9), YearMonth.of(2026, 11)),
                today = today,
                days = listOf(DayEntries(LocalDate.of(2026, 11, 14), listOf(november), Paise(-25_000))),
                totals = Totals(expense = Paise(25_000), income = Paise.ZERO),
                names = names,
                loaded = true,
            )
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                Surface(Modifier.fillMaxSize().testTag("screen"), color = PftTheme.surfaces.canvas) {
                    TransactionsScreen(
                        state,
                        onSelectMonth = {},
                        onPreviousMonth = {},
                        onNextMonth = {},
                        onOpen = {},
                        onSearch = {},
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("screen").captureRoboImage("src/test/screenshots/transactions-tab-search-light.png")
    }
}
