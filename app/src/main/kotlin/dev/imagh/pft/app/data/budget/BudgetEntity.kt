package dev.imagh.pft.app.data.budget

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import dev.imagh.pft.app.data.common.MetaColumns

/**
 * Table `budget` (schema v7, plan §4): one row per budget, the Room twin of core's `Budget`. The
 * budget's scope (the categories and tags an AUTO budget counts) is **not** here: it lives in the
 * join tables [BudgetCategoryEntity] and [BudgetTagEntity], written with this row in one Room
 * transaction by [RoomBudgetRepository].
 *
 * - `period_type` and `counting_mode` are enum names; `scope_kind` is an enum name or null (null for a
 *   MANUAL budget). The dates are ISO `yyyy-MM-dd` text so the period maths stay calendar-exact and
 *   zone-free, as core stores them.
 * - `custom_end_date` is set for a `CUSTOM` budget and for no other type.
 * - There is deliberately no `CHECK` constraint: Room cannot declare one on an entity, so the §4 rules
 *   (the scope kind must agree with the join rows, a CUSTOM budget has an end, the threshold is in range)
 *   live in core and in [BudgetMapper], which fails closed naming the column (plan §2, data-model.md).
 *
 * The meta columns are embedded, and [Entity.primaryKeys] names `id` because Room does not count a key
 * inside an embedded class.
 */
@Entity(tableName = "budget", primaryKeys = ["id"])
data class BudgetEntity(
    @Embedded val meta: MetaColumns,
    @ColumnInfo(name = "name") val name: String,
    /** The `PeriodType` name. */
    @ColumnInfo(name = "period_type") val periodType: String,
    /** The anchor date, ISO `yyyy-MM-dd`. */
    @ColumnInfo(name = "anchor_date") val anchorDate: String,
    /** The last day for a CUSTOM budget, ISO `yyyy-MM-dd`, else null. */
    @ColumnInfo(name = "custom_end_date") val customEndDate: String?,
    /** The `CountingMode` name (AUTO or MANUAL). */
    @ColumnInfo(name = "counting_mode") val countingMode: String,
    /** The `ScopeKind` name (OVERALL or SELECTED) for an AUTO budget, null for a MANUAL one. */
    @ColumnInfo(name = "scope_kind") val scopeKind: String?,
    @ColumnInfo(name = "alert_threshold_bps") val alertThresholdBps: Int,
)
