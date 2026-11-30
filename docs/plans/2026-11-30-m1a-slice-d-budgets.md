# Plan: M1a slice D — Budgets (reviewed and consolidated)

| Field       | Value |
|-------------|-------|
| Date        | 2026-11-30 |
| Author      | architect |
| Status      | Draft (awaiting owner answers to §12) |
| Related ACs | PRD B-1, B-2, B-3, B-4, LN-1 (EMIs count), L-5 (transfers never count), L-11 (item portions), INT-2/L-8 (audit), INT-6 (derived totals) |
| Plan owner  | akashg (repo owner) |

Foundation: slices A, B and C are merged to `main` (`7fe1cf7`, PR #105). The database is at **v6** (`app/src/main/kotlin/dev/imagh/pft/app/data/PftDatabase.kt:66`, `const val VERSION = 6`), so slice D's schema change is **v6 → v7**, as the M1a plan's "As built (C)" note already says (`2026-10-28-m1a-core-ledger.md:318`) and the digest records ("D3 v7").

**Why this plan exists.** Slice D was specified in five places, all written before slice C was built:
- the M1a plan's steps D1..D4 ([`2026-10-28-m1a-core-ledger.md`](2026-10-28-m1a-core-ledger.md) §6 "Slice D", `:326-354`, and §4 row v7, `:174`);
- the itemised-transactions plan's "Later-slice deltas" for D2/D3 ([`2026-11-10-itemised-transactions.md`](2026-11-10-itemised-transactions.md) `:352-358`, §3.4 `:126-136`);
- the design-system plan's D4 consumption row, §3.4, §5.5 mockups and Q11 ([`2026-10-29-m1a-design-system.md`](2026-10-29-m1a-design-system.md) `:811`, `:265-284`, `:492-546`, `:986`);
- the Cobalt plan's D4, D5, D6 and D8 (budget meter, money colours, Budgets quick action, Budgets tab at position 3) ([`2026-11-25-m1a-cobalt-redesign.md`](2026-11-25-m1a-cobalt-redesign.md) `:117-153`);
- slice C's references to D (Q7, the "Budget chip", D5 "no `spendingLinesBetween`") ([`2026-11-18-m1a-slice-c-transactions.md`](2026-11-18-m1a-slice-c-transactions.md) `:44`, `:178`, `:262`, `:928`).

This plan reviews them against the code at `7fe1cf7` and makes **one** document an agent can be briefed from by section.
- **Still binding, cited, not repeated:** PRD B-1..B-4 and LN-1; M1a decisions §3.2 (derived totals, config by variability); IT §3.4's per-line counting rule; M1a Q7 (scope union); design plan Q11 (list + detail); Cobalt D5 (red only for over budget, amber at threshold), D6 (hidden, not disabled), D8 (tab order).
- **Replaced by this plan:** the step text and PR row for slice D in the M1a plan, and IT's D2/D3 deltas.
- **Where they conflict, this plan wins.** §2.2 lists every change and why.

Abbreviations: **M1a** = the M1a plan, **IT** = the itemised plan, **DS** = the design-system plan, **CR** = the Cobalt plan, **C** = the slice C plan. Decisions in §3 are **BD1..BD14** (so they never collide with step ids D1..D4f).

---

## 1. Requirement

**Need.** The owner runs the household's month in the app (slice C). Slice D adds budgets: a spending limit per period over all spending or over chosen categories and tags, with progress that is always derived from transactions (PRD B-1..B-4, INT-6).

**Done means:**
1. **Create and edit (B-1).** A budget has a name, a limit (paise), a period (weekly, monthly, or one custom date range) that starts on an anchor date, a scope (all spending, or one or more categories, sub-categories and tags; union, M1a Q7), and an alert threshold (default 80%). Every create, edit, archive, unarchive, delete and restore is audited and attributed (INT-2, L-8).
2. **Progress (B-2).** For the period shown, the app shows spent, limit, remaining (or "over by"), the percentage used, and a flag at or above the threshold (amber) and over the limit (red, CR D5). Percentages are integer basis points; no float takes part in any calculation.
3. **What counts.**
   - Only live EXPENSE transactions count; income and transfers never do (L-5). An EMI is an expense and counts (LN-1).
   - A category or tag scope counts each matching **item's** portion (IT §3.4, L-11). A parent category includes its sub-categories. An item that matches both a category and a tag of the scope counts once.
   - An overall budget counts each transaction's whole amount, once.
   - Unverified spend counts and is shown apart (B-3): a hatched segment on the meter and its own figure.
4. **History (B-4).** Each past period shows its own spent and **the limit that applied then**: editing the limit takes effect from the current period, and earlier periods keep their old limit.
5. **Screens.**
   - A **Budgets tab** at position 3 (Home · Transactions · Budgets · Accounts · More, CR D8): one row per active budget with a progress meter, an Archived section, and a FAB to create.
   - A **budget detail** (Dashboard header, DS Q11): hero "spent of limit", ‹ › and a header swipe through past periods, facts (period, what it covers, alert level, daily pace), past periods, this period's transactions (tap opens the transaction), the budget's history, and Edit / Archive.
   - **Home**: the balance card's budget meter and a Budgets quick action (CR D6).
6. **Gates.** `./gradlew check` is green with ≥ 90% coverage on `:core:budget` and `:core:ledger`. The v6→v7 migration passes on the JVM and on the encrypted file on `pft35`. Nothing logs an amount, a name or a budget's scope.

**Out of scope.**
- **Later milestones:** shared budgets (B-5, M2); budget alerts as notifications (S-5, M1b); budgets in Cashew import (slice I, after D-final); statistics (roadmap R-5).
- **Other slices:** "not neutralised by a loan" in the spending read arrives with the `neutralised_by_loan_id` column in F2 (§2.2 item 22).
- **Not built (§12 Q3):** a Budget chip in the Transactions filter sheet.
- **Not built:** rollover of unspent money between periods; per-budget reordering; shared-element motion from a budget row to its detail.

## 2. Current state

### 2.1 What D plugs into (reuse as is)

**Core write path and rules** (`core/ledger`)
- `AuditedWriter.create/update/delete/restore/archive/unarchive` (`audit/AuditedWriter.kt:49,77,107,121,138,158`); archive is `EntityMeta.archivedAt` (`entity/EntityMeta.kt:30`), not a column of its own.
- `EntityRepository` (`get`, `getLive`, `insert`, `update`; `entity/EntityRepository.kt:21-30`); `allLive()` is per repository (`category/CategoryRepository.kt:16`, `tag/TagRepository.kt:15`).
- `Validation.requireName`, `requireAmount`, `requireLive`, `nameKey` (C §2.1); `LedgerLimits.MAX_NAME_LENGTH = 100` (`validation/LedgerLimits.kt:13`).
- `LedgerError` is **sealed** (`validation/LedgerError.kt:16`): `:core:budget` cannot add subclasses. It reuses `BlankName`, `NameTooLong`, `AmountNotPositive`, `AmountTooLarge`, `NotFound`, `Deleted`, `Archived`, `KindMismatch`, `DuplicateName(what)` (`:96`) and `InvalidRange` (`:148`). No new error, so `LedgerErrorMapping.kt` does not change.
- `CategoryTree.withChildren(all, ids)` (`category/CategoryTree.kt:85`): a parent expands to its children.
- `NameBasedId.of(kind, vararg parts)` (`ids/NameBasedId.kt:30`): deterministic ids (used for line 1 of a transaction).
- `RecordNames(accounts, categories, tags)` (`query/RecordNames.kt:22`): names of records in any state, for history and the "Covers" fact.
- `TransactionFilter.window(zone, month)` (`query/TransactionFilter.kt:117-126`): the only place a local date becomes epoch ms.
- `LedgerEntry.Single(transaction, lines)` (`query/LedgerEntry.kt:21`): a transaction with **all** its live lines.
- `AuditQueries.forTransaction(id)` (`audit/AuditQueries.kt:9-17`).

**Core test fixtures** (`core/ledger/src/testFixtures/.../fakes/`)
- `LedgerTestKit`, `InMemoryEntityRepository` (runs `AuditFieldsCheck` on each write), `InMemoryLedgerStore`, `TestClock`, `shouldHaveAudited`.
- `InMemoryTransactionLineRepository` already joins to `InMemoryTransactionRepository` for "live line of a live transaction" (`InMemoryTransactionLineRepository.kt`); the new spending fake follows it.
- **There is no in-memory `TransactionQueries`.** Its Room implementation is tested in `app` only. This shapes BD3.

**Room** (`app/src/main/kotlin/dev/imagh/pft/app/data/`)
- `PftDatabase.VERSION = 6` (`PftDatabase.kt:66`; KDoc version list `:32-34`). `Migrations.MIGRATION_5_6` (`Migrations.kt:200`), `Migrations.ALL` (`:260`).
- `RoomTransactionQueries.read(window, filter, scope, sort, limit)` (`transaction/RoomTransactionQueries.kt:101-119`) fetches transactions, lines and tags from one bound-argument match (`TransactionQuerySql`, `NO_LIMIT = -1` at `:33`). BD3 reuses it unchanged.
- `RoomEntityRepository` + `MetaColumns`; join-table pattern `transaction_line_tag` with `AuditedTable(keysStoredIn = mapOf("tag_ids" to "transaction_line_tag"))` (`app/src/test/.../testing/AuditedTables.kt:44-48,138`).
- `AppServices` builds the graph (`di/AppServices.kt:51-152`; `transactionQueries` `:145`, `auditQueries` `:149`, `recordNames` `:152`).

**UI** (`app/src/main/kotlin/dev/imagh/pft/app/ui/`)

| Block | Where | Use in D |
|---|---|---|
| `EntityListScreen` (active + collapsible Archived section, FAB `add`, `loaded`, empty text, tab-bar clearance) | `common/EntityListScreen.kt:87-98` | the Budgets tab (BD10) |
| `EntityRow` / `RowAmount` | `common/EntityRow.kt:30,52` | budget rows; gains an optional `progress` (BD10) |
| `CollapsingHeaderScaffold` (`HeaderStyle.Dashboard`, `hero`, `heroCaption`, `period`) | `common/CollapsingHeaderScaffold.kt:195-207` | budget detail. **Its first production Dashboard consumer** (Home uses the greeting header, CR D9) |
| `HeaderPeriod(onPrevious, onNext)` | same file `:89-92` | past periods; has **no** "cannot step" state (BD11) |
| `MoneySemantic.Budget(state)`, `BudgetState {UNDER, AT_THRESHOLD, OVER}`, `moneyTone` | `common/MoneyTone.kt:35-55,79-93` | the stub the KDoc says D maps core's progress onto |
| `StatusChip` | `common/StatusChip.kt:29` | "81% · alert" / "Over" pill |
| `BudgetMeter(fraction, label)` and `BalanceCardModel.budget` | `home/BalanceCard.kt:120-128,144,263` | Home's meter, already built and contrast-tested (`ColorContrastTest.kt:297-299`); D only feeds it |
| `QuickActionRow` (Budgets "simply not passed until slice D") | `home/QuickActionRow.kt:76`; `home/HomeScreen.kt:125-134` | Budgets quick action |
| `Tab`, `TAB_ORDER` | `nav/Tab.kt:18-48` | insert `BUDGETS` at index 2 |
| `TransactionRow`, `DayGroup`, `TransactionRowMapper.toModel(entry, names, texts, onClick)` | `common/TransactionRow.kt`, `transactions/TransactionRowMapper.kt:54` | this period's transactions |
| `DeletedTransactionUndo` | `transactions/DeletedUndo.kt:35` | the detail is a new screen a transaction delete returns to |
| `AuditHistoryList`, `HistoryEntry` | `common/AuditHistoryList.kt:27`, `common/HistoryEntry.kt:15` | the budget's history (named consumer, M1a §3.4) |
| `EditFormScaffold`, `launchSave`, `NameField`, `AmountField`, `DateField`, `TagPicker`, `PftBottomSheet`, `TileGrid`, `selectionRing` | `common/*` | the budget form |
| `CategoryPicker` is **single choice** (`common/CategoryPicker.kt:76`); the filter sheet's multi-select `CategorySection` is **top-level only** and private (`transactions/FilterSheet.kt:180`) | | BD12 |
| `LogEvent.EntityKind {ACCOUNT, CATEGORY, TAG, TRANSACTION}` | `log/LogEvent.kt:92-104` | gains `BUDGET` |
| `FLAG_SECURE` on the single activity | `MainActivity.kt:28` | budget screens inherit it |

### 2.2 Review findings: what changes against the earlier plans

| # | Earlier text | Finding against the code | This plan |
|---|---|---|---|
| 1 | Brief: "the DB is no longer v6; renumber" | `PftDatabase.VERSION = 6` at `7fe1cf7`; M1a "As built (C)" says "next free version is v7 (D3)" | **No renumbering**: D3 is `MIGRATION_6_7`, `7.json`, `migrate6To7`, as M1a §4 planned |
| 2 | IT §3.4 / M1a D2: `TransactionQueries.spendingLinesBetween(range): List<SpendingLine>` | Not built (C Q7; M1a `:319`). Core has no in-memory `TransactionQueries`, so a core budget test could not run against it without faking seven unrelated methods. The detail list also needs the transaction and all its lines to draw a `TransactionRow` | New one-method core interface **`SpendingQueries.spendingBetween(window): List<LedgerEntry.Single>`** (BD3), implemented by `RoomTransactionQueries` through its existing `read` and by an in-memory fake. IT's per-line rule is applied in core over `Single.lines` |
| 3 | M1a §4 v7: one `budget_scope` table, `(budget_id, category_id or tag_id)` | Room needs a primary key; an either-or nullable pair needs a `CHECK`, which Room cannot declare (digest "Data") | Two join tables **`budget_category`** and **`budget_tag`**, mirroring `transaction_line_tag` and audited as `category_ids`/`tag_ids` via `keysStoredIn` (BD5) |
| 4 | M1a §4: `alert_threshold_pct` | Owner rule for this slice: percentages in basis points; F already plans `interest_rate_bps` | **`alert_threshold_bps`** INTEGER (BD7) |
| 5 | M1a §4: an `archived` column | Archive is `archived_at` in `MetaColumns` (`EntityMeta.kt:30`) | no own column |
| 6 | M1a §4: no overall flag (empty scope = overall) | A lost join row would silently widen a category budget to all spending | **`scope_kind`** (`OVERALL`/`SELECTED`); the mapper fails closed on a mismatch with the join rows (BD5) |
| 7 | M1a D2: one `BudgetService` doing lifecycle, progress, history and transactions | detekt: 6 constructor parameters for a service and 10 functions per class (digest "Build") | **`BudgetService`** (lifecycle) + **`BudgetProgressService`** (reads) + internal **`BudgetScopeCheck`** (BD4) |
| 8 | M1a §5: `BudgetCalculator.progress(budget, revisionLimit, txns, categoryTree)` over transactions | IT: count lines in scope, a transaction once overall | per-line counting in `BudgetCalculator` (BD8) |
| 9 | M1a D2: new budget errors implied | `LedgerError` is sealed in `:core:ledger` | reuse existing errors only; no `LedgerErrorMapping` change (§2.1) |
| 10 | M1a D2: "editing the limit adds a revision effective from the current period start" | Two edits in one period would add two revisions with the same start | Revision id is `NameBasedId.of("budget-revision", budgetId, effectiveFrom)`: a second edit in the period **updates** that revision (BD6) |
| 11 | M1a §5: `PeriodCalculator.periodContaining(budget, today, zone)` | Periods are calendar dates; the zone matters only when a period becomes epoch ms | `PeriodCalculator` takes no zone; **`TimeWindow.ofDates(first, last, zone)`** is extracted from `TransactionFilter.window` and reused (BD2) |
| 12 | DS §3.7 `PeriodSwitcher` (new in C4) | Already built as `HeaderPeriod` + header swipe (C §2.1) | reuse `HeaderPeriod` |
| 13 | M1a D4: "› is disabled on the current period" | `HeaderPeriod` has no disabled state | `HeaderPeriod` gains `canPrevious`/`canNext` (default true, so Transactions is unchanged) (BD11) |
| 14 | M1a D4: `BudgetsListScreen` + local `BudgetCard` | `EntityListScreen` already gives the sections, FAB, empty text, `loaded` and tab clearance; F3 (loans) and G2 (goals) need the same "row with a meter" | reuse `EntityListScreen`; `EntityRow` gains `progress: ProgressMeterModel?`. No `BudgetCard` (BD10) |
| 15 | DS §5.5 list mockup: subtitle "October · 3 days left · 4 active" | Budgets have different periods; one "days left" is wrong for most of them | subtitle "n active"; each row says its own days left |
| 16 | DS §5.5: "₹6,500/₹8,000" on a card | `EntityRow.trailing` is one figure | trailing = spent (`Budget(state)` semantic); "of ₹8,000.00 · ₹1,500.00 left" in the supporting line (BD10) |
| 17 | M1a D4: "an archived budget is not listed" | B2's pattern lists archived records in a collapsed section; B-4 says history is kept, so it must stay reachable | Archived section, openable detail with Unarchive (§12 Q9) |
| 18 | M1a D4: one UI PR | Several sessions' work (CLAUDE.md §8, one session per PR) | **D4a..D4f** (§6) |
| 19 | C amendment item 5: "Budget chip — slice D (D4)" | `TransactionFilter` is AND across dimensions while a scope is a union, and a period is not a month; a budget-aware filter would need `:core:ledger` to know budgets (a dependency cycle) | **not built**; the budget detail lists exactly what counts. Roadmap R-10 (§12 Q3) |
| 20 | M1a §3.4: `AuditHistoryList` consumers include the budget detail; M1a D4 has no history test | INT-2 | **D4e**: `AuditQueries.forBudget` + `BudgetHistoryMapper` |
| 21 | — | A transaction delete pops `transaction_deleted` to the screen it returns to, which must offer Undo (digest "Lists") | the budget detail shows `DeletedTransactionUndo` (D4d) |
| 22 | M1a §5: "EXPENSE, live, **not neutralised**" | `neutralised_by_loan_id` arrives in F2 (v9) | D builds "EXPENSE, live"; **F2 adds the neutralised predicate to `spendingBetween`** (forward delta, recorded in M1a F2 by P0) |
| 23 | M1a D2: `BudgetsViewModel → BudgetService.progress` | Tab roots that read twice at start caused `UncaughtExceptionsBeforeTest` (digest "Build", hang) | Budgets and detail ViewModels read once on creation and skip the first resume, like `HomeViewModel` (`home/HomeViewModel.kt:79-81`) |
| 24 | M1a: period, scope and anchor editability not stated | Changing a monthly budget to weekly breaks every revision's alignment | period type, anchor and custom end are **fixed at creation** (§12 Q1); scope is not versioned (§12 Q2) |
| 25 | M1a D2: "a mixed scope is the union (an OR, documented)" | IT §3.4: per line | union applied **per line**: a line counts once if its category is in scope **or** it carries a scoped tag |
| 26 | CR D6: Budgets quick action, meter "x% of budget · n days left" | `QuickActionRow` and `BudgetMeter` exist; Home's single read is one `runner.inTransaction` | D4f feeds both from `BudgetProgressService.homeMeter` inside Home's one read |
| 27 | This plan's first draft: D4f gives `HomeViewModel` a "7th constructor parameter" | `HomeViewModel` already takes six (`ui/home/HomeViewModel.kt:96-103`); detekt 1.23.7 `LongParameterList` flags a constructor at 7 (digest "Build": "a service tops out at 6") | D4f replaces `queries: TransactionQueries` with a plain holder **`HomeReads(transactions, budgets)`**; the budget detail ViewModel is capped at six up front (D4d) |

## 3. Design & decision

**BD1 — Module.** `:core:budget` (Kotlin/JVM, `pft.kotlin-core` plugin, JaCoCo ≥ 90%) depends on `:core:ledger` (`api`) and, for tests, `testFixtures(project(":core:ledger"))`. Package `dev.imagh.pft.budget` with sub-packages `period/`, `scope/`. `BudgetId` and `BudgetRevisionId` go in `:core:ledger`'s `ids/Ids.kt` (M1a §3.1: "IDs and audit live in ledger"), which also lets `AuditQueries.forBudget` live beside `forTransaction`. `app` adds `implementation(project(":core:budget"))` next to `:core:ledger` (`app/build.gradle.kts:110`).

**BD2 — Periods (pure, no zone).**
- `enum class PeriodType { WEEKLY, MONTHLY, CUSTOM }`; `data class BudgetSchedule(type, anchor: LocalDate, customEnd: LocalDate?)`, validated: `customEnd` only and always for CUSTOM, `anchor ≤ customEnd`, years 1..9999 (as `TransactionFilter`) → else `InvalidRange`.
- `data class BudgetPeriod(start: LocalDate, endInclusive: LocalDate)` with `days` and `contains(date)`.
- **MONTHLY**: period *k* starts in month `anchor + k` on day `min(anchor.dayOfMonth, lengthOfMonth)`; it ends the day before the next start (an anchor on the 31st starts on 28/29 Feb, 31 Mar, 30 Apr...). **WEEKLY**: 7-day periods from the anchor. **CUSTOM**: one period `[anchor, customEnd]`.
- `object PeriodCalculator`: `containing(schedule, date): BudgetPeriod?` (null before the anchor, or outside a custom range), `first`, `previous(schedule, period)` (null at the first), `next` (null for CUSTOM and past year 9999), `shown(schedule, today)` = containing ?: first (today before the anchor) ?: the custom period (ended), and `previousPeriods(schedule, period, n)` (newest first, stops at the first).
- `TimeWindow.ofDates(first, lastInclusive, zone)` (new, `ledger/query/TimeWindow.kt`) is `[first at start of day, lastInclusive + 1 at start of day)`; `TransactionFilter.window` is refactored onto it, so there is one place a date becomes epoch ms.

**BD3 — The spending read (`SpendingQueries`).** In `ledger/query/`:
```kotlin
interface SpendingQueries {
    /** Live EXPENSE transactions with occurred_at in [window], each with all its live lines, newest first. Uncapped. */
    suspend fun spendingBetween(window: TimeWindow): List<LedgerEntry.Single>
}
```
- **Room**: `RoomTransactionQueries` implements it too (no new Room class, no constructor change): `read(window, TransactionFilter(types = setOf(EXPENSE)), emptySet(), TransactionSort.DEFAULT, NO_LIMIT)` inside `runner.inTransaction`, then `filterIsInstance<Single>()` (with EXPENSE only, no transfer can appear). Every value stays a bound argument (`TransactionQuerySql`).
- **Fake**: `InMemorySpendingQueries(transactions, lines)` in `:core:ledger` testFixtures, joined like `InMemoryTransactionLineRepository`, returning entries newest first with lines by position.
- **Abstraction bar.** This is a persistence boundary (core → Room), the same kind as every repository interface here, with two implementations (Room and the in-memory fake that every core repository has). It is not added to `TransactionQueries` because that would force a seven-method fake on core tests for one method. Consumers: budgets now, statistics (roadmap R-5) later.
- **Shape change from IT.** IT's flat `SpendingLine(transactionId, occurredAt, amount, categoryId, tagIds, state)` is exactly what `Single(transaction, lines)` carries; returning the entry lets the detail list draw `TransactionRow` with no second read.

**BD4 — Services: two concrete services and one internal check.**
- **`BudgetService(runner, writer, budgets, revisions, scopeCheck, ids)`**: `create(draft)`, `edit(id, edit, today)`, `archive`, `unarchive`, `delete`, `restore`, `get(id): BudgetWithLimit?` (the budget and its current limit), `lists(): BudgetLists(active, archived)`.
- **`BudgetProgressService(runner, budgets, revisions, spending, categories)`**: `overview(today, zone): List<BudgetSummary>` (every active budget's shown period, for the tab), `detail(id, period, today, zone): BudgetDetail` (progress, counted entries, `canPrevious`/`canNext`), `history(id, before, count, zone): List<PeriodProgress>`, `homeMeter(today, zone): BudgetSummary?`. Each call is one `runner.inTransaction` and **one** `spendingBetween` over the union window of the periods it needs, bucketed in core.
- **`internal class BudgetScopeCheck(categories, tags)`**: validates scope references **only where they change** (as `TransactionLines` does for lines): a new category must exist, be live, not archived, and be EXPENSE kind (`NotFound`/`Deleted`/`Archived`/`KindMismatch`); a new tag likewise. An archived or deleted reference already in the scope may stay. It is public with `internal` operations so a public constructor can take it (digest "Build").
- No interface on any of the three: one implementation each.

**BD5 — Model.**
- `Budget(meta, name, schedule: BudgetSchedule, scope: BudgetScope, alertThresholdBps: Int) : LedgerEntity`; `auditFields()` = `name`, `period_type`, `anchor_date`, `custom_end_date`, `scope_kind`, `category_ids`, `tag_ids` (sorted, joined with `,`, as a line's `tag_ids`), `alert_threshold_bps`.
- `BudgetScope(categoryIds: Set<CategoryId>, tagIds: Set<TagId>)`; `isOverall` when both are empty. The stored `scope_kind` is derived from it, and the Room mapper refuses (fails closed, message names the column) `SELECTED` with no rows or `OVERALL` with rows.
- `BudgetRevision(meta, budgetId, effectiveFrom: LocalDate, limit: Paise) : LedgerEntity`; audited `budget_id`, `effective_from`, `limit_amount`.
- `BudgetDraft(name, schedule, limit, scope, alertThresholdBps)` for create; `BudgetEdit(name, limit, scope, alertThresholdBps)` for edit (no period fields, §12 Q1). `validated()` pure, as `CategoryDraft.validated()`.
- Names: `requireName(MAX_NAME_LENGTH)`; unique among live (not deleted) budgets by `Validation.nameKey` → `DuplicateName("budget")` (digest "Core": nameKey "reused by ... budgets"). Limit: `requireAmount`. Scope: at most `BudgetLimits.MAX_SCOPE_ITEMS = 50` ids in total → `InvalidRange`.

**BD6 — Limit revisions (B-4).**
- Create writes revision 1 with `effectiveFrom = first period start` (the anchor).
- Edit with a changed limit writes the revision for `effectiveFrom = PeriodCalculator.shown(schedule, today).start`: insert if none, update if that period already has one (same deterministic id). An unchanged limit writes nothing (`AuditedWriter.update` no-op detection).
- The limit for a period is the live revision with the greatest `effectiveFrom ≤ period.start` (pure `Revisions.limitFor`); none is a stored-data bug → `IllegalStateException` (fail closed, no content).
- Delete tombstones the budget only; revisions stay as they are (like lines under a deleted transaction).

**BD7 — Arithmetic (money in paise, percentages in basis points; no float).**
- `spent = Σ counted`, split into `verified` and `unverified` by the transaction's `state` (B-3); `Paise.plus` is exact.
- `remaining = limit − spent` (signed `Paise`; negative means over).
- `thresholdAmount = ceil(limit × alertThresholdBps / 10_000)`, in `Long` (≤ 1e13 × 1e4 fits). `status = OVER` if `spent > limit`, else `AT_THRESHOLD` if `spent ≥ thresholdAmount`, else `UNDER`. States compare paise, never a rounded percentage.
- `usedBps = spent × 10_000 / limit`, floored, capped at `BudgetLimits.MAX_USED_BPS = 100_000` (computed as the cap when `spent ≥ 10 × limit`, so the multiplication cannot overflow). Display only.
- `alertThresholdBps` in `1..10_000`, default `BudgetLimits.DEFAULT_ALERT_THRESHOLD_BPS = 8_000` (static default → typed constant; the per-budget value is DB data, audited; CLAUDE.md §3.5).
- **Daily pace** (`DailyPace.of(period, remaining, today): Paise?`): for a period containing today, `floor(remaining / daysLeft)` with `daysLeft = endInclusive − today + 1` (local dates, so DST cannot shift it); null when `remaining ≤ 0` or the period is not current.
- The UI converts `usedBps` to a `Float` **only** to size a bar (`min(usedBps, 10_000) / 10_000f`); no label or rule reads that float.

**BD8 — Counting (BudgetCalculator, pure).**
- Resolve the scope once: `categories = CategoryTree.withChildren(categories.allLive(), scope.categoryIds)`, `tags = scope.tagIds`.
- **Overall**: `counted(entry) = entry.transaction.amount` (once).
- **Selected**: `counted(entry) = Σ line.amount over lines where line.categoryId in categories || line.tagIds ∩ tags ≠ ∅` (each line at most once).
- `BudgetEntry(entry: LedgerEntry.Single, counted: Paise)` for every entry with `counted > 0`, newest first; Σ `counted` = `spent`, for current and past periods (IT D2 delta).
- `BudgetProgress(period, limit, spent, verified, unverified, remaining, usedBps, thresholdAmount, status, dailyPace)`.

**BD9 — Ordering and lists.** `lists()` returns active and archived budgets, overall ones first, then by `nameKey`, then id (total order, digest "Lists": tie-break in core). `overview` keeps that order.

**BD10 — The Budgets tab reuses `EntityListScreen`.**
- `ProgressMeter` (new, shared, `ui/common`): a track, a verified fill in the status tone, a **hatched** unverified segment after it (B-3, never colour alone), and a threshold tick. Input `ProgressMeterModel(verifiedBps, unverifiedBps, thresholdBps, tone: MoneyTone, label: String)`; the bar is decorative and `label` is what TalkBack says. Named consumers: budget rows and detail (D), loan (F3), goal (G2), so it meets M1a §3.4.
- `EntityRow` gains `progress: ProgressMeterModel? = null`, drawn under the supporting line. Default null: every other list and golden is unchanged.
- A budget row: glyph (the single scoped category's glyph, else a budget symbol), title = name, supporting = "of ₹8,000.00 · ₹1,500.00 left · 9 days left" (or "Over by ₹1,200.00"), trailing = `RowAmount(spent, MoneySemantic.Budget(state))`, progress = the meter. `BudgetRowMapper` maps core `BudgetStatus` → UI `BudgetState` with an exhaustive `when` (the stub's KDoc, `MoneyTone.kt:40-44`, planned exactly this) and passes magnitudes only (DS5 amount contract).
- The card on Home keeps its own `BudgetMeter` (on-card colours, CR D4); D only feeds it.

**BD11 — The budget detail.**
- `CollapsingHeaderScaffold(style = Dashboard)`: title = name, subtitle = the period ("1–30 Nov 2026"), hero = `MoneyText(spent, Budget(state), Hero)`, caption "of ₹8,000.00 · ₹1,500.00 left" / "of ₹3,000.00 · over by ₹1,200.00", `period = HeaderPeriod(onPrevious, onNext, canPrevious, canNext)`.
- `HeaderPeriod` gains `canPrevious: Boolean = true` and `canNext: Boolean = true`: a false side draws its chevron disabled (spoken as disabled) and the swipe that way does nothing. This is a boundary of the stepper, not a hidden destination, so CR D6 does not apply.
- Body: `ProgressMeter` + `StatusChip` + "₹560.00 unverified" (only when > 0); facts `GroupedSection` (Period, Covers with names from `RecordNames`, a deleted one marked, Alert at, Daily pace); "Past periods" (`history`, `BudgetLimits.HISTORY_PERIODS = 6`, tap jumps to that period); "This period · n transactions" in `DayGroup`s of `TransactionRow`s whose amount is the **counted** portion, with "of ₹2,000.00" in the meta when partial (§12 Q5); History (D4e). `BottomActionBar(Archive, Edit)`; an archived budget shows `Unarchive` only.
- The shown period lives in `SavedStateHandle` as its start date (ISO text), read as untrusted: a value that does not parse or is not a period start of this budget falls back to the current period.

**BD12 — The form.** `BudgetEditScreen` on `EditFormScaffold` + `launchSave`: name (`NameField`), limit (`AmountField`, not the keypad: the keypad is the transaction form's top-level amount), period (segmented Weekly/Monthly/Custom, create only), "Starts on" (`DateField`) and "Ends on" (CUSTOM only), scope ("All spending" or "Choose" → categories and tags), alert at (whole percent 1–100, ASCII digits only, default 80, stored × 100). Category scope uses a new **local** `CategoryScopePicker` (`ui/budgets`, multi-select over top-level **and** sub-categories, `selectable(role = Checkbox)` in one `selectableGroup`, archived-but-selected shown marked, as `TagPicker` does); it has one consumer, so it is not shared. Tags use `TagPicker` as is.

**BD13 — Navigation.** `Tab.BUDGETS(Routes.BUDGETS_TAB, Routes.BUDGETS, PftSymbol.DONUT_SMALL, R.string.tab_budgets)` inserted at index 2 of `TAB_ORDER` (an insert, never a move). `budgets_tab` holds `BUDGETS`, `BUDGET_DETAIL/{id}` and `BUDGET_EDIT?id=`. The detail opens the transaction detail (a direct child of `MAIN`). Home's Budgets quick action calls `selectTab(Tab.BUDGETS)`. The symbol is imported through `tools/material-symbols` (§12 Q7).

**BD14 — Abstraction check.** New interfaces: `BudgetRepository`, `BudgetRevisionRepository` (core → Room boundary, like every repository) and `SpendingQueries` (BD3). Each has a Room implementation and an in-memory fake. New shared blocks: `ProgressMeter` and the `EntityRow.progress` slot (three named consumers). Everything else is concrete and local: two services, an internal check, pure `PeriodCalculator`/`BudgetCalculator`/`DailyPace`. **Rejected:** a period-strategy interface per type (an exhaustive `when` over three values is clearer), a generic "progress entity" base, a local `BudgetCard`, and a budget-aware `TransactionFilter`.

## 4. Data model & schema

**v7 (D3), `MIGRATION_6_7`.** SQL is copied from the exported `7.json`, never written from memory (digest "Data"). No `CHECK` constraints: rules live in core and the mappers.

| Table | Columns | Keys and indexes |
|---|---|---|
| `budget` | `MetaColumns` (id, created_at, updated_at, created_by_user_id, created_on_device_id, deleted_at, archived_at); `name TEXT NOT NULL`; `period_type TEXT NOT NULL` (WEEKLY/MONTHLY/CUSTOM); `anchor_date TEXT NOT NULL` (ISO `yyyy-MM-dd`); `custom_end_date TEXT NULL`; `scope_kind TEXT NOT NULL` (OVERALL/SELECTED); `alert_threshold_bps INTEGER NOT NULL` | PK `id` |
| `budget_category` | `budget_id TEXT NOT NULL`, `category_id TEXT NOT NULL` | PK (`budget_id`, `category_id`); FK → `budget`, FK → `category` (Room default action, as `category`); index (`category_id`) |
| `budget_tag` | `budget_id TEXT NOT NULL`, `tag_id TEXT NOT NULL` | PK (`budget_id`, `tag_id`); FK → `budget`, FK → `tag`; index (`tag_id`) |
| `budget_revision` | `MetaColumns`; `budget_id TEXT NOT NULL`; `effective_from TEXT NOT NULL` (ISO date); `limit_amount INTEGER NOT NULL` (paise, > 0 enforced in core and mapper) | PK `id` (deterministic, BD6); FK → `budget`; index (`budget_id`, `effective_from`) |

- **Mappers fail closed** on an unknown `period_type`/`scope_kind`, an unparsable date, a CUSTOM without `custom_end_date` (or a non-CUSTOM with one), a `scope_kind` that disagrees with the join rows, a non-positive `limit_amount` and a threshold outside `1..10_000`. Messages name the column, never the value.
- **Audit**: `budget` and `budget_revision` are entity tables in `AuditedTables`; `budget_category` and `budget_tag` are `notEntityTables`, with `keysStoredIn = mapOf("category_ids" to "budget_category", "tag_ids" to "budget_tag")`. The Room budget repository writes the row and its join rows in one `runner.inTransaction` (it nests).
- **FTS**: the migration writes no FTS content table, so it needs no `rebuild`; the migration test still expects the eight `room_fts_content_sync_*` triggers after it (digest "Data").
- **Canonical schema**: the core models are canonical; Room entities are persistence DTOs.
- **Forward deltas**: E3 is v8, F2 v9 (and adds "not neutralised" to `spendingBetween`), G1 v10.

## 5. Flows

**Create.** `BudgetEditScreen` → `BudgetEditViewModel.save()` → `PaiseParser`/field checks at the UI boundary → `BudgetService.create(draft)` → `draft.validated()` (name, limit, schedule, threshold, scope size) → `runner.inTransaction { name unique; scopeCheck.requireNewRefs(...); writer.create(budget) [row + join rows]; writer.create(revision 1) }` → Room → SQLCipher. Two audit entries (budget, revision), attributed.

**Progress (tab).** `BudgetsViewModel` (reads once on creation, again on each resume after the first) → `BudgetProgressService.overview(today, zone)` → `runner.inTransaction { budgets.allLive() active; for each, PeriodCalculator.shown(schedule, today) and Revisions.limitFor(period); one spending.spendingBetween(TimeWindow.ofDates(min start, max end, zone)); BudgetCalculator per budget over the entries inside its period }` → `List<BudgetSummary>` → `BudgetRowMapper` → `EntityRow` with `ProgressMeterModel`.

**Detail and past periods.** `BudgetDetailViewModel(id, shownStart from SavedStateHandle)` → `detail(id, period, today, zone)` + `history(id, before = period, count = 6, zone)` (+ `AuditQueries.forBudget(id)` from D4e) → ‹ moves to `PeriodCalculator.previous`, › to `next` (never beyond the current period).

**Edit the limit.** `edit(id, edit, today)` → validated → `runner.inTransaction { scope refs that changed; writer.update(budget); if limit changed: upsert revision(effectiveFrom = shown(today).start) }`. Last month keeps its limit (B-4).

**Home.** `HomeViewModel.refresh()` adds `budgets.homeMeter(today, zone)` inside its existing single `runner.inTransaction` → `BalanceCardModel.budget = BudgetMeter(fraction, label)`.

## 6. Implementation steps (TDD-ordered)

**Conventions** (as C §6):
- Core tests are Kotest FunSpec under `core/budget/src/test/kotlin/dev/imagh/pft/budget/<pkg>/` (property tests with `kotest-property`, already in the catalogue). Ledger additions are tested under `core/ledger/src/test/...`. In-memory budget repositories live in `core/budget/src/test/.../fakes/` (one consumer); `InMemorySpendingQueries` lives in `:core:ledger` testFixtures (budgets now, statistics later).
- App JVM tests are Robolectric under `app/src/test/kotlin/dev/imagh/pft/app/`, with `HostedComposeRule`, `awaitMain`, real in-memory Room through `RoomTestKit`. Flow tests close the database with `PftDatabase.closeWhenIdle()`.
- Migration tests go in `app/src/testDebug/.../data/MigrationTest.kt`; instrumented tests run on `pft35`.

**Every step:**
- **Start.** Read `docs/learnings/DIGEST.md`; run `graphify query` before reading source; check this step against `main`/the base (digest "Docs": drift since the plan).
- **Tests.** Gradle in the background only (`bash tools/agent/check-retry.sh <worktree> <tag>`). `./gradlew :core:budget:check` (or `:core:ledger:check`) before a core commit.
- **Proof.** Mutation-check each guard and see red first (digest "Test quality"); refusal tests assert no row **and** no audit entry.
- **Wrap-up.** New `*Samples.kt` prefixes go to `mustBeRemoved` (`app/build.gradle.kts`); a learnings entry; `graphify update .` when structure changed.
- **Schema PR (D3).** `EncryptedMigrationTest` and `EncryptedDatabaseTest` together on `pft35`; they must fail with "A migration from 1 to 7 was required but not found" when the migration is removed.

### Step P0 — Record this plan (docs only)
- **Edits:** this file; a pointer block under M1a §6 "Slice D" (`:326`) and in its PR row (`:446`) and §4 row v7 (`:174`: two join tables, `alert_threshold_bps`, `scope_kind`); a pointer under IT "Later-slice deltas" D2/D3 (`:353-358`); a forward note on M1a F2 (`:384`) that F2 adds "not neutralised" to `spendingBetween`; PRD §6.2 row **R-10** if the owner defers the Budget chip (§12 Q3); a learnings entry for §2.2.
- **Tier:** T0.

### Step D1 — `:core:budget` and period maths. Uses BD1, BD2
- **Red:**
  - `period/PeriodCalculatorTest`: MONTHLY anchored on the 1st gives calendar months; anchored on the 31st starts on 31 Jan, 28 Feb (29 in 2028), 31 Mar, 30 Apr; anchored on the 15th spans two calendar months. WEEKLY with a Monday anchor gives Mon–Sun. CUSTOM is one range; a date outside it → null. A date before the anchor → null. `previous(first)` → null; `next` of CUSTOM → null; `shown` before the anchor is the first period and after a custom range is that range. `previousPeriods(p, 6)` stops at the first.
  - Properties (`checkAll` over anchors in years 1900..2200 and offsets): for any date ≥ anchor, exactly one period contains it (MONTHLY, WEEKLY); `next(p).start == p.endInclusive + 1`; `previous(next(p)) == p`; a period is never empty.
  - `period/BudgetScheduleTest`: CUSTOM without an end, a non-CUSTOM with one, an end before the anchor, a year outside 1..9999 → `InvalidRange`.
- **Green:** `settings.gradle.kts` `include(":core:budget")` (after `:42`); `core/budget/build.gradle.kts` (copy of `core/ledger`'s plugin block, `api(project(":core:ledger"))`, `testImplementation(testFixtures(project(":core:ledger")))`, `kotest-property`); `core/budget/gradle.lockfile` and verification metadata per `build-logic/README.md` "Refreshing pins" (additions only); `period/{PeriodType,BudgetSchedule,BudgetPeriod,PeriodCalculator}.kt`.
- **Refactor:** none.
- **Docs:** `core/budget/README.md` (all seven sections; Configuration: none yet), `docs/architecture/code-structure.md` (module list and layout), `docs/architecture/overview.md:30` ("`budget` exists").
- **Tier:** T2 (pure, property-tested maths; the new module is a copy of an existing build file).

### Step D2a — The spending read. Uses BD2 (`TimeWindow.ofDates`), BD3
- **Red:**
  - `ledger/query/TimeWindowTest`: `ofDates(d, d, Asia/Kolkata)` is one day; across a DST change in `Europe/London` the window is 23 or 25 hours; `TransactionFilterTest` stays green after the refactor (behaviour-preserving).
  - `ledger/fakes/InMemorySpendingQueriesTest` (testFixtures are tested like code): only live EXPENSE transactions; income and both transfer legs absent; a deleted transaction absent; the window is half open (an expense at `endMs` is out, at `startMs` in); all live lines, a tombstoned line absent; newest first.
  - `app/.../data/transaction/RoomSpendingQueriesTest` (real Room through `TransactionService`/`TransferService`): the same cases, plus an itemised expense returns all its lines with their tags, no cap (more than `MAX_SEARCH_RESULTS` = 500 expenses in the window all return), and a mutation of the type predicate (drop `types`) makes it fail.
- **Green:** `ledger/query/{TimeWindow (ofDates), SpendingQueries}.kt`; `ids/Ids.kt` gains `BudgetId`, `BudgetRevisionId`; `RoomTransactionQueries : TransactionQueries, SpendingQueries`; testFixture `InMemorySpendingQueries`; `AppServices.spendingQueries: SpendingQueries = transactionQueries`.
- **Refactor:** `TransactionFilter.window` uses `TimeWindow.ofDates`.
- **Docs:** `core/ledger/README.md` (Public interface: `SpendingQueries`, `TimeWindow.ofDates`, the new ids); `app/README.md` `data/transaction` section.
- **Tier:** T3 (a query over the money read path; touches `data/`).

### Step D2b — Budget model and lifecycle. Uses BD4, BD5, BD6, BD9
- **Red:**
  - `BudgetTest`, `BudgetRevisionTest`: fully populated instances pass `shouldHaveCompleteAuditFields()`; `category_ids`/`tag_ids` are sorted and joined with `,`; enums audited by name.
  - `BudgetDraftTest` (pure): blank name → `BlankName`; 101 characters → `NameTooLong(100)`; limit 0 → `AmountNotPositive`; above `MAX_AMOUNT` → `AmountTooLarge`; threshold 0 or 10_001 → `InvalidRange`; 51 scope ids → `InvalidRange`.
  - `BudgetServiceTest` (over `LedgerTestKit` + in-memory budget repositories):
    - `create` stores the budget and revision 1 (`effectiveFrom = anchor`), both audited (CREATE) and attributed; overall when the scope is empty;
    - a duplicate name (case and spaces differ) → `DuplicateName("budget")`, a deleted budget's name is free again;
    - an INCOME category → `KindMismatch`; an archived or deleted category or tag on create → `Archived`/`Deleted`; an unknown id → `NotFound` (each: no row, no audit);
    - `edit` keeps an archived category already in scope but refuses adding one;
    - `edit` of the limit on 10 Dec (monthly, anchor 1 Nov) writes a revision effective 1 Dec; a second edit on 20 Dec **updates** it (one revision row, an UPDATE audit); November's limit is unchanged (B-4);
    - `edit` with nothing changed writes nothing; a name-only edit writes no revision;
    - `archive`, `unarchive`, `delete`, `restore` are audited and idempotent; delete leaves revisions as they are;
    - `lists()` puts overall budgets first, then by name, ties by id (fixture order, id order and expected order all disagree, digest "Test quality").
- **Green:** `{Budget,BudgetScope,BudgetDraft,BudgetEdit,BudgetRevision,Revisions,BudgetLimits,BudgetLists,BudgetWithLimit,BudgetRepository,BudgetRevisionRepository,BudgetService}.kt`, `scope/BudgetScopeCheck.kt`; test fakes `InMemoryBudgetRepository`, `InMemoryBudgetRevisionRepository` (extend `InMemoryEntityRepository`).
- **Refactor:** none expected; if `BudgetService` nears 10 functions, move pure checks to extension functions (digest "Core").
- **Docs:** `core/budget/README.md` (Public interface, Data it owns, Configuration: `BudgetLimits` and the per-budget threshold).
- **Tier:** T2 (follows B's entity-service pattern; the revision rule is the new part).

### Step D2c — Counting, progress, pace and the read service. Uses BD7, BD8, BD4 (`BudgetProgressService`)
- **Red:**
  - `BudgetCalculatorTest` (pure, entries built by hand):
    - overall counts every expense's whole amount once, uncategorised lines included, an EMI expense in the `LOAN_EMI` system category included (LN-1);
    - a category scope counts only the in-scope line of an itemised Rs 2,000 transaction (Rs 1,200); the overall budget counts Rs 2,000 once (IT);
    - a parent category includes its sub-category's lines; a sub-category scope does not include its parent's lines;
    - a tag scope matches a line carrying any scoped tag; a line matching both a scoped category and a scoped tag counts once;
    - verified and unverified are split by the transaction's state and sum to spent (B-3);
    - remaining can be negative; `status`: just under the threshold amount → UNDER, exactly at it → AT_THRESHOLD, exactly at the limit → AT_THRESHOLD, one paisa over → OVER (each boundary mutated to prove it bites);
    - `thresholdAmount` rounds up (limit Rs 0.99 at 80% → 80 paise, not 79);
    - `usedBps` floors and caps at 100_000 with `Paise.MAX_AMOUNT`-sized spends (no overflow; property test against a `BigInteger` reference);
    - `BudgetEntry` list: newest first, zero-count entries absent, Σ counted == spent (property test over random scopes and entries).
  - `DailyPaceTest`: remaining ÷ days left counting today, floored (Rs 100 over 3 days → Rs 33.33); last day = remaining; remaining ≤ 0 → null; a past or future period → null; a DST month in `Europe/London` gives the same days as the calendar.
  - `BudgetProgressServiceTest` (`LedgerTestKit` + `InMemorySpendingQueries`, expenses written through `TransactionService`): `overview` returns each active budget's shown period with the right limit; a deleted transaction drops out; an income and a transfer never count; `detail(..., past period)` uses that period's revision limit after an edit (B-4) and its entries sum to its spent; `history(id, before, 6)` is newest first and stops at the first period; `homeMeter` picks the oldest active overall budget (§12 Q4) and is null when none; a spending fake that counts calls proves `overview` and `history` each read **once**.
- **Green:** `{BudgetCalculator,BudgetProgress,BudgetStatus,BudgetEntry,DailyPace,BudgetSummary,BudgetDetail,PeriodProgress,BudgetProgressService}.kt`.
- **Refactor:** none.
- **Docs:** `core/budget/README.md` (counting rules, arithmetic, "Behaviours worth knowing").
- **Tier:** T3 (money arithmetic: exactness, overflow, the Σ counted = spent invariant).

### Step D3 — Room v7. Uses §4, BD5, BD6
- **Red:**
  - `RoomBudgetRepositoryTest`: round trip of an overall and a selected budget (join rows written and read back); a scope edit replaces join rows in one transaction (fail the join write after the row write: nothing changes, digest "all or nothing"); each fail-closed mapper case from §4 throws with the column name only.
  - `RoomBudgetIntegrationTest` (real Room through `AppServices`/`RoomTestKit`): create "Groceries Rs 8,000 monthly" and add expenses through `TransactionService`; `overview` reflects them; a deleted transaction drops out; one itemised expense counts its Groceries line only; an overall budget counts it whole; a transfer and an income do not count; `breakdownMismatchCount() == 0`.
  - `MigrationTest.migrate6To7` (`src/testDebug`, `MigrationTestSupport`): v6 data survives, the four tables exist with the exported columns, audit triggers and the eight FTS sync triggers survive.
  - `AuditColumnsCheck`/`AuditedTables`: the new tables are accounted for (fails if `budget_tag` is left out of `notEntityTables`).
  - `pft35`: `EncryptedMigrationTest` + `EncryptedDatabaseTest` together.
- **Green:** `app/.../data/budget/{BudgetEntity,BudgetCategoryEntity,BudgetTagEntity,BudgetRevisionEntity,BudgetDao,BudgetRevisionDao,BudgetMapper,BudgetRevisionMapper,RoomBudgetRepository,RoomBudgetRevisionRepository}.kt`; `PftDatabase` entities, DAOs, `VERSION = 7`, KDoc `:32-34`; `MIGRATION_6_7` in `Migrations.ALL`; `app/schemas/.../7.json` (trailing newline); `SampleDatabase` lists the new entities; `AuditedTables`; `AppServices`: `budgetRepository`, `budgetRevisionRepository`, `budgets`, `budgetProgress`.
- **Refactor:** none.
- **Docs:** `docs/architecture/data-model.md` "Version 7 (D3)" and the version table (`:244`); `app/README.md` `data/budget`.
- **Tier:** T3 (schema and migration).

### Step D4a — `ProgressMeter` and the `EntityRow` progress slot. Uses BD10
- **Red:**
  - `ProgressMeterTest`: the verified fill and the unverified segment have the widths their basis points give (geometry by test tag); the unverified segment is hatched (a `drawToBitmap` pixel pattern alternates; a no-hatch mutation fails); the threshold tick sits at its bps; over 100% the fill is full; the bar has no semantics and the node speaks `label` once.
  - `EntityListScreenTest`: a row with `progress` draws the meter under its supporting line and speaks the label once; a row without it is unchanged.
  - `ColorContrastTest`: for every `ThemePalette`, both modes, on the island: each tone's fill vs the track ≥ 3:1, the tick vs the track ≥ 3:1, the hatch's two colours distinguishable (bites proved by mutating one value).
  - Goldens in a **new** class `ProgressMeterScreenshotTest` (under, at threshold, over, with unverified; light and dark; 200% font). Existing goldens must not move (`git diff --stat app/src/test/screenshots` empty apart from the new files).
- **Green:** `ui/common/{ProgressMeter,ProgressMeterModel}.kt`; `EntityRow.progress`; `EntityListScreen` draws it; a catalogue sample.
- **Refactor:** none.
- **Docs:** `docs/architecture/design-system.md` (component inventory), `docs/architecture/code-structure.md` (shared building blocks), `app/README.md` `ui/common`.
- **Tier:** T2 (new shared component, accessibility, contrast).

### Step D4b — Budgets tab and list. Uses BD9, BD10, BD13
- **Red:**
  - `BudgetRowMapperTest` (pure): UNDER/AT_THRESHOLD/OVER map to `BudgetState`; an over budget passes the overspend as a magnitude with OVER, never a negative `Paise` (DS5); supporting text for under, over and "starts on" (before the anchor); meter label words ("81% used · alert at 80%").
  - `PftTabBarTest`/`TabNavigationFlowTest`: five tabs in the order Home, Transactions, Budgets, Accounts, More; each ≥ 48dp at 320dp width; re-tapping Budgets pops to its root.
  - `BudgetsFlowTest` (nav host, real in-memory Room; budgets seeded through `AppServices.budgets` because the form lands in D4c): "Groceries Rs 8,000 monthly" with a Rs 6,500 Groceries expense shows one row at 81% with the alert pill; a seeded unverified expense shows the hatched segment and its words; each active budget has one row; Archive moves the row to the Archived section; Unarchive brings it back; Delete (from an archived row) offers Undo and Undo restores it; the empty state shows with no budgets; `loaded` gates the empty text.
  - The ViewModel reads once at start (a counting wrapper over `BudgetProgressService` sees one read before the first resume).
- **Green:** `ui/nav/{Tab (BUDGETS), Routes, BudgetRoutes}.kt`, `TAB_ORDER` insert; `ui/budgets/{BudgetsScreen,BudgetsViewModel,BudgetsActions,BudgetRowMapper}.kt`; `PftSymbol.DONUT_SMALL` via `tools/material-symbols` (its own commit, re-recording only the six `category-glyph-symbols-*` goldens, digest "Compose"); strings; `LogEvent.EntityKind.BUDGET` with `EntityActionFailed` (first emitted here) and its `LogEventShapeTest` sample.
- **Refactor:** none.
- **Docs:** `docs/features/budgets.md` (created: what a budget is, the list, archive and delete); `app/README.md` `ui/budgets` and `ui/nav`; `docs/architecture/overview.md` navigation model (`:62-80`).
- **Tier:** T2 (a tab and a list on existing blocks; money and state mapping).

### Step D4c — Create and edit form. Uses BD5, BD12
- **Red:**
  - `BudgetEditViewModelTest`: a blank name, a bad amount (`12.345`, `abc`), threshold `0`, `101` and non-ASCII digits each show their fixed field error and save nothing; a refused `DuplicateName` shows on the name field; `launchSave` outcomes SAVED, VANISHED (budget deleted meanwhile) and FAILED; a double submit saves once (mutation of the `saving` guard fails it, with a different second input, digest "Test quality"); the period controls are absent when editing.
  - `CategoryScopePickerTest`: multi-select over parents and sub-categories, `Checkbox` role in one `selectableGroup`; an archived category already chosen is shown marked and can be removed; nothing else archived is offered.
  - `BudgetsFlowTest` (extends): the FAB opens the form; create "Groceries" Rs 8,000 monthly from the 1st over Groceries and the tag "household"; the list shows it; Edit from the row changes the limit.
  - Goldens: a new class `BudgetEditScreenshotTest` (create and edit; 200% font).
- **Green:** `ui/budgets/{BudgetEditScreen,BudgetEditViewModel,BudgetEditUiState,CategoryScopePicker}.kt`; FAB on the list (`add`); row Edit action; `LogEvent.EntitySaveFailed(BUDGET)`.
- **Refactor:** none.
- **Docs:** `docs/features/budgets.md` (creating and editing; what "Starts on", scope and alert mean; period fixed after creation).
- **Tier:** T2 (form, untrusted text and numbers).

### Step D4d — Budget detail and past periods. Uses BD8, BD11
- **Red:**
  - `CollapsingHeaderScaffoldTest`: `HeaderPeriod(canNext = false)` draws the right chevron disabled (semantics `disabled`) and a left swipe does not call `onNext`; defaults change nothing (Transactions tab tests stay green).
  - `BudgetDetailViewModelTest`: a malformed or foreign period start in `SavedStateHandle` falls back to the current period; reads once at start; ‹ at the first period is impossible.
  - `BudgetsFlowTest` (extends):
    - tapping the row opens the detail: title = name, subtitle = the current period; hero "Rs 6,500.00" with "of Rs 8,000.00 · Rs 1,500.00 left"; facts show the period, "Groceries, household", alert at 80% and the daily pace;
    - this period's list shows the Rs 6,500 expense, and an itemised Rs 2,000 expense as Rs 1,200.00 "of Rs 2,000.00"; the counted amounts sum to the hero;
    - tapping a transaction opens its detail; deleting it there returns to the budget detail with Undo, and the hero drops; Undo restores it;
    - ‹ shows last month with **the old limit** after an edit this month (B-4) and its transactions; › returns; › is disabled on the current period; a past period from "Past periods" opens that period;
    - Archive from the detail returns to the list with the row in Archived; the archived detail offers Unarchive only.
  - Goldens: `BudgetDetailScreenshotTest` (under, at threshold, over, past period; light and dark).
- **Green:** `ui/common/CollapsingHeaderScaffold.kt` (`HeaderPeriod.canPrevious/canNext`); `ui/budgets/{BudgetDetailScreen,BudgetDetailViewModel,BudgetDetailFacts,PastPeriods}.kt`. **`BudgetDetailViewModel` stays at ≤ 6 constructor parameters through D4e** (§2.2 item 27): take `savedState`, `reads: BudgetDetailReads(progress, budgets, names)`, `undo`, `clock`, so D4e adds `audit: AuditQueries` to `BudgetDetailReads` rather than to the constructor; `TransactionRowMapper` gains an optional `shown: Paise? = null` (the counted portion) and the "of" meta, default unchanged; `DeletedTransactionUndo` on the detail.
- **Refactor:** none.
- **Docs:** `docs/features/budgets.md` (the detail, past periods, the daily pace, how itemised transactions count, unverified spend); `app/README.md`.
- **Tier:** T2 (screen on existing blocks; one shared-component flag).

### Step D4e — Budget history. Uses BD1 (`AuditQueries.forBudget`), BD11
- **Red:**
  - `RoomAuditQueriesTest`: `forBudget(id)` returns the budget's entries and all its revisions' entries (tombstoned ones too), oldest first, ties by entry id; never another budget's; an unknown id → empty.
  - `BudgetHistoryMapperTest`: create, rename, limit change ("Limit Rs 8,000.00 → Rs 9,000.00 from 1 Dec"), scope change with names from `RecordNames` (a deleted category shown by name, an id with no name as "unknown", never raw), threshold change in percent, archive/unarchive; an update with nothing visible is dropped.
  - `BudgetsFlowTest`: after an edit, the History section on the detail shows it newest first.
- **Green:** `ledger/audit/AuditQueries.forBudget`; `data/audit/RoomAuditQueries` (one parameterised query over `audit_entry (entity_type, entity_id)` plus revision ids via `budget_revision.budget_id = ?`); `ui/budgets/BudgetHistoryMapper.kt`; `AuditHistoryList` on the detail.
- **Refactor:** if the transaction and budget mappers share text formatting, move only the shared part to `ui/common` (two consumers).
- **Docs:** `core/ledger/README.md`, `docs/features/budgets.md` (History).
- **Tier:** T3 (T2 work, bumped one tier because it touches `data/`, CLAUDE.md §8).

### Step D4f — Home: meter and quick action. Uses BD7, BD13; CR D6
- **Red:**
  - `HomeViewModelTest`: with an active overall budget the state carries its meter (fraction from `usedBps`, label "64% of Rs 75,000.00 · 5 days left"; over: fraction 1 and "Over by ..."); with none it is null; still one read in one `runner.inTransaction`.
  - `HomeFlowTest`: the card shows the meter and its words once a budget exists; the quick-action row shows four actions, Budgets last, and Budgets selects the Budgets tab; with no budget the meter is absent.
  - `QuickActionRowTest`: four actions fit at 320dp and 200% font, each ≥ 48dp.
  - Goldens: re-record only the Home goldens that gain the fourth action (check each `_compare.png` first, digest "Goldens").
- **Green:** `HomeViewModel` keeps six constructor parameters (detekt, §2.2 item 27): `queries: TransactionQueries` becomes `reads: HomeReads`, a new plain `data class HomeReads(val transactions: TransactionQueries, val budgets: BudgetProgressService)` in `ui/home` (a holder, not an interface: no abstraction-bar cost), built in the factory at `HomeViewModel.kt:193`; `HomeScreen.quickActions`, `HomeNavigation`. Existing `HomeViewModelTest` construction sites change mechanically in the same commit.
- **Refactor:** none.
- **Docs:** `docs/features/budgets.md` (Home), `docs/features/transactions.md` (`:325-329` "no budget bar until budgets arrive" removed).
- **Tier:** T2 (money on the card).

### Step D-final — Integrate
- **Edits:** root `README.md` status (budgets built; schema v7; tab list); the M1a "As built (D)" note; check `docs/features/budgets.md` against the app on `pft35`; `graphify update .`; a learnings entry.
- **Tier:** T0.

### PR breakdown (incremental — required)

**Target branches.**
- P0 is one docs branch (`docs/m1a-slice-d-plan`) → `main`.
- Then cut the base **`feat/m1a-budgets`** from `main`. Dev branches are `feat/m1a-budgets-<slug>` (a ref cannot be a branch and a directory; digest "Git").
- Each slice PR targets the base. D-final merges the base → `main`.

| PR | Scope | Target | Depends on | Tier (CLAUDE.md §8) | Why it's independently reviewable | Was (M1a / IT) |
|----|-------|--------|------------|------|-----|-----|
| P0 | this plan, pointers, learnings | `main` | — | T0 docs | the decision to review | — |
| D1 | `:core:budget` module, period maths | base | P0 | T2 pure, property-tested | one pure concern | M1a D1 |
| D2a | `TimeWindow.ofDates`, `SpendingQueries` + Room + fake, budget ids | base | D1 | T3 money read path, `data/` | one read, no schema | IT D2/D3 delta (`spendingLinesBetween`) |
| D2b | model, `BudgetService`, revisions, scope check | base | D2a | T2 entity pattern | lifecycle only | M1a D2 part |
| D2c | calculator, pace, `BudgetProgressService` | base | D2b | T3 money arithmetic | the counting rules only | M1a D2 part + IT D2 |
| D3 | Room v7 | base | D2c | T3 schema + migration | adapter and migration only | M1a D3 + IT D3 |
| D4a | `ProgressMeter`, `EntityRow.progress` | base | P0 (parallel with D1–D3) | T2 shared component, a11y | one block with goldens | DS D4 part |
| D4b | Budgets tab and list | base | D3, D4a | T2 money/state mapping | one screen | M1a D4 part |
| D4c | create/edit form | base | D4b | T2 forms, untrusted input | one form | M1a D4 part |
| D4d | detail, past periods, `HeaderPeriod` flags | base | D4c | T2 screen | one screen | M1a D4 part |
| D4e | budget history | base | D4d | T3 (T2 + `data/` bump) | one section + one query | M1a §3.4 |
| D4f | Home meter and quick action | base | D4b (after D4e in order) | T2 money on the card | one screen's wiring | CR D6 |
| D-final | slice D → `main` | `main` | D1–D4f | T0 merge | one capability | as planned |

**Tier for the next session.**
- P0 and D-final are T0 (Sonnet orchestrator).
- D2a, D2c, D3 and D4e are T3: start those sessions on Opus (the owner's standing choice of a Sonnet developer with an Opus reviewer applies, per memory).
- D1, D2b, D4a–D4d and D4f are T2.
- The owner can use budgets on the base once D4c merges; they reach `main` at D-final.

## 7. Test plan

- **Unit (core, Kotest on JUnit 5, ≥ 90% line coverage, JaCoCo in `check`):** `PeriodCalculatorTest` (examples + properties), `BudgetScheduleTest`, `TimeWindowTest`, `InMemorySpendingQueriesTest`, `BudgetTest`, `BudgetRevisionTest`, `BudgetDraftTest`, `BudgetServiceTest`, `BudgetCalculatorTest` (examples + properties against `BigInteger`), `DailyPaceTest`, `BudgetProgressServiceTest`.
- **Integration (Robolectric, real in-memory Room through `AppServices`):** `RoomSpendingQueriesTest`, `RoomBudgetRepositoryTest`, `RoomBudgetIntegrationTest`, `RoomAuditQueriesTest`, `MigrationTest.migrate6To7`, `BudgetsFlowTest`, `HomeFlowTest`, `TabNavigationFlowTest`.
- **UI unit:** `BudgetRowMapperTest`, `BudgetHistoryMapperTest`, `BudgetEditViewModelTest`, `BudgetDetailViewModelTest`, `HomeViewModelTest`, `ProgressMeterTest`, `CategoryScopePickerTest`, `CollapsingHeaderScaffoldTest`, `QuickActionRowTest`, `ColorContrastTest`, goldens in new classes only.
- **Instrumented (`pft35`):** `EncryptedMigrationTest`, `EncryptedDatabaseTest` (D3).
- **Failure and edge cases:** boundaries at the threshold and the limit; 31st anchors and leap years; dates before the anchor and after a custom range; `MAX_AMOUNT` spends; over 500 expenses in a window; a deleted transaction, a tombstoned line, an archived/deleted scope reference; malformed saved period; stale budget on save (VANISHED); non-ASCII digits; a failed join-row write.
- **Mocks:** none at core boundaries beyond the in-memory fakes; counting wrappers (`X by real`) only to assert read counts.

| AC | Tests |
|---|---|
| B-1 (create by period and scope) | `BudgetScheduleTest`, `BudgetServiceTest`, `BudgetEditViewModelTest`, `BudgetsFlowTest` (create) |
| B-2 (spent/remaining/%, threshold) | `BudgetCalculatorTest`, `BudgetRowMapperTest`, `BudgetsFlowTest` (81% with alert) |
| B-3 (unverified counts, marked) | `BudgetCalculatorTest` (split), `ProgressMeterTest` (hatch), `BudgetsFlowTest` (seeded unverified) |
| B-4 (history per period) | `BudgetServiceTest` (revision), `BudgetProgressServiceTest` (past limit), `BudgetsFlowTest` (‹ shows old limit) |
| LN-1 (EMIs count) | `BudgetCalculatorTest` (LOAN_EMI expense) |
| L-5 (transfers never count) | `InMemorySpendingQueriesTest`, `RoomSpendingQueriesTest`, `RoomBudgetIntegrationTest` |
| L-11 (item portions) | `BudgetCalculatorTest`, `RoomBudgetIntegrationTest`, `BudgetsFlowTest` (Rs 1,200 of Rs 2,000) |
| INT-2 / L-8 (audit) | `BudgetServiceTest`, `RoomAuditQueriesTest`, `BudgetHistoryMapperTest` |
| INT-6 (derived) | `BudgetProgressServiceTest` and `RoomBudgetIntegrationTest` (a delete changes the result) |

## 8. Security considerations

- **Untrusted input.** Budget name (trimmed, length-capped, never logged), limit (`PaiseParser`, 32 chars, no regex), threshold (ASCII digits only, range-checked in the ViewModel and again in core), dates from `DateField` (UTC conversion, digest "Forms"), navigation arguments (budget id validated in the ViewModel; a missing budget is VANISHED), and the saved period in `SavedStateHandle` (parsed, checked against the budget's periods, falls back to current). Stored rows are untrusted too: mappers fail closed.
- **Queries.** Room `@Query` with bound parameters only; `spendingBetween` reuses `TransactionQuerySql`, whose text holds fixed fragments and `?` only; `forBudget` is one parameterised query. No string-built SQL.
- **Logging.** Only `SafeLog.event` with `EntitySaveFailed(BUDGET)` / `EntityActionFailed(BUDGET, action)`: enums, no amounts, names, dates or ids. `LoggingScanTest` covers new sources.
- **Invariants (CLAUDE.md §3.8).** Integer paise and basis points; every write audited; budgets never write or alter transactions; totals derived, never stored.
- **Android surface.** No new permission, exported component or dependency; screens inherit `FLAG_SECURE` (`MainActivity.kt:28`). The Material symbol is fetched only from the pinned commit through `tools/material-symbols`.
- **Dependencies.** None new. `:core:budget` adds a lockfile; the vulnerability scan's default configurations are unchanged.

**Security review note per PR** (recorded in each PR body, TECHNICAL.md §5):

| PR | Focus |
|---|---|
| P0, D-final | docs only; no secret or real data in examples |
| D1 | lockfile and verification metadata additions only; no new library |
| D2a | bound arguments only; type predicate cannot be bypassed; no cap means no silent truncation of spend |
| D2b | names validated and never logged; refusals leave no row and no audit; no user text in errors |
| D2c | exact arithmetic, no overflow or float; fail closed on a missing revision |
| D3 | migration from exported JSON; mappers fail closed without echoing values; audit triggers survive; encrypted migration on `pft35` |
| D4a | no amount in semantics beyond the visible label; no colour-only meaning |
| D4b | no amounts or names in logs; Delete has Undo and audit |
| D4c | every field validated at the boundary and in core; no exception text shown or logged |
| D4d | `SavedStateHandle` period treated as untrusted; Undo path does not leak the deleted id |
| D4e | one parameterised audit query; unknown values shown as "unknown", never raw |
| D4f | Home's single read; meter label built from core figures only |

## 9. Documentation updates (all required surfaces)

| Surface | What | Step |
|---|---|---|
| Inline KDoc | every public class and function in `:core:budget`, `SpendingQueries`, `TimeWindow.ofDates`, `ProgressMeter`, `EntityRow.progress`, `HeaderPeriod` flags, Room entities and mappers; `MoneyTone.kt:40-44` KDoc updated (the mapping now exists) | each |
| `core/budget/README.md` | Purpose · Responsibilities & boundaries · Public interface · Data it owns · Configuration (`BudgetLimits`, per-budget threshold in the DB) · Dependencies · How to run & test | D1, D2b, D2c |
| `core/ledger/README.md` | `SpendingQueries`, `TimeWindow.ofDates`, budget ids, `AuditQueries.forBudget` | D2a, D4e |
| `app/README.md` | `data/budget`, `ui/budgets`, `ui/common` (`ProgressMeter`), `ui/nav` (five tabs) | D2a, D3, D4a–D4f |
| `docs/features/budgets.md` | new: what budgets are for; periods and anchors (the 31st rule); scope union per item; overall counts once; unverified marker; alert; history and limit changes; daily pace; list, detail, form, Home; archive and delete | D4b–D4f |
| `docs/features/transactions.md` | Home section no longer says "no budget bar" | D4f |
| `docs/architecture/data-model.md` | Version 7 tables, keys, fail-closed rules, version table | D3 |
| `docs/architecture/code-structure.md` | `:core:budget` layout; shared blocks (`ProgressMeter`) | D1, D4a |
| `docs/architecture/overview.md` | module diagram note (`:30`), navigation model with five tabs | D1, D4b |
| `docs/architecture/design-system.md` | `ProgressMeter` in the inventory | D4a |
| `docs/plans/2026-10-28-m1a-core-ledger.md` | pointer under Slice D, §4 v7 row, PR row, F2 forward note; "As built (D)" at the end | P0, D-final |
| `docs/plans/2026-11-10-itemised-transactions.md` | pointer at "Later-slice deltas" D2/D3 | P0 |
| `docs/PRD.md` §6.2 | R-10 (Budget chip) if deferred | P0 |
| `docs/learnings/README.md` + `DIGEST.md` | one entry per PR; digest lines for any new standing rule (e.g. `SpendingQueries`, `HeaderPeriod` flags) | each |
| Root `README.md` | status, schema v7, module map (`core/budget`), tab list | D1 (module map), D-final |

## 10. Risks & mitigations

| Risk | Impact | Mitigation |
|---|---|---|
| The in-memory spending fake drifts from the Room query | core tests pass, app wrong | the same cases run against both (`InMemorySpendingQueriesTest`, `RoomSpendingQueriesTest`); `RoomBudgetIntegrationTest` covers the end to end |
| Month-end anchors give off-by-one periods | wrong spent per period | property tests (exactly one period per date, contiguity, `previous(next(p)) == p`) plus named 28/29/30/31 cases |
| Overflow in percentages with huge spends | crash or wrong state | states compare paise via `thresholdAmount`; `usedBps` capped before multiplying; `BigInteger` reference property test |
| A lost join row widens a budget to everything | silent overcount | `scope_kind` column; mapper fails closed on mismatch |
| `TooManyFunctions` / `LongParameterList` mid-PR | stalled D2b/D2c, D4d/D4e, D4f | the two-service split and `BudgetScopeCheck` are decided up front (BD4); `HomeReads` and `BudgetDetailReads` keep both ViewModels at six parameters (§2.2 item 27) |
| A fifth tab label does not fit at 320dp | clipped tab | existing `activeLabelFits` rule; D4b test at 320dp and 200% |
| Golden churn from the new symbol | noisy review | symbol in its own commit, re-record only the six `category-glyph-symbols-*` goldens |
| Robolectric hang during `check` | lost session time | `check-retry.sh` in the background; tab-root ViewModels read once at start |
| Per-period reads cost at 50k transactions | slow tab | one `spendingBetween` per screen over the union window, using the existing `occurred_at` index; measured in H3 |

## 11. Rollout & verification

1. After each PR: `./gradlew check` green (background), coverage ≥ 90% on `:core:budget` and `:core:ledger`.
2. After D3: `migrate6To7` on the JVM; `EncryptedMigrationTest` + `EncryptedDatabaseTest` on `pft35` against a v6 database holding real-shaped (redacted) data; the pre-migration backup is written.
3. After D4d on `pft35` (debug build): create "Groceries Rs 8,000 monthly from the 1st" and "All spending Rs 60,000"; add a Rs 6,500 groceries expense and a Rs 2,000 payment split Rs 1,200 groceries / Rs 800 household; check Groceries shows Rs 7,700 (81%+, amber), All spending Rs 8,500; transfer Rs 10,000 between accounts and record an income: neither moves a budget; delete the Rs 6,500 expense from the budget detail and Undo; change the Groceries limit to Rs 9,000 and step ‹ to last month: the old limit shows.
4. After D4f: Home shows the meter for "All spending" and four quick actions.
5. D-final: the feature doc matches the emulator; graph refreshed.
6. **Rollback:** each PR reverts on the base; after D-final, reverting the merge leaves v7 tables unused (no destructive down-migration; Room never downgrades), so a forward fix is preferred.

## 12. Open questions

Recommended defaults are in bold; each is a genuine product choice.

| # | Question | Default |
|---|---|---|
| Q1 | Are a budget's period type, anchor and custom end fixed after creation (to change them, archive it and create another)? | **Yes.** Editing them would misalign every past limit revision |
| Q2 | Is the scope (categories, tags, overall) unversioned, so a scope edit recomputes past periods with the new scope, while the limit is versioned (B-4)? | **Yes.** History stays derived (INT-6); versioning the scope too is a later change if needed |
| Q3 | Build the Transactions "Budget chip" (C amendment item 5)? | **No: defer as roadmap R-10.** The budget detail already lists exactly what counts; a chip needs a budget-aware filter that `:core:ledger` cannot have |
| Q4 | Which budget drives Home's balance-card meter? | **The oldest active overall budget, whatever its period; none means no meter** |
| Q5 | In the budget detail, does an itemised transaction show the counted portion (Rs 1,200.00 "of Rs 2,000.00") so the list sums to the hero? | **Yes** |
| Q6 | Deleting a category or tag that a budget covers: allowed (the budget keeps it, shown as deleted, and nothing new can match it) rather than refused? | **Allowed.** Refusing would make `:core:ledger` depend on budgets |
| Q7 | The Budgets tab and quick-action icon: import Material Symbol `donut_small` (moves the six category-glyph goldens once) or reuse `SAVINGS`? | **`donut_small`** (`SAVINGS` suits goals) |
| Q8 | Render an HTML mockup of the Cobalt Budgets tab and detail for your review before D4b (digest "Docs": look-and-feel checks)? | **Yes**, as a T0 step at the start of the D4b session |
| Q9 | Archived budgets: listed in a collapsed Archived section and openable (history kept, Unarchive), rather than hidden (M1a D4 text)? | **Listed**, as accounts are (B2) |
| Q10 | Alert threshold entry: a whole percent from 1 to 100, default 80? | **Yes** |
| Q11 | List order: overall budgets first, then by name? | **Yes** |
