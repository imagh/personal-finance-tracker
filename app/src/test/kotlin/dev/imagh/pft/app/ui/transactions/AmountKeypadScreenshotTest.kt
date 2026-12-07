package dev.imagh.pft.app.ui.transactions

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.app.ui.transactions.EntryFixtures.groceries
import dev.imagh.pft.app.ui.transactions.EntryFixtures.hdfc
import dev.imagh.pft.app.ui.transactions.EntryFixtures.names
import dev.imagh.pft.ledger.transaction.TransactionType
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * Golden screenshots of the amount keypad (slice C C6): the keypad alone in light, in dark and at font scale 2.0, and
 * the transaction form with the keypad open above Save. Hand-built state, no database. Fake data only.
 *
 * Record with `./gradlew :app:recordRoborazziDebug --tests '*AmountKeypadScreenshotTest'`; verify runs as part of
 * `check`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-notnight-xxhdpi")
class AmountKeypadScreenshotTest {
    @get:Rule
    val compose = HostedComposeRule()

    private fun captureKeypad(
        name: String,
        fontScale: Float = 1f,
    ) {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                PftTheme(ThemePrefs(dynamicColor = false)) {
                    Surface(Modifier.fillMaxWidth().testTag("screen"), color = PftTheme.surfaces.canvas) {
                        AmountKeypad(onKey = {})
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("screen").captureRoboImage("src/test/screenshots/$name.png")
    }

    @Test
    fun keypadLight() = captureKeypad("amount-keypad-light")

    @Test
    @Config(qualifiers = "+night")
    fun keypadDark() = captureKeypad("amount-keypad-dark")

    @Test
    fun keypadFontScale2() = captureKeypad("amount-keypad-font2", fontScale = 2f)

    @Test
    fun formWithKeypadOpen() {
        val state =
            TransactionEditUiState(
                loaded = true,
                typeOptions = listOf(TransactionType.EXPENSE, TransactionType.INCOME, TransactionType.TRANSFER),
                amount = FieldState("486.5"),
                accountId = hdfc,
                date = LocalDate.of(2026, 11, 15),
                categoryId = groceries,
                title = FieldState("Big Basket"),
                names = names,
            )
        var shown = state
        val actions =
            TransactionEditActions(
                {},
                { _, text -> shown = shown.copy(amount = FieldState(text)) },
                {},
                TransactionPickActions({}, {}, {}, {}, {}),
                {},
            )
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                Surface(Modifier.fillMaxSize().testTag("screen"), color = PftTheme.surfaces.canvas) {
                    TransactionEditScreen(shown, actions, onBack = {})
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Amount", substring = true).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("screen").captureRoboImage("src/test/screenshots/transaction-edit-keypad-open-light.png")
    }
}
