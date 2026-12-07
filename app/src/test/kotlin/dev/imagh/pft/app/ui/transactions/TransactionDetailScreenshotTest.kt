package dev.imagh.pft.app.ui.transactions

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import com.github.takahirom.roborazzi.captureRoboImage
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.common.HistoryNames
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.app.ui.transactions.EntryFixtures.dining
import dev.imagh.pft.app.ui.transactions.EntryFixtures.groceries
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.ids.DeviceId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.ledger.transaction.TxnSource
import dev.imagh.pft.ledger.transaction.TxnState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Golden screenshots of the transaction detail (slice C C5a): a plain expense with its facts and a two-entry
 * history (light), an itemised one (dark), and an unverified one that offers Mark verified (light). Hand-built
 * state, no database. Fake data only. The window is tall so the whole list is in one picture.
 *
 * Record with `./gradlew :app:recordRoborazziDebug --tests '*TransactionDetailScreenshotTest'`; verify runs as part
 * of `check`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1500dp-xxhdpi")
class TransactionDetailScreenshotTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val none = DetailActions({}, {}, {}, {}, {})

    private val history =
        HistoryRead(
            listOf(
                HistoryFixtures.txn("e1", "2026-11-10T06:00:00Z", AuditAction.CREATE),
                HistoryFixtures.txn(
                    "e2",
                    "2026-11-11T09:30:00Z",
                    AuditAction.UPDATE,
                    "amount" to ("40000" to "48600"),
                    "title" to ("Basket" to "Big Basket"),
                ),
                HistoryFixtures.line(
                    "e3",
                    "2026-11-11T09:30:00Z",
                    "l-1",
                    AuditAction.UPDATE,
                    "position" to ("1" to "1"),
                    "category_id" to ("c-stat" to "c-groc"),
                ),
            ),
            // The fixtures' creator ("u" on "d") and the history's writer are the same household member and phone.
            HistoryFixtures.names.let {
                HistoryNames(
                    it.accounts,
                    it.categories,
                    it.tags,
                    it.users + (UserId("u") to "Akash"),
                    it.devices + (DeviceId("d") to "Pixel"),
                )
            },
            null,
        )

    private val plain =
        TransactionDetailUiState(
            loaded = true,
            detail =
                TransactionDetail(
                    EntryFixtures.txn(title = "Big Basket").copy(description = "Weekly shop", bankRef = "UTR20260110"),
                    listOf(EntryFixtures.line(tags = setOf("t-a", "t-b"))),
                    null,
                ),
            names = EntryFixtures.names,
            history = history,
        )

    private val itemised =
        plain.copy(
            detail =
                TransactionDetail(
                    EntryFixtures.txn(title = "Big Basket", amount = 50_000),
                    listOf(
                        EntryFixtures.line(position = 1, amount = 30_000, category = groceries, tags = setOf("t-c")),
                        EntryFixtures.line(position = 2, amount = 20_000, category = dining),
                    ),
                    null,
                ),
        )

    private val unverified =
        plain.copy(
            detail =
                TransactionDetail(
                    EntryFixtures.txn(title = "Big Basket", state = TxnState.UNVERIFIED).copy(source = TxnSource.SMS),
                    listOf(EntryFixtures.line()),
                    null,
                ),
        )

    private fun capture(
        name: String,
        state: TransactionDetailUiState,
    ) {
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                Surface(Modifier.fillMaxSize().testTag("screen"), color = PftTheme.surfaces.canvas) {
                    TransactionDetailScreen(state, none)
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("screen").captureRoboImage("src/test/screenshots/$name.png")
    }

    @Test
    @Config(qualifiers = "+notnight")
    fun expenseLight() = capture("transaction-detail-expense-light", plain)

    @Test
    @Config(qualifiers = "+night")
    fun itemisedDark() = capture("transaction-detail-itemised-dark", itemised)

    @Test
    @Config(qualifiers = "+notnight")
    fun unverifiedLight() = capture("transaction-detail-unverified-light", unverified)
}
