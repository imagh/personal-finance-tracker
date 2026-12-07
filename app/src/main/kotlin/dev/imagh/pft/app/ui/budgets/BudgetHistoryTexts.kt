package dev.imagh.pft.app.ui.budgets

import dev.imagh.pft.app.ui.common.MomentWords
import dev.imagh.pft.budget.period.PeriodType
import java.time.LocalDate

/**
 * The titles of a budget's history entries.
 *
 * @property created the budget was created.
 * @property edited a field or the limit changed.
 * @property deleted it was deleted.
 * @property restored it was brought back.
 * @property archived it was archived.
 * @property unarchived it was made active again.
 */
internal class BudgetHistoryTitles(
    val created: String,
    val edited: String,
    val deleted: String,
    val restored: String,
    val archived: String,
    val unarchived: String,
)

/**
 * The labels of the fields a budget history line names.
 *
 * @property name the budget's name.
 * @property period how its time is cut up.
 * @property limit the limit for a period.
 * @property covers what an automatic budget adds up.
 * @property counts how a budget counts ("Counts transactions you add").
 * @property alertAt the share of the limit at which it warns.
 */
internal class BudgetHistoryLabels(
    val name: String,
    val period: String,
    val limit: String,
    val covers: String,
    val counts: String,
    val alertAt: String,
)

/**
 * How a stored value reads.
 *
 * @property unknown the text of an id, an amount, a number or a type that cannot be read, so no raw value is shown.
 * @property allSpending the words for an overall scope.
 * @property manualCounts the words for a manual budget's counting ("transactions you add").
 * @property period the word for a period type.
 * @property alert the alert level from its percent text ("80", "80.5"): "80%".
 * @property day a day as the history writes it ("1 Dec").
 */
internal class BudgetHistoryValues(
    val unknown: String,
    val allSpending: String,
    val manualCounts: String,
    val period: (PeriodType) -> String,
    val alert: (String) -> String,
    val day: (LocalDate) -> String,
)

/**
 * How a changed field is phrased.
 *
 * @property change a changed field: the label, the old value and the new one ("Name Food → Dining").
 * @property fact a field with a value and no old one ("Period monthly"), for a budget that was created.
 * @property limitFrom a limit line with the day it applies from ("Limit ₹8,000.00 → ₹9,000.00 from 1 Dec"), given
 *   the line and the formatted day.
 */
internal class BudgetHistoryPhrases(
    val change: (String, String, String) -> String,
    val fact: (String, String) -> String,
    val limitFrom: (String, String) -> String,
)

/**
 * The words and formats a budget history needs, already translated by the screen, so [BudgetHistoryMapper] stays a
 * pure function and a test needs no resources (the same split as `HistoryTexts` for a transaction).
 *
 * @property titles the entries' titles.
 * @property labels the field labels.
 * @property values how a value reads.
 * @property phrases how a change is phrased.
 * @property moment how a moment and a person read, shared with the transaction history.
 */
internal class BudgetHistoryTexts(
    val titles: BudgetHistoryTitles,
    val labels: BudgetHistoryLabels,
    val values: BudgetHistoryValues,
    val phrases: BudgetHistoryPhrases,
    val moment: MomentWords,
)
