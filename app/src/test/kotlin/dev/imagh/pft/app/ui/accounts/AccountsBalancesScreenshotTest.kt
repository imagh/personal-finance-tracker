package dev.imagh.pft.app.ui.accounts

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.account.Account
import dev.imagh.pft.ledger.account.AccountType
import dev.imagh.pft.ledger.entity.EntityMeta
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.DeviceId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.money.Paise
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant

/**
 * Golden screenshots of the accounts list with balances (slice C C4d) in light and dark, on a 393x851dp xxhdpi screen
 * with the committed default scheme (dynamic colour off): a bank account in credit, a credit card in use (a negative,
 * red balance), cash, and an archived wallet (expanded) that still shows its balance. Fake data only.
 *
 * Record with `./gradlew :app:recordRoborazziDebug --tests '*AccountsBalancesScreenshotTest'`; verify runs as part
 * of `check`. A new class of its own, so recording it touches no other golden.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
class AccountsBalancesScreenshotTest {
    @get:Rule
    val compose = HostedComposeRule()

    private fun account(
        id: String,
        name: String,
        type: AccountType,
        issuer: String? = null,
        lastFour: String? = null,
    ) = Account(
        meta = EntityMeta(AccountId(id), Instant.EPOCH, Instant.EPOCH, UserId("u1"), DeviceId("d1")),
        name = name,
        type = type,
        openingBalance = Paise(0),
        maskedIdentifier = lastFour,
        issuer = issuer,
    )

    private val state =
        AccountsUiState(
            active =
                listOf(
                    account("a-card", "Axis Card", AccountType.CREDIT_CARD, "Axis", "9876"),
                    account("a-cash", "Cash", AccountType.CASH),
                    account("a-bank", "HDFC Savings", AccountType.BANK, "HDFC", "1234"),
                ),
            archived = listOf(account("a-old", "Old wallet", AccountType.WALLET)),
            balances =
                mapOf(
                    AccountId("a-card") to Paise(-2_50_000),
                    AccountId("a-cash") to Paise(3_20_000),
                    AccountId("a-bank") to Paise(1_05_00_000),
                    AccountId("a-old") to Paise(5_000),
                ),
            loaded = true,
        )

    private fun capture(name: String) {
        compose.setContent {
            val snackbars = remember { SnackbarHostState() }
            PftTheme(ThemePrefs(dynamicColor = false)) {
                Surface(Modifier.fillMaxSize().testTag("screen"), color = PftTheme.surfaces.canvas) {
                    AccountsScreen(
                        state,
                        AccountsActions(archive = {}, unarchive = {}, delete = {}, add = {}, edit = {}),
                        snackbars,
                    )
                }
            }
        }
        compose.onNodeWithText("Archived (1)").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("screen").captureRoboImage("src/test/screenshots/$name.png")
    }

    @Test
    @Config(qualifiers = "+notnight")
    fun accountsBalancesLight() = capture("accounts-balances-light")

    @Test
    @Config(qualifiers = "+night")
    fun accountsBalancesDark() = capture("accounts-balances-dark")
}
