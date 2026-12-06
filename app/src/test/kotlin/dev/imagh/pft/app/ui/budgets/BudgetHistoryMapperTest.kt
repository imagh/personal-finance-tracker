package dev.imagh.pft.app.ui.budgets

import dev.imagh.pft.app.ui.budgets.BudgetHistoryFixtures.REV_2
import dev.imagh.pft.app.ui.budgets.BudgetHistoryFixtures.budget
import dev.imagh.pft.app.ui.budgets.BudgetHistoryFixtures.created
import dev.imagh.pft.app.ui.budgets.BudgetHistoryFixtures.names
import dev.imagh.pft.app.ui.budgets.BudgetHistoryFixtures.revision
import dev.imagh.pft.app.ui.budgets.BudgetHistoryFixtures.revisionCreated
import dev.imagh.pft.app.ui.budgets.BudgetHistoryFixtures.texts
import dev.imagh.pft.app.ui.common.HistoryEntry
import dev.imagh.pft.app.ui.common.HistoryNames
import dev.imagh.pft.app.ui.transactions.HistoryFixtures.akash
import dev.imagh.pft.app.ui.transactions.HistoryFixtures.pixel
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.audit.AuditAction.ARCHIVE
import dev.imagh.pft.ledger.audit.AuditAction.CREATE
import dev.imagh.pft.ledger.audit.AuditAction.DELETE
import dev.imagh.pft.ledger.audit.AuditAction.RESTORE
import dev.imagh.pft.ledger.audit.AuditAction.UNARCHIVE
import dev.imagh.pft.ledger.audit.AuditAction.UPDATE
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.ids.DeviceId
import dev.imagh.pft.ledger.ids.UserId
import io.kotest.matchers.shouldBe
import org.junit.Test

/**
 * [BudgetHistoryMapper] (slice D D4e): the audit rows of a budget and its limit revisions become labelled history.
 * Pure, so no resources and no database: the words come from [BudgetHistoryFixtures.texts], the names from
 * [BudgetHistoryFixtures.names].
 */
class BudgetHistoryMapperTest {
    private fun map(
        vararg entries: AuditEntry,
        names: HistoryNames = BudgetHistoryFixtures.names,
    ): List<HistoryEntry> = BudgetHistoryMapper.toHistory(entries.toList(), names, texts)

    private val t1 = "2026-11-01T06:00:00Z"
    private val t2 = "2026-11-10T06:00:00Z"
    private val t3 = "2026-12-01T06:00:00Z"

    // --- Created

    @Test
    fun `a creation lists the name, the period, what it covers and the alert, and no limit without a revision`() {
        val shown = map(created()).single()

        shown.title shouldBe "Created"
        shown.changes shouldBe listOf("Name Food", "Period monthly", "Covers all spending", "Alert at 80%")
    }

    @Test
    fun `the first revision's creation is part of the budget's creation, not an entry of its own`() {
        val shown = map(created(), revisionCreated("e2", t1, "2026-11-01", "80000"))

        shown.single().changes shouldBe
            listOf("Name Food", "Period monthly", "Limit ₹800.00", "Covers all spending", "Alert at 80%")
    }

    @Test
    fun `a manual budget's creation says it counts the transactions you add`() {
        val shown =
            map(
                budget(
                    "e1",
                    t1,
                    CREATE,
                    "name" to (null to "Misc"),
                    "period_type" to (null to "MONTHLY"),
                    "counting_mode" to (null to "MANUAL"),
                    "alert_threshold_bps" to (null to "8000"),
                ),
            ).single()

        shown.changes shouldBe listOf("Name Misc", "Period monthly", "Counts transactions you add", "Alert at 80%")
    }

    @Test
    fun `a creation covering chosen records names them, categories then tags, each sorted by name`() {
        val shown =
            map(
                budget(
                    "e1",
                    t1,
                    CREATE,
                    "counting_mode" to (null to "AUTO"),
                    "scope_kind" to (null to "SELECTED"),
                    "category_ids" to (null to "c-stat,c-groc"),
                    "tag_ids" to (null to "g-trip,g-cash"),
                ),
            ).single()

        shown.changes shouldBe listOf("Covers Groceries, Stationery, cash, Trip")
    }

    // --- Rename and alert

    @Test
    fun `a rename reads Name from-arrow-to`() {
        val shown = map(budget("e1", t2, UPDATE, "name" to ("Food" to "Dining"))).single()

        shown.title shouldBe "Edited"
        shown.changes shouldBe listOf("Name Food → Dining")
    }

