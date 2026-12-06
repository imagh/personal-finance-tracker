package dev.imagh.pft.app.ui.budgets

import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import dev.imagh.pft.R
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * The words of the budget detail that [BudgetTexts] does not already have, in the current locale, so
 * [BudgetDetailMapper] stays a pure function of data.
 *
 * @property labels the labels of the facts rows.
 * @property schedule how a budget's period is said.
 * @property covers how what a budget covers is said.
 * @property alertValue the alert level, from its percent text ("80", "80.50"): "80%".
 * @property paceValue the daily pace, from a formatted amount: "₹166.00 a day".
 * @property dates dates as the detail writes them.
 */
internal class DetailWords(
    val labels: FactLabels,
    val schedule: ScheduleWords,
    val covers: CoverWords,
    val alertValue: (String) -> String,
    val paceValue: (String) -> String,
    val dates: DateWords,
)

/** The facts rows' labels. */
internal class FactLabels(
    val period: String,
    val covers: String,
    val alertAt: String,
    val dailyPace: String,
)

/**
 * How a period is said.
 *
 * @property weekly "Weekly, from 2 Nov 2026", from a formatted date.
 * @property monthly "Monthly, from the 1st", from an [ordinal].
 * @property yearly "Yearly, from 1 Apr", from a day and month.
 * @property noEnd "No end, since 1 Dec 2026", from a formatted date.
 * @property since "Since 1 Dec 2026" (the subtitle of a no-end budget), from a formatted date.
 * @property ordinal a day of the month with its ordinal suffix: "1st", "22nd".
 */
internal class ScheduleWords(
    val weekly: (String) -> String,
    val monthly: (String) -> String,
    val yearly: (String) -> String,
    val noEnd: (String) -> String,
    val since: (String) -> String,
    val ordinal: (Int) -> String,
)

/**
 * What a budget covers.
 *
 * @property allSpending the words for an overall budget.
 * @property manual the words for a manual budget (it counts what is assigned to it, not a scope).
 * @property deleted "Old (deleted)", from a name.
 * @property unknown the words for a category or tag with no record at all.
 */
internal class CoverWords(
    val allSpending: String,
    val manual: String,
    val deleted: (String) -> String,
    val unknown: String,
)

/**
 * Dates as the detail writes them.
 *
 * @property dayMonth "1 Apr": the day and month, no year.
 * @property full "1 Apr 2026".
 */
internal class DateWords(
    val dayMonth: (LocalDate) -> String,
    val full: (LocalDate) -> String,
)

/** The detail's words in the current locale, rebuilt when it changes. */
@Composable
internal fun detailWords(): DetailWords {
    val context = LocalContext.current
    val resources = context.resources
    val locale = LocalConfiguration.current.locales[0]
    return remember(resources, locale) {
        val withYear = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "dMMMy"), locale)
        val withoutYear = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "dMMM"), locale)
        DetailWords(
            labels =
                FactLabels(
                    period = resources.getString(R.string.budget_detail_period),
                    covers = resources.getString(R.string.budget_detail_covers),
                    alertAt = resources.getString(R.string.budget_detail_alert_at),
                    dailyPace = resources.getString(R.string.budget_detail_daily_pace),
                ),
            schedule =
                ScheduleWords(
                    weekly = { resources.getString(R.string.budget_detail_weekly, it) },
                    monthly = { resources.getString(R.string.budget_detail_monthly, it) },
                    yearly = { resources.getString(R.string.budget_detail_yearly, it) },
                    noEnd = { resources.getString(R.string.budget_detail_no_end_since, it) },
                    since = { resources.getString(R.string.budget_detail_since, it) },
                    ordinal = { resources.getString(ordinalRes(it), it) },
                ),
            covers =
                CoverWords(
                    allSpending = resources.getString(R.string.budget_detail_all_spending),
                    manual = resources.getString(R.string.budget_detail_manual_covers),
                    deleted = { resources.getString(R.string.budget_detail_deleted_name, it) },
                    unknown = resources.getString(R.string.budget_detail_unknown_name),
                ),
            alertValue = { resources.getString(R.string.budget_detail_alert_value, it) },
            paceValue = { resources.getString(R.string.budget_detail_pace_value, it) },
            dates = DateWords(dayMonth = { withoutYear.format(it) }, full = { withYear.format(it) }),
        )
    }
}

/** The remainders that decide an English ordinal suffix. */
private const val DECIMAL_BASE = 10
private const val CENTURY = 100
private const val ORDINAL_RD = 3
private const val FIRST_TEEN = 11
private const val LAST_TEEN = 13
private val ORDINAL_TEENS = FIRST_TEEN..LAST_TEEN

/** The string that writes [day] with its English ordinal suffix: 1st, 2nd, 3rd, 4th, 11th, 12th, 13th, 21st. */
private fun ordinalRes(day: Int): Int =
    when {
        day % CENTURY in ORDINAL_TEENS -> R.string.budget_ordinal_th
        day % DECIMAL_BASE == 1 -> R.string.budget_ordinal_st
        day % DECIMAL_BASE == 2 -> R.string.budget_ordinal_nd
        day % DECIMAL_BASE == ORDINAL_RD -> R.string.budget_ordinal_rd
        else -> R.string.budget_ordinal_th
    }
