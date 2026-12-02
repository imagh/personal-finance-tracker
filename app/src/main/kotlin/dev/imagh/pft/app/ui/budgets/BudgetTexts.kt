package dev.imagh.pft.app.ui.budgets

import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import dev.imagh.pft.R
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * The words of a budget row, already in the current locale, so [BudgetRowMapper] stays a pure function of data.
 * Amounts arrive formatted (`PaiseFormat`); every function takes the pieces and returns one fragment.
 *
 * @property amounts the money parts of the second line and the note under the meter.
 * @property period where the period stands, the last part of the second line.
 * @property pills the status pills.
 * @property meterLabel what a screen reader says of the meter: the percent used and the alert percent.
 */
internal class BudgetTexts(
    val amounts: AmountWords,
    val period: PeriodWords,
    val pills: PillWords,
    val meterLabel: (usedPercent: Int, alertPercent: Int) -> String,
)

/**
 * The money fragments.
 *
 * @property of "of ₹8,000.00": the limit.
 * @property left "₹1,500.00 left".
 * @property overBy "over by ₹1,200.00".
 * @property unverified "₹3,600.00 unverified".
 */
internal class AmountWords(
    val of: (String) -> String,
    val left: (String) -> String,
    val overBy: (String) -> String,
    val unverified: (String) -> String,
)

/**
 * The period fragments.
 *
 * @property daysLeft "9 days left" / "1 day left", from a count of days that includes today.
 * @property noEnd what a period with no end says.
 * @property ended "ended 31 Oct", from a formatted date.
 * @property startsOn "starts on 1 Jan", from a formatted date.
 * @property date a date as the screen writes it (day and month, with the year when it is not this year).
 */
internal class PeriodWords(
    val daysLeft: (Int) -> String,
    val noEnd: String,
    val ended: (String) -> String,
    val startsOn: (String) -> String,
    val date: (date: LocalDate, today: LocalDate) -> String,
)

/**
 * The status pills.
 *
 * @property alertReached the pill of a budget at or past its alert level, within its limit.
 * @property over the pill of a budget past its limit.
 */
internal class PillWords(
    val alertReached: String,
    val over: String,
)

/** The budget row words in the current locale, rebuilt when it changes. */
@Composable
internal fun budgetTexts(): BudgetTexts {
    val context = LocalContext.current
    val resources = context.resources
    val locale = LocalConfiguration.current.locales[0]
    val noEnd = stringResource(R.string.budgets_no_end)
    val alertReached = stringResource(R.string.budgets_pill_alert)
    val over = stringResource(R.string.budgets_pill_over)
    return remember(resources, locale, noEnd, alertReached, over) {
        val withYear = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "dMMMy"), locale)
        val withoutYear = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "dMMM"), locale)
        BudgetTexts(
            amounts =
                AmountWords(
                    of = { resources.getString(R.string.budgets_of, it) },
                    left = { resources.getString(R.string.budgets_left, it) },
                    overBy = { resources.getString(R.string.budgets_over_by, it) },
                    unverified = { resources.getString(R.string.budgets_unverified, it) },
                ),
            period =
                PeriodWords(
                    daysLeft = { resources.getQuantityString(R.plurals.budgets_days_left, it, it) },
                    noEnd = noEnd,
                    ended = { resources.getString(R.string.budgets_ended, it) },
                    startsOn = { resources.getString(R.string.budgets_starts_on, it) },
                    date = { date, today -> (if (date.year == today.year) withoutYear else withYear).format(date) },
                ),
            pills = PillWords(alertReached, over),
            meterLabel = { used, alert -> resources.getString(R.string.budgets_meter_label, used, alert) },
        )
    }
}