    @Test
    fun `a threshold change is shown in percent, a fraction of one with its decimals`() {
        map(budget("e1", t2, UPDATE, "alert_threshold_bps" to ("8000" to "9000"))).single().changes shouldBe
            listOf("Alert at 80% → 90%")
        map(budget("e1", t2, UPDATE, "alert_threshold_bps" to ("8000" to "8050"))).single().changes shouldBe
            listOf("Alert at 80% → 80.5%")
    }

    @Test
    fun `a threshold that is not a number reads as unknown, never raw`() {
        val shown = map(budget("e1", t2, UPDATE, "alert_threshold_bps" to ("8000" to "9x00"))).single()

        shown.changes shouldBe listOf("Alert at 80% → unknown")
    }

    // --- Scope

    @Test
    fun `a scope change names what it covered and what it covers, a deleted category by its name`() {
        val shown =
            map(
                created(),
                budget(
                    "e2",
                    t2,
                    UPDATE,
                    "scope_kind" to ("OVERALL" to "SELECTED"),
                    "category_ids" to (null to "c-old,c-groc"),
                    "tag_ids" to (null to "g-trip"),
                ),
            ).first()

        shown.changes shouldBe listOf("Covers all spending → Groceries, Old, Trip")
    }

    @Test
    fun `a category or tag with no name reads as unknown, last, and its id is never shown`() {
        val shown =
            map(
                budget(
                    "e1",
                    t2,
                    UPDATE,
                    "category_ids" to ("c-groc" to "c-groc,c-gone"),
                    "tag_ids" to (null to "g-gone"),
                ),
            ).single()

        shown.changes shouldBe listOf("Covers Groceries → Groceries, unknown, unknown")
        shown.changes.joinToString().contains("gone") shouldBe false
    }

    @Test
    fun `a scope change is read against the scope the budget had, not only the changed columns`() {
        val shown =
            map(
                created(),
                budget("e2", t2, UPDATE, "scope_kind" to ("OVERALL" to "SELECTED"), "tag_ids" to (null to "g-gift")),
                budget("e3", t3, UPDATE, "tag_ids" to ("g-gift" to "g-gift,g-trip")),
            )

        shown[0].changes shouldBe listOf("Covers Gift → Gift, Trip")
        shown[1].changes shouldBe listOf("Covers all spending → Gift")
    }

    // --- Limit

    @Test
    fun `a limit change of a repeating budget says from when it applies`() {
        val shown =
            map(
                created(),
                revisionCreated("e2", t1, "2026-11-01", "80000"),
                revision("e3", t3, UPDATE, "limit_amount" to ("80000" to "90000")),
            ).first()

        shown.title shouldBe "Edited"
        shown.changes shouldBe listOf("Limit ₹800.00 → ₹900.00 from 1 Nov")
    }

    @Test
    fun `a limit for a later period is a new revision that reads against the limit before it`() {
        val shown =
            map(
                created(),
                revisionCreated("e2", t1, "2026-11-01", "80000"),
                revisionCreated("e3", t3, "2026-12-01", "90000", revision = REV_2),
            ).first()

        shown.title shouldBe "Edited"
        shown.changes shouldBe listOf("Limit ₹800.00 → ₹900.00 from 1 Dec")
    }

    @Test
    fun `the limit before a new revision is the one effective before it, not the one written last`() {
        // December's revision is written, then one for an earlier date, then a later December one: each reads
        // against the limit with the greatest day before its own, whatever order they were written in.
        val shown =
            map(
                created(),
                revisionCreated("e2", t1, "2026-11-01", "80000"),
                revisionCreated("e3", t2, "2026-12-01", "90000", revision = REV_2),
                revisionCreated("e4", t3, "2026-11-15", "85000", revision = "r-3"),
                revisionCreated("e5", "2026-12-02T06:00:00Z", "2026-12-15", "95000", revision = "r-4"),
            )

        shown[0].changes shouldBe listOf("Limit ₹900.00 → ₹950.00 from 15 Dec")
        shown[1].changes shouldBe listOf("Limit ₹800.00 → ₹850.00 from 15 Nov")
    }

    @Test
    fun `only a repeating budget says from, a fixed-dates or no-end budget replaces its one limit`() {
        fun limitLine(type: PeriodType) =
            map(
                created(type = type),
                revisionCreated("e2", t1, "2026-11-01", "80000"),
                revision("e3", t3, UPDATE, "limit_amount" to ("80000" to "90000")),
            ).first().changes.single()

        limitLine(PeriodType.WEEKLY) shouldBe "Limit ₹800.00 → ₹900.00 from 1 Nov"
        limitLine(PeriodType.MONTHLY) shouldBe "Limit ₹800.00 → ₹900.00 from 1 Nov"
        limitLine(PeriodType.YEARLY) shouldBe "Limit ₹800.00 → ₹900.00 from 1 Nov"
        limitLine(PeriodType.CUSTOM) shouldBe "Limit ₹800.00 → ₹900.00"
        limitLine(PeriodType.NONE) shouldBe "Limit ₹800.00 → ₹900.00"
    }

