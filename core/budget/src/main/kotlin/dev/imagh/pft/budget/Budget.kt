package dev.imagh.pft.budget

import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.entity.EntityMeta
import dev.imagh.pft.ledger.entity.LedgerEntity
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.TagId
import java.time.LocalDate

/**
 * A spending limit over a period type (plan BD5). The limit itself is not here: it lives in dated
 * [BudgetRevision]s so a past period keeps the limit it had (B-4).
 *
 * Built only by [BudgetService], which validates the name, scope and threshold. The period type, the
 * anchor, the custom end and the counting mode are **fixed at creation** (plan §12 Q1, BD15).
 *
 * **Why the fields are flat.** The audit check requires a property for each audited column, named as
 * the column (`AuditFieldsCheck`), so the schedule and the counting are stored as their parts and
 * offered as [schedule], [counting] and [scope]. The constructor with `schedule` and `counting` is the
 * usual way to build one. The parts must agree or construction fails closed with
 * `IllegalArgumentException` (a message with no content): a MANUAL budget has no scope kind and no ids,
 * an AUTO budget has a scope kind, `OVERALL` has no ids and `SELECTED` has at least one. The dates are
 * checked by [BudgetSchedule].
 *
 * @param name what the user calls it, trimmed, 1 to
 *   [dev.imagh.pft.ledger.validation.LedgerLimits.MAX_NAME_LENGTH] characters; unique among live budgets
 *   ignoring case.
 * @param periodType how time is cut into periods.
 * @param anchorDate the date the user picked as "Starts on".
 * @param customEndDate the last day, for [PeriodType.CUSTOM] only.
 * @param countingMode AUTO (by scope) or MANUAL (by assignment).
 * @param scopeKind OVERALL or SELECTED for AUTO; null for MANUAL.
 * @param categoryIds the scoped categories (AUTO only), in no order.
 * @param tagIds the scoped tags (AUTO only), in no order.
 * @param alertThresholdBps the share of the limit at which the budget warns, in basis points
 *   (1 to [BudgetLimits.MAX_ALERT_THRESHOLD_BPS]).
 */
data class Budget(
    override val meta: EntityMeta<BudgetId>,
    val name: String,
    val periodType: PeriodType,
    val anchorDate: LocalDate,
    val customEndDate: LocalDate?,
    val countingMode: CountingMode,
    val scopeKind: ScopeKind?,
    val categoryIds: Set<CategoryId>,
    val tagIds: Set<TagId>,
    val alertThresholdBps: Int,
) : LedgerEntity<BudgetId, Budget> {
    /** Builds a budget from a [schedule] and a [counting], deriving the stored parts. */
    constructor(
        meta: EntityMeta<BudgetId>,
        name: String,
        schedule: BudgetSchedule,
        counting: BudgetCounting,
        alertThresholdBps: Int,
    ) : this(
        meta,
        name,
        schedule.type,
        schedule.anchor,
        schedule.customEnd,
        counting.mode,
        counting.scope?.kind,
        counting.scope?.categoryIds.orEmpty(),
        counting.scope?.tagIds.orEmpty(),
        alertThresholdBps,
    )

    init {
        schedule // refuses dates BudgetSchedule would refuse (a CUSTOM budget with no end, a bad year)
        require(partsAgree()) { "A budget's counting mode, scope kind and scope ids must agree" }
    }

    override val auditType = "budget"

    /** When its periods start (validated). */
    val schedule: BudgetSchedule get() = BudgetSchedule(periodType, anchorDate, customEndDate)

    /** What it counts. */
    val counting: BudgetCounting
        get() =
            when (countingMode) {
                CountingMode.AUTO -> BudgetCounting.Auto(BudgetScope(categoryIds, tagIds))
                CountingMode.MANUAL -> BudgetCounting.Manual
            }

    /** The scope of an AUTO budget, or null for MANUAL. */
    val scope: BudgetScope? get() = counting.scope

    /** True for an AUTO budget that counts all spending. */
    val isOverall: Boolean get() = scope?.isOverall == true

    /**
     * Every column under its name. Enums by name; `scope_kind` is null for a MANUAL budget; `category_ids`
     * and `tag_ids` are the ids sorted by their text and joined with `,` (as a line's `tag_ids`), null when
     * there are none, so the same set always audits the same way and a change shows the old and new lists.
     */
    override fun auditFields(): Map<String, String?> =
        mapOf(
            "name" to name,
            "period_type" to periodType.name,
            "anchor_date" to anchorDate.toString(),
            "custom_end_date" to customEndDate?.toString(),
            "counting_mode" to countingMode.name,
            "scope_kind" to scopeKind?.name,
            "category_ids" to categoryIds.map { it.value }.sortedJoined(),
            "tag_ids" to tagIds.map { it.value }.sortedJoined(),
            "alert_threshold_bps" to alertThresholdBps.toString(),
        )

    /** True when the mode, the scope kind and the ids tell one story (see the class comment). */
    private fun partsAgree(): Boolean =
        when (countingMode) {
            CountingMode.MANUAL -> scopeKind == null && categoryIds.isEmpty() && tagIds.isEmpty()
            CountingMode.AUTO ->
                when (scopeKind) {
                    null -> false
                    ScopeKind.OVERALL -> categoryIds.isEmpty() && tagIds.isEmpty()
                    ScopeKind.SELECTED -> categoryIds.isNotEmpty() || tagIds.isNotEmpty()
                }
        }

    override fun withMeta(meta: EntityMeta<BudgetId>) = copy(meta = meta)
}

/** The texts sorted and joined with `,`, or null when there are none. */
private fun List<String>.sortedJoined(): String? = sorted().joinToString(",").ifEmpty { null }
