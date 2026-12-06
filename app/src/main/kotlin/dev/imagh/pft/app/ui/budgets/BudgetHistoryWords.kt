package dev.imagh.pft.app.ui.budgets

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.common.MomentWords

/**
 * The budget history's words in the current locale, rebuilt when it changes: the strings come from resources, the
 * days use [words] (the detail's own "1 Dec") and the moments use [moment] (the transaction history's, in the user's
 * zone), so [BudgetHistoryMapper] stays a pure function.
 */
@Composable
internal fun budgetHistoryTexts(
    words: DetailWords,
    moment: MomentWords,
): BudgetHistoryTexts {
    val resources = LocalContext.current.resources
    // Read so a locale change rebuilds the words.
    val configuration = LocalConfiguration.current
    return remember(resources, configuration, words, moment) { buildBudgetHistoryTexts(resources, words, moment) }
}

private fun buildBudgetHistoryTexts(
    resources: Resources,
    words: DetailWords,
    moment: MomentWords,
): BudgetHistoryTexts =
    BudgetHistoryTexts(
        titles =
            BudgetHistoryTitles(
                created = resources.getString(R.string.history_created),
                edited = resources.getString(R.string.history_edited),
                deleted = resources.getString(R.string.history_deleted),
                restored = resources.getString(R.string.history_restored),
                archived = resources.getString(R.string.budget_history_archived),
                unarchived = resources.getString(R.string.budget_history_unarchived),
            ),
        labels =
            BudgetHistoryLabels(
                name = resources.getString(R.string.budget_name_label),
                period = resources.getString(R.string.budget_detail_period),
                limit = resources.getString(R.string.budget_limit_label),
                covers = resources.getString(R.string.budget_detail_covers),
                counts = resources.getString(R.string.budget_counting_label),
                alertAt = resources.getString(R.string.budget_detail_alert_at),
            ),
        values =
            BudgetHistoryValues(
                unknown = resources.getString(R.string.history_unknown),
                allSpending = words.covers.allSpending,
                manualCounts = resources.getString(R.string.budget_history_counts_manual),
                period = { resources.getString(periodLabelRes(it)) },
                alert = words.alertValue,
                day = words.dates.dayMonth,
            ),
        phrases =
            BudgetHistoryPhrases(
                change = { label, from, to -> resources.getString(R.string.history_change, label, from, to) },
                fact = { label, value -> resources.getString(R.string.history_fact, label, value) },
                limitFrom = { line, day -> resources.getString(R.string.budget_history_limit_from, line, day) },
            ),
        moment = moment,
    )