    @Test
    fun `a limit change with no creation row to say the period type claims no from`() {
        val shown =
            map(
                revisionCreated("e2", t1, "2026-11-01", "80000"),
                revision("e3", t3, UPDATE, "limit_amount" to ("80000" to "90000")),
            ).first()

        shown.changes shouldBe listOf("Limit ₹800.00 → ₹900.00")
    }

    @Test
    fun `a limit or date that cannot be read is shown as unknown or left out, never raw`() {
        val shown =
            map(
                created(),
                revisionCreated("e2", t1, "not-a-date", "80000"),
                revision("e3", t3, UPDATE, "limit_amount" to ("80000" to "9x")),
            ).first()

        shown.changes shouldBe listOf("Limit ₹800.00 → unknown")
    }

    @Test
    fun `a revision change that touches no limit is not an entry`() {
        map(created(), revision("e2", t2, UPDATE, "budget_id" to ("b-1" to "b-2"))).size shouldBe 1
    }

    // --- Lifecycle

    @Test
    fun `archive, unarchive, delete and restore are named and carry no change lines`() {
        val shown =
            map(
                budget("e1", t1, ARCHIVE, "archived_at" to (null to "2026-11-01T06:00:00Z")),
                budget("e2", t2, UNARCHIVE, "archived_at" to ("2026-11-01T06:00:00Z" to null)),
                budget("e3", t3, DELETE, "name" to ("Food" to null)),
                budget("e4", "2026-12-02T06:00:00Z", RESTORE, "name" to (null to "Food")),
            )

        shown.map { it.title } shouldBe listOf("Restored", "Deleted", "Unarchived", "Archived")
        shown.all { it.changes.isEmpty() } shouldBe true
    }

    @Test
    fun `an update with nothing the user can see is not an entry`() {
        val shown =
            map(
                created(),
                budget("e2", t2, UPDATE, "anchor_date" to ("2026-11-01" to "2026-11-02")),
                budget("e3", t3, UPDATE, "custom_end_date" to (null to "2026-12-31")),
            )

        shown.map { it.title } shouldBe listOf("Created")
    }

    @Test
    fun `a row of another kind of record is not an entry`() {
        map(BudgetHistoryFixtures.otherKind("e1", t1)).size shouldBe 0
    }

    // --- Order and attribution

    @Test
    fun `entries are newest first whatever order they are given in, a time tie broken by the entry id`() {
        val shown =
            map(
                budget("b", t2, UPDATE, "name" to ("A" to "B")),
                budget("a", t2, UPDATE, "name" to ("B" to "C")),
                budget("z", t3, UPDATE, "name" to ("C" to "D")),
                budget("c", t1, UPDATE, "name" to ("X" to "A")),
            )

        shown.map { it.changes.single() } shouldBe
            listOf("Name C → D", "Name A → B", "Name B → C", "Name X → A")
    }

    @Test
    fun `an entry carries who and where, an unknown user or device reading as unknown`() {
        val known = map(budget("e1", t1, UPDATE, "name" to ("A" to "B"))).single()
        val stranger =
            map(
                BudgetHistoryFixtures.renamedBy("e2", t1, user = UserId("u-nobody"), device = DeviceId("d-nowhere")),
            ).single()

        known.byline shouldBe "by Akash on Pixel"
        known.time shouldBe "1 Nov 2026, 06:00"
        stranger.byline shouldBe "by unknown on unknown"
    }

    // --- Names the caller must read

    @Test
    fun `the records to name are those on either side of a scope change, with the users and devices`() {
        val refs =
            BudgetHistoryMapper.referencedIds(
                listOf(
                    budget("e1", t1, UPDATE, "category_ids" to ("c-a,c-b" to "c-b,c-c"), "tag_ids" to (null to "g-a")),
                    budget("e2", t2, UPDATE, "name" to ("A" to "B")),
                ),
            )

        refs.categories shouldBe setOf("c-a", "c-b", "c-c")
        refs.tags shouldBe setOf("g-a")
        refs.accounts shouldBe emptySet()
        refs.users shouldBe setOf(akash)
        refs.devices shouldBe setOf(pixel)
    }

    @Test
    fun `revisions sorted apart from the budget do not disturb the first-revision rule`() {
        val shown =
            map(
                revisionCreated("e3", t3, "2026-12-01", "90000", revision = REV_2),
                revisionCreated("e2", t1, "2026-11-01", "80000"),
                created(),
            )

        shown.map { it.changes.first() } shouldBe listOf("Limit ₹800.00 → ₹900.00 from 1 Dec", "Name Food")
    }
}
