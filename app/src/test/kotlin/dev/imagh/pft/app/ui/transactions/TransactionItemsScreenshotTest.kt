package dev.imagh.pft.app.ui.transactions

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import com.github.takahirom.roborazzi.captureRoboImage
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.common.FieldError
import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.app.ui.transactions.EntryFixtures.dining
import dev.imagh.pft.app.ui.transactions.EntryFixtures.groceries
import dev.imagh.pft.app.ui.transactions.EntryFixtures.hdfc
import dev.imagh.pft.app.ui.transactions.EntryFixtures.names
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.transaction.TransactionType
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * Golden screenshots of the transaction form's items section (slice C C4c): a split Rs 2,000 expense with two items
 * and Rs 500 still to place (light and dark), and one over by Rs 100 whose second item has an amount error.
 * Hand-built state, no database. Fake data only. The window is tall so the whole section is in one picture.
 *
 * Record with `./gradlew :app:recordRoborazziDebug --tests '*TransactionItemsScreenshotTest'`; verify runs as part
 * of `check`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h2150dp-xxhdpi")
class TransactionItemsScreenshotTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val none =
        TransactionEditActions({}, { _, _ -> }, {}, TransactionPickActions({}, {}, {}, {}, {}), {}, onItems = {})

    private val split =
        TransactionEditUiState(
            loaded = true,
            typeOptions = listOf(TransactionType.EXPENSE, TransactionType.INCOME, TransactionType.TRANSFER),
            date = LocalDate.of(2026, 11, 15),
            names = names,
            amount = FieldState("2,000.00"),
            accountId = hdfc,
            title = FieldState("Big Basket"),
            items =
                listOf(
                    ItemState(
                        key = 1,
                        amount = FieldState("1,200.00"),
                        categoryId = groceries,
                        tagIds = setOf(TagId("t-b"), TagId("t-c")),
                        note = FieldState("Weekly shop"),
                    ),
                    ItemState(key = 2, amount = FieldState("300.00"), categoryId = dining),
                ),
            nextItemKey = 3,
        )

    private fun capture(
        name: String,
        state: TransactionEditUiState,
    ) {
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                Surface(Modifier.fillMaxSize().testTag("screen"), color = PftTheme.surfaces.canvas) {
                    TransactionEditScreen(state, none, onBack = {})
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("screen").captureRoboImage("src/test/screenshots/$name.png")
    }

    @Test
    @Config(qualifiers = "+notnight")
    fun remainingLight() = capture("transaction-items-remaining-light", split)

    @Test
    @Config(qualifiers = "+night")
    fun remainingDark() = capture("transaction-items-remaining-dark", split)

    @Test
    @Config(qualifiers = "+notnight")
    fun overLight() =
        capture(
            "transaction-items-over-light",
            split.copy(
                items =
                    listOf(
                        split.items[0].copy(amount = FieldState("2,100.00")),
                        split.items[1].copy(amount = FieldState("x", FieldError.InvalidAmount)),
                    ),
            ),
        )
}
