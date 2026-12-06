package dev.imagh.pft.app.ui.budgets

import dev.imagh.pft.app.ui.common.HistoryNames
import dev.imagh.pft.app.ui.common.MomentWords
import dev.imagh.pft.app.ui.transactions.HistoryFixtures
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.ids.DeviceId
import dev.imagh.pft.ledger.ids.UserId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Hand-built audit rows of a budget and its revisions, English words and names for the history mapper's tests. */
internal object BudgetHistoryFixtures {
    const val BUDGET = "b-1"
    const val REV_1 = "r-1"
    const val REV_2 = "r-2"

    /** A row about the budget; [changes] are given as `field to (old, new)`. */
    fun budget(
        id: String,
        at: String,
        action: AuditAction,
        vararg changes: Pair<String, Pair<String?, String?>>,
    ): AuditEntry = HistoryFixtures.entry(id, at, "budget" to BUDGET, action, *changes)

    /** A row about the limit revision [revision]. */
    fun revision(
        id: String,
        at: String,
        action: AuditAction,
        vararg changes: Pair<String, Pair<String?, String?>>,
        revision: String = REV_1,
    ): AuditEntry = HistoryFixtures.entry(id, at, "budget_revision" to revision, action, *changes)

    /** The row that creates a monthly, all-spending budget "Food" with the alert at 80%. */
    fun created(
        id: String = "e1",
        at: String = "2026-11-01T06:00:00Z",
        type: PeriodType = PeriodType.MONTHLY,
    ) = budget(
        id,
        at,
        AuditAction.CREATE,
        "name" to (null to "Food"),
        "period_type" to (null to type.name),
        "anchor_date" to (null to "2026-11-01"),
        "counting_mode" to (null to "AUTO"),
        "scope_kind" to (null to "OVERALL"),
        "alert_threshold_bps" to (null to "8000"),
    )

    /** The row that creates revision [revision] of [limit] paise, effective from [from]. */
    fun revisionCreated(
        id: String,
        at: String,
        from: String,
        limit: String,
        revision: String = REV_1,
    ) = revision(
        id,
        at,
        AuditAction.CREATE,
        "budget_id" to (null to BUDGET),
        "effective_from" to (null to from),
        "limit_amount" to (null to limit),
        revision = revision,
    )

    /** A row of a kind the budget history does not show. */
    fun otherKind(
        id: String,
        at: String,
    ): AuditEntry = HistoryFixtures.entry(id, at, "category" to "c-1", AuditAction.UPDATE, "name" to ("A" to "B"))

    /** A rename written by [user] on [device]. */
    fun renamedBy(
        id: String,
        at: String,
        user: UserId,
        device: DeviceId,
    ): AuditEntry =
        HistoryFixtures.entry(
            id,
            at,
            "budget" to BUDGET,
            AuditAction.UPDATE,
            "name" to ("A" to "B"),
            user = user,
            device = device,
        )

    val names =
        HistoryNames(
            accounts = emptyMap(),
            categories = HistoryFixtures.names.categories + ("c-old" to "Old"),
            tags = HistoryFixtures.names.tags,
            users = HistoryFixtures.names.users,
            devices = HistoryFixtures.names.devices,
        )

    private val timeFormat = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm").withZone(ZoneOffset.UTC)
    private val dayFormat = DateTimeFormatter.ofPattern("d MMM")

    val texts =
        BudgetHistoryTexts(
            titles = BudgetHistoryTitles("Created", "Edited", "Deleted", "Restored", "Archived", "Unarchived"),
            labels = BudgetHistoryLabels("Name", "Period", "Limit", "Covers", "Counts", "Alert at"),
            values =
                BudgetHistoryValues(
                    unknown = "unknown",
                    allSpending = "all spending",
                    manualCounts = "transactions you add",
                    period = { type: PeriodType -> type.name.lowercase() },
                    alert = { "$it%" },
                    day = { dayFormat.format(it) },
                ),
            phrases =
                BudgetHistoryPhrases(
                    change = { label, from, to -> "$label $from → $to" },
                    fact = { label, value -> "$label $value" },
                    limitFrom = { line, date -> "$line from $date" },
                ),
            moment =
                MomentWords(
                    date = { timeFormat.format(it) },
                    time = { timeFormat.format(it) },
                    byline = { user, device -> "by $user on $device" },
                ),
        )
}
