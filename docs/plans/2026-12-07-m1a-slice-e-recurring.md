# Plan: M1a slice E — Recurring transactions and subscriptions (reviewed and consolidated)

| Field       | Value |
|-------------|-------|
| Date        | 2026-12-07 |
| Author      | architect |
| Status      | Draft (awaiting the owner's answers to §12) |
| Related ACs | PRD R-1, R-2, R-3, R-5 (recurring ACs, not the roadmap ids); L-5 (transfers are not spending), L-6 (unverified until confirmed), L-8/INT-2 (attributed, audited), INT-3 (tombstones), X-1 (source `recurring`), X-2 spirit (deterministic ids, no duplicates); CLAUDE.md §3.8 (auto-logged transactions are never silently dropped, merged or altered) |
| Plan owner  | akashg (repo owner) |

**Foundation.** Slice D is merged to `main` (PR #122; `main` is now `2345d72`, after agent usage round 2, PR #123), so the schema is at v7 and slice E's change is **v7 → v8**. Cut `feat/m1a-recurring` from that `main`. Every `file:line` below was taken at `3aa8de9` (the D-final head); `main` differs from it only in tooling and docs (the ER diagram generator, PR #111, and the agent workflow, PR #123), so the references hold.

**Why this plan exists.** Slice E was specified in five places, all written before slices C and D were built:
- the M1a plan, steps E1..E4, §4 row v8 and §5 "Recurring catch-up" ([`2026-10-28-m1a-core-ledger.md`](2026-10-28-m1a-core-ledger.md) `:368-388`, `:175`, `:193`);
- the itemised plan's "Later-slice deltas" E2/E3 ([`2026-11-10-itemised-transactions.md`](2026-11-10-itemised-transactions.md) `:361-364`);
- the slice C plan's Q1 (revisit `Flow` in E4) and Q8 (`recurring_rule_id` added in E3 by `ALTER TABLE`) ([`2026-11-18-m1a-slice-c-transactions.md`](2026-11-18-m1a-slice-c-transactions.md) `:922`, `:929`);
- the design-system plan's E4 row (`StatusChip` for Overdue/Paused/Cancelled) ([`2026-10-29-m1a-design-system.md`](2026-10-29-m1a-design-system.md) `:812`);
- the Cobalt plan: "Upcoming (E4) lives inside Home/Transactions, not as a tab (decided in E's plan)" ([`2026-11-25-m1a-cobalt-redesign.md`](2026-11-25-m1a-cobalt-redesign.md) `:151`).

This plan reviews them against the code and makes **one** document an agent can be briefed from by section. Where they conflict, this plan wins; §2.2 lists every change and why.

Abbreviations: **M1a** = the M1a plan, **IT** = the itemised plan, **C** = the slice C plan, **D** = the slice D plan, **DS** = the design-system plan, **CR** = the Cobalt plan. Decisions in §3 are **ED1..ED19** (so they never collide with step ids E1a..E4f or with PRD R-n).

---

## 1. Requirement

**Need.** The owner's household has rent, salary, SIPs, card bills and a dozen subscriptions. Today each is typed in by hand every period, and a missed one is invisible. Slice E lets a repeating transaction be scheduled once, then either **added automatically** on its due date or **asked about** on its due date, and makes anything missed or waiting visible until the user acts (PRD R-1, R-2, R-3, R-5). It also lays the schedule that slice F's EMIs will use (LN-4).

**Done means:**
1. **Schedule (R-1).** A rule repeats every *n* days, weeks, months or years (n = 1..99) from a start date, with an optional end date **or** count. A monthly rule on the 31st falls on the last day of shorter months and returns to the 31st (31 Jan → 28 Feb → 31 Mar); a yearly rule on 29 Feb falls on 28 Feb in non-leap years.
2. **Template.** A rule carries what each transaction will be: expense, income or transfer; amount; account (and destination account for a transfer); category (not for a transfer); tags; and its name, which is written as the transaction's title.
3. **Subscriptions (R-2).** A rule can be a *subscription*: an expense whose name is its provider, shown with its billing cycle, next due date and status (active, paused, cancelled).
4. **When due (R-3).** Per rule, the user chooses **Add automatically** (the transaction is created on its due date, *unverified*, source `recurring`) or **Ask me first** (the date waits in "Needs you" until the user confirms, optionally adjusting the amount and date, or skips it). Upcoming dates are listed ahead of time.
5. **Never silent (R-5, CLAUDE.md §3.8).** Every due date up to today gets exactly one outcome: created, waiting, or skipped by the user. Nothing is skipped without a user action, nothing is created twice (re-runs, two quick foregrounds, a crash mid-run), and an automatic rule that cannot create its transaction (its account was archived, say) puts the date in "Needs you" instead of dropping it.
6. **Lifecycle.** Rules are created, edited, paused, resumed, cancelled, deleted and restored; every change, every created transaction and every confirm or skip is in the audit trail, attributed (INT-2, L-8).
7. **Screens.** A Recurring screen (from More, and from Home): "Needs you", active rules by next due date, and paused or cancelled rules; a create and edit form; a rule detail with its dates and history; and an "Upcoming" section on Home when something is overdue or due in the next 7 days.
8. **Gates.** `./gradlew check` is green with ≥ 90% coverage on `:core:recurring`, `:core:ledger` and `:core:budget`. The v7 → v8 migration passes on the JVM and on the encrypted file on `pft35`. Nothing logs an amount, a name or a date.

**Out of scope.**
- **Later milestones:** matching an SMS or email transaction to an upcoming item (R-4, X-3; M1b), due-date notifications (S-5; M1b, with WorkManager), shared subscriptions (M2), recurring entries in Cashew import (slice I, after E-final), statistics (roadmap R-5).
- **Slice F:** the EMI kind, `loan_id` on a rule and `LoanScheduleService` (§2.2 item 1 records the forward delta).
- **Slice H:** gating catch-up behind the app lock (H1 adds it; §2.2 item 12).
- **Not built:** itemised templates (IT `:34`: a template has one category, so one line); assigning generated expenses to MANUAL budgets (ED7); a monthly total of subscriptions; a link from a transaction's detail back to its rule (the rule detail links to its transactions); variable schedules ("last working day", "2nd Tuesday").

## 2. Current state

### 2.1 What E plugs into (reuse as is)

**Core write path and rules** (`core/ledger/src/main/kotlin/dev/imagh/pft/ledger/`)
- `AuditedWriter.create(repository, id, source, build)` takes an `AuditSource` (`audit/AuditedWriter.kt`), and `AuditSource { MANUAL, SYSTEM, RECURRING }` already exists (`audit/AuditEntry.kt:30-39`); `RECURRING` has no production use yet.
- `TxnSource.RECURRING` exists and its KDoc says the entry point arrives in E2 (`transaction/TxnSource.kt:3-6,20-21`); `TxnState.UNVERIFIED` is "logged automatically and not yet confirmed" (`transaction/TxnState.kt`). The transaction detail already labels the source (`app/.../ui/transactions/TransactionDetailOrigin.kt:43`).
- `TransactionService.create` hard-codes `TxnSource.MANUAL`/`TxnState.VERIFIED` and a `Uuid7` id (`transaction/TransactionService.kt:81-109`, `:98-99`); `TransferService.createLeg` does the same per leg (`transaction/TransferService.kt:121-146`, `:138-139`). Both write lines through `TransactionLines.create`, which already gives line *n* the id `NameBasedId.of("transaction-line", txnId, n)` (`transaction/TransactionLines.kt:77-83`), so a deterministic transaction id gives deterministic lines (IT E2 delta satisfied).
- `TransactionDraft.budgetIds` **null means "leave as stored"**, and its KDoc already names recurring as a caller that passes null (`transaction/TransactionDraft.kt`).
- `NameBasedId.of(kind, vararg parts)` (`ids/NameBasedId.kt:30`), `Uuid7`, typed ids in `ids/Ids.kt` (last is `BudgetRevisionId`, `:108`).
- `Validation.requireName/requireAmount/requireLive/requireNotDeleted`, `LedgerLimits.MAX_NAME_LENGTH = 100`, `MAX_TITLE_LENGTH = 200` (`validation/LedgerLimits.kt:13,16`).
- `LedgerError` is **sealed** (`validation/LedgerError.kt:16`): reused here are `BlankName`, `NameTooLong`, `AmountNotPositive`, `AmountTooLarge`, `NotFound`, `Deleted`, `Archived`, `KindMismatch` (`:81`), `SameAccount`, `TransferCannotBeItemised`, `InvalidRange` (`:148`), `NotAssignable` (`:154`). E adds one, `AlreadyHandled` (ED9).
- `TimeWindow.ofDates(first, lastInclusive, zone)` is the one place a date becomes epoch ms (`query/TimeWindow.kt:37`; digest `data-and-core.md`).
- `AuditQueries.forBudget` sits beside `forTransaction` (`audit/AuditQueries.kt:26`); `forRecurringRule` joins them (E4e).
- Repository and holder patterns: `EntityRepository`, `RoomEntityRepository` + `MetaColumns`, `BudgetStores(budgets, revisions)` (a plain holder that keeps a service at six constructor parameters, `:core:budget` `BudgetStores.kt`), `BudgetScopeCheck` (public class with `internal` operations, validates references where they change).

**Budget period maths** (`core/budget/src/main/kotlin/dev/imagh/pft/budget/period/PeriodCalculator.kt`)
- `monthsBetween` (`:106`) and `monthStep(anchor, k, months)` (`:148`) compute a month-anchored date **from the anchor, never chained**, with the day clamped to the month's length. The occurrence engine needs exactly this rule. They are private to `:core:budget`, which `:core:recurring` must not depend on, so E1a promotes them (ED3).

**Core test fixtures** (`core/ledger/src/testFixtures/.../fakes/`): `LedgerTestKit`, `InMemoryEntityRepository` (runs `AuditFieldsCheck`; `InMemoryEntityStore.insert` refuses a duplicate key, `:24-28`, as `BaseDao.insert` does), `InMemoryLedgerStore` (the fake runner rolls back the whole outermost block), `InMemoryTransactionRepository`, `InMemoryTransactionLineRepository`, `InMemoryAccountRepository`, `InMemoryCategoryRepository`, `InMemoryTagRepository`, `InMemoryAssignableBudgets`, `TestClock`, `shouldHaveAudited`.

**Room** (`app/src/main/kotlin/dev/imagh/pft/app/data/`): `PftDatabase.VERSION = 7` (`PftDatabase.kt:83`), `Migrations.MIGRATION_6_7` (`Migrations.kt:276`), `Migrations.ALL` (`:334`); `RoomBudgetRepository(dao, runner)` writes a row and its join rows in one `runner.inTransaction` (the pattern for `recurring_rule_tag`); `AuditedTables` with `keysStoredIn` (`app/src/test/.../testing/AuditedTables.kt`); `MigrationTestSupport`, `RoomTestKit`, `SampleDatabase`. `AppServices` builds the graph (`di/AppServices.kt:22-168`).

**App** (`app/src/main/kotlin/dev/imagh/pft/app/`)

| Block | Where | Use in E |
|---|---|---|
| `AppContainer` (process scope, IO dispatcher, cached `open()`) | `di/AppContainer.kt:38-65` | owns the foreground trigger (ED14) |
| `LaunchState.Ready(services, hasIdentity)` | `ui/LaunchViewModel.kt:36,74-76` | the trigger runs only once the database is open and there is an identity |
| `PftNavHost(clock: () -> Clock = { Clock.systemDefaultZone() })` | `ui/nav/PftNavHost.kt:112` | screens ask the clock per read for "today" and the zone |
| `MAIN` graph: transaction edit/detail and search are direct children of `MAIN` | `ui/nav/PftNavHost.kt:165-191` | the recurring routes join them, so Home and More can both open them (ED15) |
| `MoreScreen` rows (Categories, Tags) | `ui/more/MoreScreen.kt:35-38` | gains "Recurring" |
| `HomeScreen` items: greeting, card, quick actions, recent | `ui/home/HomeScreen.kt:93-100` | gains an Upcoming item between quick actions and recent |
| `HomeReads(transactions, budgets, settings)` holder; `HomeViewModel` at six parameters | `ui/home/HomeReads.kt`, `ui/home/HomeViewModel.kt:102-109` | gains `recurring` (a field, not a parameter) |
| `EntityListScreen(... add, snackbarHost, loaded, header)` | `ui/common/EntityListScreen.kt:90-101` | the Recurring screen; "Needs you" goes in `header` |
| `EntityRow` (`badge`, `progressNote`), `StatusChip`, `MoneyText`/`MoneySemantic`, `CategoryGlyph` | `ui/common/*` | rule rows, Overdue/Paused/Cancelled/Subscription chips |
| `EditFormScaffold`, `launchSave`, `NameField`, `AmountField`, `DateField`, `SelectField`, `PftBottomSheet`, `AccountPicker`, `CategoryPicker`, `TagPicker` | `ui/common/*` | the rule form and the confirm sheet |
| `CollapsingHeaderScaffold`, `GroupedSection`, `BottomActionBar`, `UndoDeleteSnackbar`, `AuditHistoryList`, `HistoryRows.kt` | `ui/common/*` | the rule detail and its history |
| `LedgerErrorMapping.kt` (exhaustive `when`) | `ui/common/` | maps `AlreadyHandled` in the PR that adds it |
| `LogEvent.EntityKind {…, BUDGET}`, `EntityAction {…, PIN_TO_HOME}` | `log/LogEvent.kt:92-133` | gains `RECURRING_RULE`, `PAUSE`, `RESUME`, `CANCEL`, `CONFIRM`, `SKIP`, and the catch-up events |
| `lifecycle-process` 2.8.7 | `app/gradle.lockfile`: on the **runtime** classpaths only | `ProcessLifecycleOwner` needs it on the compile classpath (ED14) |

### 2.2 Review findings: what changes against the earlier plans

| # | Earlier text | Finding against the code | This plan |
|---|---|---|---|
| 1 | M1a §4 v8 / E2: rule kind `RECURRING/SUBSCRIPTION/EMI`, `loan_id NULL` on `recurring_rule` | Nothing in E creates or reads an EMI rule; F1's `LoanScheduleService` is the first | E has `RuleKind { RECURRING, SUBSCRIPTION }` and no `loan_id`. **Forward delta for F:** F1 adds `EMI` (enum values are stored by name, so this is additive) and F2's migration adds `recurring_rule.loan_id` beside its `ledger_transaction` columns |
| 2 | C Q8, M1a §4: E3 adds `recurring_rule_id` to `ledger_transaction` by `ALTER TABLE` | The occurrence row already holds `transaction_id` (it is needed anyway for Ask-me-first and skips). A second copy on the transaction would be a second source of truth, a new audited field on every transaction read path (the D3b lesson: a read path that forgets it breaks edits), and an `ALTER` on the FTS content table | **No column on the transaction.** The link is `recurring_occurrence.transaction_id`, indexed (ED5). §12 Q2 |
| 3 | M1a E1: `RecurrenceRule` | Too close to `RecurringRule` | the pure schedule is **`RecurrenceSchedule`** (ED2) |
| 4 | M1a E2: "SUBSCRIPTION requires a provider" | A provider field and a name field would hold the same text ("Netflix") | the rule's **name is the provider**, labelled "Provider" for a subscription (ED4, §12 Q10) |
| 5 | M1a E2 and §3.2 item 8: lookahead read from settings | E has no settings screen for it; a setting nobody can set is dead config | typed constant `RecurringLimits.LOOKAHEAD_DAYS = 7` until a setting UI exists (ED19, §12 Q6) |
| 6 | M1a E2: `confirm(occ)` / `skip(occ)` on a stored occurrence | Paying rent two days early is common; confirming only a stored PENDING row would then ask again on the due date | confirm and skip act on **(rule, due date)**: a waiting date, or the rule's **next** upcoming date (ED9, §12 Q8) |
| 7 | M1a §5: `dueDates(rule, lastProcessed..today)` | A "last processed" watermark skips any earlier date that has no row when a later one does (an early confirm creates exactly that) | catch-up takes the **set difference**: every due date from the start through today minus the dates that have a row (ED8). Correct by construction |
| 8 | M1a E3: "the service treats the conflict as already-processed" | Core cannot see `SQLiteConstraintException` | each date is one `runner.inTransaction` that first looks for its row; the occurrence id is deterministic and `(rule_id, due_date)` is `UNIQUE`; the app trigger is single-flight. A constraint failure that still happens rolls that date back and counts as a failed rule; it can never be a duplicate (ED8, ED14) |
| 9 | Not in any plan | A rule's account, category or tag can be archived or deleted later (`:core:ledger` cannot refuse it without depending on recurring, as D Q6 found for budgets) | allowed; an automatic date that cannot be created waits in "Needs you", and the rule detail says what to fix (ED11, §12 Q12) |
| 10 | M1a E2: "a paused rule generates nothing" | Says nothing about the dates inside the pause, or the backlog before it | **paused window** semantics: dates up to the pause day are still processed; dates inside the pause are recorded as **skipped** on resume, audited (ED10, §12 Q7) |
| 11 | M1a E4: one UI PR | Several sessions' work (CLAUDE.md §8) | E4a..E4f (§6) |
| 12 | M1a E4/§5: catch-up "after unlock" | The app lock is H1 and does not exist yet | E4a runs on foreground once the database is open and set up; **forward delta for H1**: start it only after unlock |
| 13 | M1a §5: `ProcessLifecycleOwner` | `lifecycle-process` is runtime-only today | E4a declares `implementation(libs.androidx.lifecycle.process)` at the same 2.8.7 (no new artifact; the startup provider it uses is already in the merged manifest) |
| 14 | CR `:151`: "Upcoming lives inside Home/Transactions, not as a tab" | — | an **Upcoming** section on Home and a **Recurring** row in More; no tab (ED15, §12 Q3) |
| 15 | C Q1: "revisit `Flow` in E4, when background inserts exist" | The only background writer is the foreground catch-up | still no `Flow` in core: the app trigger exposes a run counter, and Home and the Recurring screen reload when it ticks (ED14) |
| 16 | D BD16: callers that know nothing of budgets pass `budgetIds = null` | — | generated transactions are never assigned to budgets; AUTO budgets count them by category as usual; a MANUAL budget gets one by editing the transaction (ED7) |
| 17 | IT E2/E3 deltas | already satisfied by `TransactionLines.kt:82` and `keysStoredIn` | kept as tests in E2c and E3 |
| 18 | M1a E2: one `RecurringService` | detekt: at most 6 constructor parameters and 10 functions per class (digest `build.md`) | **`RecurringService`** (lifecycle) + **`RecurringCatchUp`** (catch-up, confirm, skip) + **`RecurringOverview`** (reads) + **`RecurringStores`** holder, decided up front (ED12) |
| 19 | DS `:812`: `StatusChip` for Overdue/Paused/Cancelled | — | kept, plus "Subscription" through `EntityRow.badge` |

## 3. Design & decision

**ED1 — Module.** `:core:recurring` (Kotlin/JVM, `pft.kotlin-core`, JaCoCo ≥ 90%) depends on `:core:ledger` (`api`) and, for tests, `testFixtures(project(":core:ledger"))`; it does **not** depend on `:core:budget`. Package `dev.imagh.pft.recurring` with sub-package `schedule/`. `RecurringRuleId` and `OccurrenceId` go in `:core:ledger`'s `ids/Ids.kt` (M1a §3.1, as D BD1 did for budget ids), which also lets `AuditQueries.forRecurringRule` live beside `forBudget`. `app` adds `implementation(project(":core:recurring"))` in E3. Dependency direction becomes `money ← ledger ← {budget, recurring}`, `app → all`.

**ED2 — The schedule and the occurrence engine (pure).**
- `enum class Frequency { DAILY, WEEKLY, MONTHLY, YEARLY }`.
- `data class RecurrenceSchedule(frequency, every: Int, start: LocalDate, endDate: LocalDate?, maxCount: Int?)`, checked by `validated()`: `every` in `1..RecurringLimits.MAX_EVERY` (99); **at most one** of `endDate` and `maxCount` (R-1 "end date or count"); `endDate ≥ start`; `maxCount` in `1..RecurringLimits.MAX_COUNT` (1 200); years `1..9999` as `BudgetSchedule`. Anything else is `LedgerError.InvalidRange`.
- Due date *k* (k ≥ 0) is computed **from the start, never chained**:
  - DAILY: `start + k·every` days; WEEKLY: `start + 7·k·every` days;
  - MONTHLY: `AnchoredDates.monthsFrom(start, k·every)`; YEARLY: `AnchoredDates.monthsFrom(start, 12·k·every)` (ED3);
  - it exists only while `k < maxCount` (when set), the date is `≤ endDate` (when set), and its year is ≤ 9999.
- `object OccurrenceEngine`:
  - `dueDates(schedule, from, through): List<LocalDate>`: the due dates in `[from, through]`, ascending. It finds the first index from an estimate (as `PeriodCalculator.containing` does with `floorDiv`), never by walking from the start, and stops at `through`, the end date or the count.
  - `isDueDate(schedule, date): Boolean`.
  - `firstOnOrAfter(schedule, date): LocalDate?`.
- One exhaustive `when` over `Frequency` per function; no strategy classes.

**ED3 — `AnchoredDates` moves to `:core:ledger` (shared helper, two consumers).** `object AnchoredDates` in `ledger/time/AnchoredDates.kt`: `monthsFrom(anchor, months: Long): LocalDate` (the month `YearMonth(anchor) + months`, on day `min(anchor.dayOfMonth, lengthOfMonth)`) and `monthsBetween(anchor, date): Long`. `PeriodCalculator`'s private `monthsBetween` (`:106`) and `monthStep` (`:148`) are replaced by it, behaviour unchanged (`monthStep(anchor, k, m) = monthsFrom(anchor, k·m)`). **Why here:** CLAUDE.md §3.4 says promote on the second consumer, not copy; the approved M1a §3.1 puts shared pieces in `ledger` until a module that must not depend on it needs them (precedent: `TimeWindow.ofDates`, D BD2). Both consumers already depend on `ledger`.

**ED4 — The rule.**
- `RecurringRule(meta, name, kind: RuleKind, type: TransactionType, amount: Paise, accountId, toAccountId: AccountId?, categoryId: CategoryId?, tagIds: Set<TagId>, frequency, repeatEvery: Int, startDate, endDate: LocalDate?, maxCount: Int?, mode: RuleMode, status: RuleStatus, statusSince: LocalDate?) : LedgerEntity`.
  - **Flat properties named as the columns** (digest `data-and-core.md`: `AuditFieldsCheck` needs one property per audit key); `schedule: RecurrenceSchedule` is a getter. `auditFields()`: `name`, `kind`, `type`, `amount`, `account_id`, `to_account_id`, `category_id`, `tag_ids` (sorted, joined with `,`), `frequency`, `repeat_every`, `start_date`, `end_date`, `max_count`, `mode`, `status`, `status_since`.
  - `init` **fails closed** when the parts disagree: a TRANSFER without `toAccountId` or with a category; a non-transfer with `toAccountId`; a SUBSCRIPTION that is not an EXPENSE; `statusSince` null for PAUSED/CANCELLED or set for ACTIVE.
- `enum class RuleKind { RECURRING, SUBSCRIPTION }` (F adds `EMI`), `enum class RuleMode { AUTO, CONFIRM }`, `enum class RuleStatus { ACTIVE, PAUSED, CANCELLED }`.
- `RecurringRuleDraft(name, kind, type, amount, accountId, toAccountId, categoryId, tagIds, schedule, mode)` for create; `validated(today)` is pure: `requireName(MAX_NAME_LENGTH)`; `requireAmount`; SUBSCRIPTION needs EXPENSE (`KindMismatch`); a transfer needs two different accounts (`SameAccount`) and no category (`TransferCannotBeItemised`); a non-transfer has no destination; the schedule is valid; **the start is at most `RecurringLimits.MAX_PAST_START_DAYS` (366) before today** (`InvalidRange`, §12 Q5), so one save can create at most a year of backlog. Names are **not** unique (two "Rent" rules are legitimate).
- `RecurringRuleEdit(name, amount, accountId, toAccountId, categoryId, tagIds, endDate, maxCount, mode)`: kind, type, frequency, `repeatEvery` and start date are **fixed at creation** (§12 Q1; changing them would rewrite which past dates were due). The end date and count stay editable (a shorter end leaves any waiting dates waiting; the user can skip them).
- The rule's **name** is the title of every transaction it creates (≤ 100 chars, inside `MAX_TITLE_LENGTH`), so search finds "Netflix" and M1b's matcher can compare payees.

**ED5 — The occurrence.**
- `Occurrence(meta, ruleId, dueDate, state: OccurrenceState, transactionId: TransactionId?) : LedgerEntity`; audited `rule_id`, `due_date`, `state`, `transaction_id`. `init` fails closed unless CREATED ↔ `transactionId != null`.
- `enum class OccurrenceState { PENDING, CREATED, SKIPPED }`. Transitions:

  | From | Action | To | Who |
  |---|---|---|---|
  | no row | catch-up, AUTO, transaction created | CREATED | engine (`AuditSource.RECURRING`) |
  | no row | catch-up, CONFIRM; or AUTO that could not create (ED11) | PENDING | engine |
  | no row or PENDING | confirm | CREATED | user (`MANUAL`) |
  | no row or PENDING | skip; or resume after a pause (ED10) | SKIPPED | user |
  | CREATED / SKIPPED | the same action again | unchanged (no-op, nothing written) | — |
  | CREATED / SKIPPED | the other action | refused, `LedgerError.AlreadyHandled` | — |

- CREATED and SKIPPED are final. Deleting the created transaction later leaves the occurrence CREATED, so catch-up never recreates a transaction the user deleted.
- Occurrences are never deleted. A deleted rule's occurrences stay.

**ED6 — Deterministic ids** (`RecurringIds`, pinned by tests because devices store them and M1c sync will compare them):
- occurrence: `NameBasedId.of("recurring-occurrence", ruleId, dueDate.toString())`;
- expense or income: `NameBasedId.of("recurring-transaction", ruleId, dueDate.toString())`; its lines follow from it (`TransactionLines.kt:82`);
- transfer group: `NameBasedId.of("recurring-transfer", ruleId, dueDate.toString())`; legs: `NameBasedId.of("recurring-transfer-leg", groupId, "OUT" | "IN")`.
- The parts are an internal id and an ISO date, never user text. Rule ids are `Uuid7`.

**ED7 — Ledger entry points for generated transactions** (E2a). `:core:recurring` cannot write transactions itself (only the ledger services write them, so the sum invariant cannot be skipped):
- `TransactionService.createRecurring(id: TransactionId, draft: TransactionDraft, confirmed: Boolean): TransactionWithLines`: the same validation and reference checks as `create`; `source = RECURRING`; `state = VERIFIED` if `confirmed` (the user confirmed it), else `UNVERIFIED` (L-6); audit source `MANUAL` if confirmed, else `RECURRING`, for the transaction **and** its lines. A non-null `draft.budgetIds` is refused with `NotAssignable` (generated transactions are never assigned to budgets, §2.2 item 16). An existing id fails (the store never replaces) and writes nothing.
- `TransferService.createRecurring(groupId: String, draft: TransferDraft, confirmed: Boolean): Transfer`: legs get the ED6 leg ids; otherwise as `create`.
- `TransactionLines.create(transaction, drafts, source: AuditSource = MANUAL)` passes the source to `writer.create`.
- **Refactor:** `create` and `createRecurring` share one private builder that takes the id, state, source and audit source; `TransferService.createLeg` takes them too. No behaviour of `create` changes.
- **Not a general "create with any source" API.** M1b generalises when its second source arrives (abstraction bar). KDoc says only `:core:recurring` calls these.
- New `LedgerError.AlreadyHandled` ("This date has already been handled"), mapped in `LedgerErrorMapping.kt` in the same PR (digest `data-and-core.md`).

**ED8 — Catch-up** (`RecurringCatchUp.catchUp(today, zone): CatchUpResult`).
1. Read every **live** (not deleted) rule, by id.
2. For each rule, `through` = `today` if ACTIVE, else `min(today, statusSince)` (a paused or cancelled rule still gets the dates up to the day it was paused or cancelled).
3. `missing` = `OccurrenceEngine.dueDates(schedule, startDate, through)` **minus** the due dates that already have an occurrence row (`occurrences.dueDatesOf(ruleId)`, one read per rule), ascending.
4. Each missing date is **its own `runner.inTransaction`**, which first reads its occurrence by the deterministic id (another run may have made it) and then:
   - **AUTO**: creates the transaction through ED7 (`confirmed = false`), dated `Instant.ofEpochMilli(TimeWindow.ofDates(d, d, zone).startMs)` (start of the due day in the zone; whole ms), then the CREATED occurrence;
   - **CONFIRM**: the PENDING occurrence.
5. **AUTO that cannot create** (the ledger refuses with `NotFound`, `Deleted`, `Archived` or `KindMismatch`, ED11): that date's block has rolled back; a second block writes the PENDING occurrence. Counted as `blocked`. Any other `LedgerError` and any other exception **for one rule** are caught at the rule boundary (never `CancellationException`), counted in `failedRules`, and the loop goes on to the next rule. Nothing is written for the failed date; the next run retries it.
6. Never creates a future date (`through ≤ today`). Returns `CatchUpResult(created, pending, blocked, failedRules)`: numbers only.
- **Idempotent**: a second run finds every row and writes nothing. **Safe under a crash**: each date commits alone, so a crash leaves a prefix done and the rest missing, which the next run fills.
- **No per-run cap.** The backlog is bounded by ED4's 366-day start limit and by time since the last run; measure in H3 before optimising.

**ED9 — Confirm and skip** (`RecurringCatchUp.confirm(ruleId, dueDate, adjust: ConfirmAdjust, today, zone)`, `skip(ruleId, dueDate, today)`). One `runner.inTransaction` each; a refusal writes nothing.
- The rule must exist and be live (`NotFound`/`Deleted`).
- **Actionable dates:** `dueDate` must be a due date of the schedule (`isDueDate`), and either `≤ today` or the rule's **next** due date (the first due date after today with no row, ACTIVE rules only); for a paused or cancelled rule only dates `≤ statusSince`. Otherwise `InvalidRange`.
- `ConfirmAdjust(amount: Paise?, occurredOn: LocalDate?)`: null keeps the rule's amount and the due date. The amount goes through `requireAmount`; the date must be in years `1..9999`.
- Confirm writes the transaction through ED7 (`confirmed = true`, `VERIFIED`, audit `MANUAL`) with the ED6 id for that due date, then inserts or updates the occurrence to CREATED. Skip inserts or updates it to SKIPPED. ED5's table decides no-op versus `AlreadyHandled`.
- Reference failures surface as the ledger's own `Deleted`/`Archived` with the record kind; the UI says "Edit the rule first: its account is no longer available".

**ED10 — Pause, resume, cancel, delete** (`RecurringService`).
- `pause(id, today)`: ACTIVE → PAUSED, `statusSince = today`. PAUSED: no-op. CANCELLED: `InvalidRange`.
- `cancel(id, today)`: ACTIVE → CANCELLED with `statusSince = today`; PAUSED → CANCELLED **keeping** the pause date (nothing after it was ever due). CANCELLED: no-op.
- `resume(id, today)`: PAUSED or CANCELLED → ACTIVE, `statusSince = null`, and **every due date `d` with `statusSince < d < today` and no row is written as SKIPPED** (audited `MANUAL`, one entry each), in the same transaction. Today's date, if due, is left to catch-up. ACTIVE: no-op. A cancelled subscription can be resumed (re-subscribing); §12 Q7.
- `delete`/`restore`: tombstones through `AuditedWriter`. Catch-up ignores deleted rules; occurrences and transactions stay. A restored ACTIVE rule's gap is filled by the next catch-up (automatic dates become unverified transactions, ask-first dates wait): visible, never silent. The feature doc says so.
- Every status change is an audited UPDATE of `status` and `status_since`.

**ED11 — References that become unusable.** Deleting or archiving an account, category or tag that a rule uses is **allowed** (as D Q6 for budget scopes; refusing would make `:core:ledger` depend on recurring). Consequences: an AUTO date waits in "Needs you" marked "Couldn't add automatically"; confirm is refused with the record kind; the rule detail shows a **Needs attention** fact from `RecurringTemplateCheck.problems(rule)` (a read: which referenced records are deleted or archived). An edit validates references **only where they change** (an untouched archived account stays, as `TransactionLines` and `BudgetScopeCheck` do), so the user can always fix one field at a time.

**ED12 — Services: three concrete classes, one holder, one check.**
- **`RecurringStores(rules: RecurringRuleRepository, occurrences: OccurrenceRepository)`**: a plain holder (precedent `BudgetStores`).
- **`RecurringTemplateCheck(accounts, categories, tags)`**: public class, `internal` operations. `requireNew(rule draft or changed fields)`: the account and destination live and not archived; the category live, not archived, of the type's kind; added tags live. `problems(rule): Set<TemplateProblem>` for ED11.
- **`RecurringService(runner, writer, stores, templateCheck, ids)`**: `create(draft, today)`, `edit(id, edit)`, `pause`, `resume`, `cancel`, `delete`, `restore`, `get(id)`. Eight functions.
- **`RecurringCatchUp(runner, writer, stores, transactions: TransactionService, transfers: TransferService)`**: `catchUp`, `confirm`, `skip` and private helpers; a helper that would be the 11th function becomes a top-level private function (digest `build.md`).
- **`RecurringOverview(runner, stores, templateCheck)`**: the reads in ED13.
- No interface on any of them: one implementation each.

**ED13 — Reads** (`RecurringOverview`, each one `runner.inTransaction`; nothing is generated by a read).
- `lists(today): RecurringLists(needsYou: List<DueItem>, active: List<RuleSummary>, inactive: List<RuleSummary>)`.
  - **needsYou**: PENDING occurrences of live rules (any status), oldest first, then by name key, then rule id. Each `DueItem(rule, dueDate, overdue = dueDate < today, blocked = rule.mode == AUTO)`.
  - **active**: ACTIVE rules by **next due** (ascending; a rule with no next date, past its end or count, sorts last), then name key, then id.
  - **inactive**: PAUSED and CANCELLED rules, by name key, then id.
- **next due** (`RuleDates.next(rule, processed, today)`, pure): the first due date `≥ today` with no row; null for a paused or cancelled rule, or past the end or count.
- `upcoming(today, days)`: for ACTIVE rules, due dates in `[today, today + days]` with no row, soonest first.
- `home(today): HomeUpcoming(needsYou, upcoming)`: `needsYou` plus `upcoming(today, LOOKAHEAD_DAYS)`, at most `RecurringLimits.HOME_ROWS` (3) rows in total, overdue first, with the total count for "See all".
- `detail(id, today): RuleDetail(rule, nextDue, recent: List<Occurrence>, problems)`: the newest `RecurringLimits.DETAIL_DATES` (24) occurrences, newest first.

**ED14 — The trigger** (`app/.../recurring/ForegroundCatchUp.kt`, a `DefaultLifecycleObserver`).
- Built and owned by `AppContainer` once `open()` returns ready services (one per process). The container takes an `attachCatchUp: (ForegroundCatchUp) -> Unit` parameter whose default adds it to `ProcessLifecycleOwner.get().lifecycle` on the main thread; Robolectric tests that build a container pass a no-op, and flow tests (which build `AppServices` through `RoomTestKit`, with no container) call `catchUp` directly, so no test gets a background writer it did not ask for (digest `testing.md`: the hang came from reads in flight when a test closes the database).
- On every `ON_START` (a lifecycle replays `ON_START` to an observer added after the process started, so the cold start is covered): on the container scope (IO), if `identity.currentIdentity() != null`, run `catchUp(LocalDate.now(clock()), clock().zone)`, with `clock` the same `() -> Clock` provider the nav host uses. **Single-flight**: a `Mutex.tryLock`; a start while a run is in flight does nothing (that run already uses today).
- After a run that wrote anything, increment `runs: StateFlow<Int>`. Home and the Recurring screen collect it and reload (C Q1 answered: no `Flow` in core).
- Logs `LogEvent.RecurringCatchUpRan(created, pending, blocked, failedRules, took)` and, on an exception outside the per-rule boundary, `LogEvent.RecurringCatchUpFailed` with no fields; never an id, name, amount or date.
- **Dependency:** `androidx-lifecycle-process` in `gradle/libs.versions.toml` at `lifecycle = "2.8.7"` and `implementation(...)` in `app/build.gradle.kts`. It is already on the runtime classpaths and in `verification-metadata.xml`; the lockfile gains compile-classpath entries only. `ManifestHardeningTest` must stay green with no change (no new component; `ProcessLifecycleInitializer` is already merged under the startup provider).
- **Forward delta for H1:** run only after unlock.

**ED15 — Where it lives in the UI (CR `:151`).**
- **More → "Recurring"** opens the Recurring screen.
- **Home → "Upcoming"** section between the quick actions and "Recent transactions" (`HomeScreen.kt:95-96`), **only when** something is waiting or due within 7 days: up to 3 rows (overdue first), "See all" opens the Recurring screen. No tab (§12 Q3).
- The recurring routes (`recurring`, `recurring/detail?id=`, `recurring/edit?id=`) are **direct children of `MAIN`** beside the transaction detail (`PftNavHost.kt:189-191`), so both entries push them.
- **Confirm sheet** (`ConfirmOccurrenceSheet`, `ui/recurring`, consumers: the Recurring screen, Home, the rule detail): a `PftBottomSheet` with the name, the due date, `AmountField` (prefilled) and `DateField` (prefilled with the due date), **Confirm** and **Skip** buttons. The sheet is the confirmation, so Skip needs no second dialog. A blocked date shows "Couldn't add automatically: <reason>" and an **Edit rule** button instead of Confirm when its references are unusable.

**ED16 — The Recurring screen** (`EntityListScreen`).
- `header` = **Needs you**: one row per `DueItem`: glyph, name, "Due 1 Dec" with `StatusChip` "Overdue" (or "Today"), trailing amount (`MoneyText` with the type's semantic, magnitude only), tap → confirm sheet.
- **Active** rows: glyph (category glyph, or a transfer/repeat symbol), title = name, `badge` "Subscription" for a subscription, supporting "Every month · next 1 Jan · adds automatically" (or "· asks you"), trailing amount. Tap → detail.
- **Paused and cancelled** = the collapsed second section, `StatusChip` "Paused since 3 Nov" / "Cancelled".
- FAB → create form. Subtitle "n active".
- The ViewModel reads once on creation and skips the first resume (digest `testing.md`).

**ED17 — The form** (`RecurringEditScreen` on `EditFormScaffold` + `launchSave`).
- Create-only fields: **kind** (two-way segmented "Repeating" / "Subscription"), **type** (Expense / Income / Transfer; hidden for a subscription, which is an expense), **repeats** ("Every" number, ASCII digits 1–99, default 1, + a `SelectField` sheet "day(s)/week(s)/month(s)/year(s)", default month), **first due on** (`DateField`, default today).
- Always editable: **name** ("Provider" for a subscription), **amount** (`AmountField`), **account** (`AccountPicker`), **to account** (transfer only), **category** (`CategoryPicker` of the type's kind; not for a transfer), **tags** (`TagPicker`), **ends** (`SelectField`: "Never" / "On a date" + `DateField` / "After a number of times" + digits 1–1 200), **when due** (two-way segmented "Ask me first" (CONFIRM, the default, §12 Q4) / "Add automatically").
- A live preview line under the schedule: "Next: Mon, 1 Jan" from `OccurrenceEngine`; when the first due date is in the past, "3 past dates will be added now" or "...will wait for you" (so a backlog is never a surprise).
- On edit, the create-only fields show as read-only facts.
- ViewModel ≤ 6 constructor parameters and ≤ 10 functions: field changes go through one `onChange(change)` entry (digest `compose-ui.md`, the budget form).

**ED18 — The rule detail.** `CollapsingHeaderScaffold(Dashboard)`: title = name, subtitle "Every month · next 1 Jan" (or "Paused since 3 Nov"), hero = amount. Body: status chips; a **Needs attention** row when ED11 finds a problem; facts `GroupedSection` (Repeats, First due, Ends, When due, Account (→ To), Category, Tags); **Dates**: the next due date (with Confirm early / Skip through the sheet), then `recent` occurrences ("1 Dec · Added" → transaction detail; "1 Nov · Skipped"; "1 Oct · Waiting" → sheet; a created one whose transaction was deleted reads "Added, then deleted"); **History** (E4e). `BottomActionBar(Pause or Resume, Edit)` with an overflow for Cancel and Delete (Undo through `UndoDeleteSnackbar`).

**ED19 — Configuration (CLAUDE.md §3.5).** Static limits are typed constants in `RecurringLimits` (documented in the module README): `MAX_EVERY = 99`, `MAX_COUNT = 1_200`, `MAX_PAST_START_DAYS = 366`, `LOOKAHEAD_DAYS = 7`, `HOME_ROWS = 3`, `DETAIL_DATES = 24`. Per-rule choices (mode, status, schedule) are DB data, audited. No new setting (§12 Q6).

**Abstraction check.** New interfaces: `RecurringRuleRepository` and `OccurrenceRepository` only (the core → Room persistence boundary every entity has; each has a Room implementation and an in-memory fake). New shared block: `AnchoredDates` (two named consumers, ED3). Everything else is concrete: three services, a check, a holder, the pure engine and `RuleDates`. **Rejected:** a strategy per frequency (an exhaustive `when` over four values is clearer); a generic "generated transaction" port in the ledger (one caller until M1b); a `Flow` or event bus in core (one app-level counter suffices); a watermark column (the set difference is simpler and correct); a `recurring_rule_id` column (§2.2 item 2).

## 4. Data model & schema

**v8 (E3), `MIGRATION_7_8`.** SQL is copied from the exported `8.json`, never written from memory (digest `data-and-core.md`). No `CHECK` constraints: rules live in core and the mappers. Dates are ISO `yyyy-MM-dd` text; enums are stored by name.

| Table | Columns | Keys and indexes |
|---|---|---|
| `recurring_rule` | `MetaColumns` (id, created_at, updated_at, created_by_user_id, created_on_device_id, deleted_at, archived_at: unused, always null); `name TEXT NOT NULL`; `kind TEXT NOT NULL`; `type TEXT NOT NULL`; `amount INTEGER NOT NULL` (paise > 0, enforced in core and mapper); `account_id TEXT NOT NULL`; `to_account_id TEXT NULL`; `category_id TEXT NULL`; `frequency TEXT NOT NULL`; `repeat_every INTEGER NOT NULL`; `start_date TEXT NOT NULL`; `end_date TEXT NULL`; `max_count INTEGER NULL`; `mode TEXT NOT NULL`; `status TEXT NOT NULL`; `status_since TEXT NULL` | PK `id`; FK `account_id` → `account`, `to_account_id` → `account`, `category_id` → `category` (Room default action); indexes on `account_id`, `to_account_id`, `category_id` |
| `recurring_rule_tag` | `rule_id TEXT NOT NULL`, `tag_id TEXT NOT NULL` | PK (`rule_id`, `tag_id`); FK → `recurring_rule`, FK → `tag`; index (`tag_id`) |
| `recurring_occurrence` | `MetaColumns`; `rule_id TEXT NOT NULL`; `due_date TEXT NOT NULL`; `state TEXT NOT NULL`; `transaction_id TEXT NULL` | PK `id` (deterministic, ED6); FK `rule_id` → `recurring_rule`, `transaction_id` → `ledger_transaction`; **UNIQUE** index (`rule_id`, `due_date`) (a unique index is declarable on an `@Entity`; only partial indexes are not); index (`transaction_id`) |

- **Mappers fail closed** (message names the column, never the value) on an unknown `kind`/`type`/`frequency`/`mode`/`status`/`state`, an unparsable date, a non-positive `amount` or `repeat_every`, both `end_date` and `max_count` set, the ED4 `init` disagreements (TRANSFER without `to_account_id`, and so on), and CREATED without `transaction_id` (or another state with one).
- **Audit:** `recurring_rule` and `recurring_occurrence` are entity tables in `AuditedTables`; `recurring_rule_tag` is a `notEntityTable`, with `keysStoredIn = mapOf("tag_ids" to "recurring_rule_tag")` on `recurring_rule` (IT `:173` named this consumer). `RoomRecurringRuleRepository` writes the row and its tag rows in one `runner.inTransaction`.
- **Foreign keys:** a generated transaction is inserted before its occurrence in the same transaction (FKs are enforced, digest `data-and-core.md`).
- **FTS:** the migration writes no FTS content table, so it needs no `rebuild`; the migration test still expects the eight `room_fts_content_sync_*` triggers after it. Generated transactions reach `transaction_fts` through the existing sync triggers like any insert.
- **`ledger_transaction` is unchanged** (§2.2 item 2).
- **Canonical schema:** the core models are canonical; Room entities are persistence DTOs.
- **Forward deltas:** F1 adds the `EMI` kind (core, stored by name); F2 is v9 (adds `recurring_rule.loan_id` alongside its `ledger_transaction` columns); G1 is v10.

## 5. Flows

**Create a rule.** `RecurringEditScreen` → `RecurringEditViewModel.save()` → `PaiseParser`/digit checks at the UI boundary → `RecurringService.create(draft, today)` → `draft.validated(today)` → `runner.inTransaction { templateCheck.requireNew(...); writer.create(rule) [row + recurring_rule_tag rows] }` → Room → SQLCipher. One audit entry. If the first due date is today or earlier, the screen runs `catchUp` once after the save so the user sees the result at once (the next foreground would too).

**Catch-up (foreground).** `ProcessLifecycleOwner ON_START` → `ForegroundCatchUp` (single-flight, IO) → `identity.currentIdentity()` → `RecurringCatchUp.catchUp(today, zone)` → per live rule: `OccurrenceEngine.dueDates(start..through)` − `occurrences.dueDatesOf(rule)` → per missing date, `runner.inTransaction { occurrences.get(id) ?: AUTO: TransactionService.createRecurring(id, draft, confirmed = false) or TransferService.createRecurring(...), then occurrence CREATED; CONFIRM: occurrence PENDING }` → `CatchUpResult` → `LogEvent.RecurringCatchUpRan` → `runs` ticks → Home and Recurring reload.

**Confirm (Ask me first).** "Needs you" row (Recurring screen, Home, or detail) → `ConfirmOccurrenceSheet` (amount, date) → `RecurringViewModel.confirm` → `RecurringCatchUp.confirm(ruleId, dueDate, adjust, today, zone)` → `runner.inTransaction { actionable?; occurrence state check; createRecurring(confirmed = true); occurrence CREATED }`. The transaction is VERIFIED, source `recurring`; audit entries for the transaction, its line and the occurrence, source MANUAL.

**Skip.** Same sheet → `skip(ruleId, dueDate, today)` → occurrence SKIPPED (audited). Nothing else.

**Pause and resume.** Detail → `pause(id, today)` (status PAUSED since today) → later `resume(id, today)` → `runner.inTransaction { SKIPPED for each due date strictly between the pause day and today with no row; status ACTIVE }` → next catch-up handles today.

**Home.** `HomeViewModel.refresh()` → inside its existing single `runner.inTransaction` → `reads.recurring.home(today)` → `HomeState.upcoming` → the Upcoming section (hidden when empty).

## 6. Implementation steps (TDD-ordered)

**Conventions** (as D §6):
- Core tests are Kotest FunSpec under `core/recurring/src/test/kotlin/dev/imagh/pft/recurring/<pkg>/` (property tests with `kotest-property`, already in the catalogue). Ledger additions are tested under `core/ledger/src/test/...`. In-memory recurring repositories live in `core/recurring/src/test/.../fakes/` (one consumer until F, which then moves them to `:core:recurring` testFixtures).
- `RecurringCatchUp` tests use the **real** `TransactionService` and `TransferService` over the ledger's in-memory repositories (`LedgerTestKit`), not a fake of them: the test asserts the stored transaction, its line and the audit entries.
- App JVM tests are Robolectric under `app/src/test/kotlin/dev/imagh/pft/app/`, with `HostedComposeRule`, `awaitMain`, real in-memory Room through `RoomTestKit`; flow tests close the database with `PftDatabase.closeWhenIdle()` and call `catchUp` themselves (ED14), with a fixed clock.
- Migration tests go in `app/src/testDebug/.../data/MigrationTest.kt`; instrumented tests run on `pft35`.

**Every step:**
- **Start.** Read the digest index `docs/learnings/DIGEST.md` and the parts the phase touches (every code PR: `process.md`, `testing.md`; core steps add `data-and-core.md`; E1b, E3 and E4a add `build.md`; screens add `compose-ui.md` and `forms-and-lists.md`); run `graphify query` before reading source; check this step against the base branch (drift since the plan).
- **Tests.** Every Gradle test run goes through `python3 -I tools/agent/runner.py start <worktree> <tag> <gradle args>` (Bash timeout 600000; `runner.py wait <tag>` if it says still running); never `./gradlew` test tasks directly and never a `sleep` wait (the guard refuses both). Run `:core:recurring:check` (or `:core:ledger:check`, `:core:budget:check`) that way before a core commit.
- **Proof.** See red first, and mutation-check each guard with `runner.py mutate` against its one test class (it always restores the file; NO TESTS RAN is not evidence; digest `testing.md`, "Test quality"); refusal tests assert **no row and no audit entry**; idempotency tests assert row counts after the second run, not call counts.
- **Wrap-up.** New `*Samples.kt` prefixes go to `mustBeRemoved` (`app/build.gradle.kts`); a learnings entry; `graphify update .` when structure changed.
- **Schema PR (E3).** `EncryptedMigrationTest` and `EncryptedDatabaseTest` together on `pft35`; they must fail with "A migration from 1 to 8 was required but not found" when the migration is removed.

### Step E0 — Record this plan (docs only)
- **Edits:** this file; a pointer block under M1a §6 "Slice E" (`:368`), its §4 row v8 (`:175`: three tables, no `loan_id`, no `recurring_rule_id`) and its PR row (`:459`); a forward note on M1a F1/F2 (`:391-396`: `EMI` kind and `recurring_rule.loan_id` arrive in F) and H1 (`:422`: catch-up after unlock); a note on C Q8 (`:929`) that E keeps the link on the occurrence instead (§2.2 item 2); a note on CR `:151` pointing at ED15; a learnings entry for §2.2.
- **Tier:** T0.

### Step E1a — `AnchoredDates` in `:core:ledger`. Uses ED3
- **Red:** `core/ledger/src/test/kotlin/dev/imagh/pft/ledger/time/AnchoredDatesTest.kt`: `monthsFrom(2026-01-31, 1) == 2026-02-28`; `(2028-01-31, 1) == 2028-02-29`; `(2026-01-31, 2) == 2026-03-31` (the anchor day comes back); `(2028-02-29, 12) == 2029-02-28`; `(2028-02-29, 48) == 2032-02-29`; negative months; `monthsBetween` across a year boundary and backwards. Properties: the result's day is `min(anchor.day, lengthOfMonth)`; `monthsBetween(anchor, monthsFrom(anchor, k)) == k`. Fails: no class.
- **Green:** `core/ledger/src/main/kotlin/dev/imagh/pft/ledger/time/AnchoredDates.kt`.
- **Refactor:** `PeriodCalculator.kt` drops its private `monthsBetween` (`:106`) and `monthStep` (`:148`) and calls `AnchoredDates`. **`PeriodCalculatorTest` and its properties are unchanged and green**: that is the proof the move preserved behaviour. Ledger README gains `time/`.

### Step E1b — `:core:recurring` and the occurrence engine (R-1). Uses ED1, ED2, ED19
- **Module first** (digest `build.md`, new core module): the first commit already holds `src/main/kotlin/.../RecurringLimits.kt`; `settings.gradle.kts` `include(":core:recurring")`; the root `build.gradle.kts` detekt `source.setFrom(...)` list; lockfile and verification in one runner call (`runner.py start <worktree> e1b-locks --write-verification-metadata sha256 --write-locks --refresh-dependencies buildEnvironment resolveAndLockAll :core:recurring:check`; the guard refuses it as a direct `./gradlew` because it includes `check`), keep only the entries it needs, restore `buildscript-gradle.lockfile`'s junit lines; prove with a runner call adding `--no-build-cache --rerun-tasks`.
- **Red:** `schedule/RecurrenceScheduleTest.kt`: `every` 0 and 100 refused; end date before start refused; both end date and count refused; count 0 and 1 201 refused; years outside `1..9999` refused (each `InvalidRange`). `schedule/OccurrenceEngineTest.kt`:
  - daily every 3; weekly every 2 from a Wednesday; monthly from 31 Jan: 31 Jan, 28 Feb, 31 Mar, 30 Apr; monthly every 2 from 31 Jan: 31 Jan, 31 Mar, 31 May, 31 Jul, 30 Sep, 30 Nov; yearly from 29 Feb 2028: 2029-02-28 … 2032-02-29;
  - `endDate` is inclusive; `maxCount = 3` gives exactly three dates whatever the range; a range wholly before the start is empty; `from > through` is empty; a range near year 9999 stops;
  - `isDueDate` and `firstOnOrAfter` agree with `dueDates`.
  - **Properties:** dates strictly increasing, each `≥ start`, `≤ endDate`, each `isDueDate`; `dueDates(a, b) + dueDates(b + 1, c) == dueDates(a, c)` (no date lost or doubled at a boundary, which is what catch-up relies on); `dueDates(from, to) == dueDates(start, to).filter { it ≥ from }`.
- **Green:** `schedule/{Frequency,RecurrenceSchedule,OccurrenceEngine}.kt`, `RecurringLimits.kt`; `core/recurring/README.md` (all seven headings).
- **Refactor:** none.

### Step E2a — Ledger entry points for generated transactions. Uses ED6 (ids only), ED7
- **Red** (`core/ledger/src/test/...`):
  - `transaction/TransactionServiceRecurringTest.kt`: `createRecurring(id, draft, confirmed = false)` stores the transaction **under `id`**, `source = RECURRING`, `state = UNVERIFIED`, one line with id `NameBasedId.of("transaction-line", id, "1")`; the transaction and line CREATE entries have `AuditSource.RECURRING`, attributed to the current user and device. `confirmed = true` → `VERIFIED` and `AuditSource.MANUAL`. An archived account, an archived category and a category of the wrong kind are refused, with **no row and no audit**. A second call with the same id fails and adds nothing. A non-null `budgetIds` → `NotAssignable`. `create` is unchanged (its tests stay green).
  - `transaction/TransferServiceRecurringTest.kt`: `createRecurring(groupId, draft, false)` gives two legs with the ED6 leg ids, group `groupId`, `UNVERIFIED`, `RECURRING`; a failure writing the **second** leg leaves nothing (digest `data-and-core.md`).
  - `ids/IdsTest`: `RecurringRuleId`, `OccurrenceId`.
  - App: `LedgerErrorMappingTest` covers `AlreadyHandled`.
- **Green:** `TransactionService.createRecurring`, `TransferService.createRecurring`, `TransactionLines.create(..., source)`, `LedgerError.AlreadyHandled`, `Ids.kt`, `LedgerErrorMapping.kt` + string; `TxnSource` KDoc names the entry point.
- **Refactor:** `create`/`createRecurring` share one private builder (TransactionService stays at ≤ 10 functions); `TransferService.createLeg` takes id, state and sources.

### Step E2b — Rule and occurrence models, template check, rule CRUD. Uses ED4, ED5, ED11, ED12
- **Red:**
  - `RecurringRuleTest`: `init` fails closed for each ED4 disagreement; `auditFields()` complete (via the fake repository's `AuditFieldsCheck`); `tag_ids` sorted and joined; `schedule` getter.
  - `OccurrenceTest`: CREATED needs a transaction id and the others must not have one.
  - `RecurringRuleDraftTest` (pure `validated(today)`): blank name, long name, zero amount, over-limit amount, a subscription that is income, a transfer to the same account, a transfer with a category, an expense with a destination, a start 367 days ago (refused) and 366 days ago (accepted).
  - `RecurringTemplateCheckTest`: archived/deleted account, destination, category; wrong-kind category; deleted tag; `problems(rule)` lists exactly the unusable references.
  - `RecurringServiceTest` (lifecycle part): `create` is one audited CREATE, attributed, `status = ACTIVE`; `edit` changes only editable fields, audits only what changed, a no-op writes nothing, an untouched archived account passes while a newly chosen archived one is refused; `delete`/`restore` are audited tombstones; `get` of a deleted rule is null; every refusal writes no row and no audit.
- **Green:** `core/recurring/src/main/kotlin/dev/imagh/pft/recurring/{RecurringRule,RuleKind,RuleMode,RuleStatus,RecurringRuleDraft,RecurringRuleEdit,Occurrence,OccurrenceState,RecurringRuleRepository,OccurrenceRepository,RecurringStores,RecurringTemplateCheck,TemplateProblem,RecurringService}.kt`; fakes `InMemoryRecurringRuleRepository` (tags kept with the row) and `InMemoryOccurrenceRepository` (refuses a duplicate `(rule, due date)` as the UNIQUE index will).
- **Refactor:** none.

### Step E2c — Catch-up, confirm and skip (R-3, R-5). Uses ED5, ED6, ED7, ED8, ED9, ED11
- **Red** (`RecurringCatchUpTest`, `RecurringConfirmTest`; real ledger services over `LedgerTestKit`):
  - **AUTO:** a monthly expense rule starting three months ago → `catchUp` creates exactly 3 UNVERIFIED `RECURRING` transactions dated at the start of each due day in `Asia/Kolkata`, each with one line from the template (category, tags), title = the rule name, and 3 CREATED occurrences pointing at them; audit source RECURRING throughout. **A second run creates nothing and audits nothing** (rows counted). A transfer rule creates both legs per date with ED6 ids.
  - **CONFIRM:** creates PENDING occurrences only; no transaction.
  - **Never silent:** an AUTO rule whose account was archived → PENDING for each date, `blocked` counted, no transaction, no half-written row. A rule whose generation throws an unexpected error (a test double repository) is counted in `failedRules`, another rule in the same run still completes, and the failed date has no row.
  - **Boundaries:** nothing after today; a rule starting today gets today; a deleted rule gets nothing; a PAUSED rule gets dates up to `statusSince` and none after; a CANCELLED one likewise.
  - **Deleting** a created transaction, then running catch-up again → no new transaction, the occurrence still CREATED.
  - **Pinned ids:** the ED6 ids for a fixed rule id and date are asserted as literal strings.
  - **Confirm:** a PENDING date → VERIFIED transaction with the deterministic id and the adjusted amount and date, occurrence CREATED, audit MANUAL; confirming it again is a no-op; skipping it after is `AlreadyHandled`; confirming the rule's **next** future date creates it early, and the later catch-up does not ask again; a date two cycles ahead, a non-due date, and a date after the pause day of a paused rule are `InvalidRange`; a deleted rule is `Deleted`; a confirm whose account was deleted is refused with `Deleted("account")` and writes nothing.
  - **Skip:** PENDING → SKIPPED (audited); skip of the next date early; skip after confirm is `AlreadyHandled`.
- **Green:** `RecurringCatchUp.kt`, `CatchUpResult.kt`, `ConfirmAdjust.kt`, `RecurringIds.kt`.
- **Refactor:** keep `RecurringCatchUp` at ≤ 10 functions (top-level private helpers).

### Step E2d — Pause, resume, cancel and the reads (R-2, R-3, R-5). Uses ED10, ED13
- **Red:**
  - `RecurringStatusTest`: pause → PAUSED since today (audited); pause again no-op; pause of a cancelled rule `InvalidRange`; cancel from PAUSED keeps the pause date; resume after a month-long pause writes SKIPPED for exactly the dates strictly between the pause day and today (audited, one entry each) and leaves today's date to catch-up; resume of a cancelled rule works the same way; resume of an active rule is a no-op.
  - `RecurringOverviewTest`: needsYou order (oldest first, then name, then id) and `overdue`/`blocked` flags; active ordered by next due with past-the-end rules last; inactive by name; next due skips a date confirmed early; `upcoming(today, 7)` window edges (day 7 in, day 8 out); `home(today)` caps at 3 rows with the total count, overdue first; `detail` returns the newest 24 occurrences newest first and the ED11 problems.
  - `RuleDatesTest` (pure).
- **Green:** `RecurringService` gains `pause`, `resume`, `cancel`; `RecurringOverview.kt`, `RecurringLists.kt`, `DueItem.kt`, `RuleSummary.kt`, `RuleDetail.kt`, `HomeUpcoming.kt`, `RuleDates.kt`.
- **Refactor:** README "Public interface" complete.

### Step E3 — Room v8. Uses §4, ED5, ED8
- **Red:**
  - `app/src/testDebug/.../data/MigrationTest.migrate7To8`: tables, columns, the UNIQUE index, FKs; audit triggers and the eight FTS sync triggers survive; a v7 database with data opens at v8 unchanged.
  - `app/src/test/.../data/recurring/RoomRecurringRuleRepositoryTest`: a rule with tags round-trips; each mapper fail-closed case (an unknown enum name, CREATED without a transaction id, a TRANSFER without `to_account_id`, an ACTIVE rule with `status_since`, both end and count) throws with the column named and no value in the message.
  - `RoomRecurringIntegrationTest` (`AppServices` over `RoomTestKit`): catch-up over Room creates the expected transactions, lines and occurrences, and they show in `TransactionQueries.month` with source RECURRING and in `spendingBetween` (an AUTO budget counts them); a second run writes nothing; **two `catchUp` calls launched concurrently** leave exactly one transaction and one occurrence per date; a failing audit write (the existing failing `AuditLog` wrapper) leaves **no transaction and no occurrence** for that date; a direct second insert of the same `(rule_id, due_date)` throws (UNIQUE holds); `AuditColumnsCheck` passes with the new tables registered.
- **Green:** `app/src/main/kotlin/dev/imagh/pft/app/data/recurring/{RecurringRuleEntity,RecurringRuleTagEntity,RecurringOccurrenceEntity,RecurringRuleDao,RecurringOccurrenceDao,RecurringRuleMapper,OccurrenceMapper,RoomRecurringRuleRepository,RoomOccurrenceRepository}.kt`; `PftDatabase` (`VERSION = 8`, entities, DAOs, KDoc version list); `Migrations.MIGRATION_7_8` + `ALL`; `app/schemas/.../8.json`; `SampleDatabase`; `AuditedTables`; `AppServices` gains `recurringRuleRepository`, `occurrenceRepository`, `recurring`, `recurringCatchUp`, `recurringOverview`; `app/build.gradle.kts` adds `implementation(project(":core:recurring"))`.
- **Instrumented:** `EncryptedMigrationTest` + `EncryptedDatabaseTest` on `pft35`.

### Step E4a — The foreground trigger. Uses ED14
- **Red:** `app/src/test/.../recurring/ForegroundCatchUpTest.kt` (Robolectric, real Room, a `LifecycleRegistry.createUnsafe` owner, a fixed clock):
  - with a CONFIRM rule due today, moving the owner to STARTED leaves **one PENDING occurrence**; STOP and START again leaves **still one** (asserted as rows);
  - with no identity, START writes nothing and does not throw;
  - two STARTs back to back while a run is in flight (a gated repository) leave one occurrence per date;
  - `runs` ticks after a run that wrote and not after one that wrote nothing;
  - the clock moved past midnight and START again → the new day's date appears.
  - `LogEventShapeTest` samples for the two new events; `LoggingScanTest` still green.
  - `ManifestHardeningTest` unchanged and green; `:app:dependencies --configuration releaseRuntimeClasspath` diff is empty (the library was already there).
- **Green:** `app/.../recurring/ForegroundCatchUp.kt`; `AppContainer` builds and attaches it on ready (`attachCatchUp` parameter); `libs.versions.toml` `androidx-lifecycle-process`; `app/build.gradle.kts`; `app/gradle.lockfile` (compile-classpath entries); `LogEvent.RecurringCatchUpRan`, `RecurringCatchUpFailed`.
- **Refactor:** none.

### Step E4b — The Recurring screen and the confirm sheet. Uses ED15, ED16; §12 Q3, Q8, Q9, Q11
- **First (T0, owner review):** an HTML mockup in the Cobalt look of the Recurring screen, the confirm sheet, the Home Upcoming section, the form and the detail, `docs/plans/2026-12-07-m1a-slice-e-recurring-mockups.html` (owner memory: look decisions are made on mockups). Build only after the owner approves.
- **Red:**
  - `app/src/test/.../ui/nav/RecurringFlowTest.kt` (nav host, real Room, fixed clock): More → "Recurring" opens the screen; with a CONFIRM monthly rent rule starting last month and catch-up run, "Needs you" shows rent with "Overdue"; tapping opens the sheet with the amount and due date filled; Confirm removes the row, and the Transactions tab shows the rent as Verified with source "Recurring"; Skip on a second rule removes it and its audit trail has the SKIPPED update; an AUTO subscription shows under Active with the "Subscription" badge, its provider name, "Every month · next 1 Jan · adds automatically"; a paused rule lists in the collapsed second section with "Paused since …"; a blocked AUTO date's sheet shows the reason and **Edit rule** instead of Confirm.
  - `RecurringRowMapperTest` (unit): texts per frequency and `every` ("Every 2 weeks"), next due, chips, amount semantics per type (magnitude only).
  - Accessibility: each row reads its name, due state and amount once; chips have text, not colour alone; every action ≥ 48dp.
- **Green:** `ui/recurring/{RecurringScreen,RecurringViewModel,RecurringRowMapper,RecurringTexts,ConfirmOccurrenceSheet,ConfirmSheetState}.kt`; `ui/nav/RecurringRoutes.kt` and `Routes.RECURRING*`; `MoreScreen` row; `LogEvent.EntityKind.RECURRING_RULE` and `EntityAction.CONFIRM/SKIP`; strings. A symbol for the More row and transfer rules is imported through `tools/material-symbols` in its **own commit** (moves the six `category-glyph-symbols-*` goldens, digest `compose-ui.md`).
- **Refactor:** none.

### Step E4c — Create and edit form. Uses ED4, ED17; §12 Q1, Q4, Q5, Q10, Q13
- **Red:**
  - `RecurringEditFlowTest`: from the Recurring screen's FAB, create "Rent ₹25,000 every month, first due on the 5th, ask me first" → listed under Active with the right next date; choose Subscription → the type field disappears and the name is labelled "Provider"; choose Transfer → "To account" appears and Category disappears; switching back drops the destination; "Every" refuses 0, 100 and non-ASCII digits with an inline error; "Ends → After a number of times" refuses 0; a first due date 2 months ago shows "2 past dates will wait for you", and saving shows them in Needs you; on edit, kind, type, repeats and first due are read-only facts, and changing the amount writes one audited UPDATE.
  - `RecurringEditViewModelTest`: each `LedgerError` lands on its field (`SameAccount` on To account, `Archived("account")` on Account, `InvalidRange` on Starts); an unexpected exception shows the fixed message, keeps the typed text, logs `EntitySaveFailed(kind = RECURRING_RULE)` only.
- **Green:** `ui/recurring/{RecurringEditScreen,RecurringEditViewModel,RecurringEditUiState,RecurringEditRules,RepeatFields,EndsField}.kt`; route `recurring/edit?id=`.
- **Refactor:** keep the ViewModel at ≤ 6 parameters / ≤ 10 functions.

### Step E4d — Rule detail and actions. Uses ED10, ED11, ED18
- **Red:** `RecurringDetailFlowTest`: tapping an Active row opens the detail (title, "Every month · next 1 Jan", hero amount, facts); the Dates section lists Added (tap → transaction detail), Skipped and Waiting (tap → sheet) rows and the next date with "Confirm early"; Pause → "Paused since" chip and an advanced clock + catch-up adds nothing; Resume after the clock moved two months → the two dates show "Skipped"; Cancel → listed under Paused and cancelled; Delete → back to the list with Undo, and Undo restores it; with its account archived, the detail shows **Needs attention: account archived** and Edit fixes it; the id in the route that does not exist pops back with a fixed notice.
  - `RecurringDetailMapperTest`: "Added, then deleted" for a CREATED occurrence whose transaction is tombstoned; facts per type.
- **Green:** `ui/recurring/{RecurringDetailScreen,RecurringDetailViewModel,RecurringDetailMapper,RecurringDetailReads,RecurringDetailUiState}.kt`; route `recurring/detail?id=`; `EntityAction.PAUSE/RESUME/CANCEL`.
- **Refactor:** none.

### Step E4e — Rule history. Uses ED18; INT-2
- **Red:**
  - `RoomAuditQueriesTest.forRecurringRule`: returns the rule's entries **and** its occurrences' entries, in `(at, id)` order, and none of another rule's.
  - `RecurringHistoryMapperTest`: "Created", "Amount ₹649.00 → ₹699.00", "Paused", "Resumed", "1 Dec: added automatically", "1 Nov: you confirmed", "1 Oct: skipped"; resume's SKIPPED rows fold into "Resumed · 2 dates skipped"; an unreadable value or unknown id reads "unknown", never raw (digest `data-and-core.md`).
- **Green:** `AuditQueries.forRecurringRule` (core) + `RoomAuditQueries` + one parameterised `AuditDao` query (`entity_type = 'recurring_occurrence' AND entity_id IN (SELECT id FROM recurring_occurrence WHERE rule_id = ?)` united with the rule's own entries; bound arguments only); `ui/recurring/RecurringHistoryMapper.kt` on `ui/common/HistoryRows.kt`; the detail's History section.
- **Refactor:** move any helper a third mapper now shares into `HistoryRows.kt`.

### Step E4f — Home: Upcoming. Uses ED13 (`home`), ED14 (`runs`), ED15
- **Red:**
  - `HomeUpcomingFlowTest`: nothing waiting or due within 7 days → no Upcoming section (Home is as before); an overdue rent and a Netflix due in 3 days → two rows, rent first, "Overdue" chip; tapping rent opens the sheet, Confirm removes the row and Recent shows the rent; "See all" opens the Recurring screen; four waiting dates → three rows and "See all (4)"; after a `ForegroundCatchUp` run that writes (driven in the test), Home shows the new row without leaving the screen.
  - `HomeViewModelTest`: Home's read is still one `runner.inTransaction`.
- **Green:** `HomeReads.recurring: RecurringOverview` and `HomeReads.catchUpRuns: StateFlow<Int>`; `ui/home/UpcomingSection.kt`; `HomeScreen` item between `ACTIONS_KEY` and `RECENT_KEY`; `HomeState.upcoming`.
- **Refactor:** none.

### Step E-final — Integrate
- `docs/features/recurring.md` checked against the emulator; "As built (E)" in M1a; root README status, module map and schema v8; graph refreshed; then the `feat/m1a-recurring` → `main` PR.

### PR breakdown (incremental — required)

**Target branch.** Base feature branch **`feat/m1a-recurring`**, cut from `main` **after D-final is merged** (it needs v7 and `:core:budget`). Slice PRs target it from short branches `feat/m1a-recurring-<slice>`; E-final merges it to `main`. E0 is a docs PR straight to `main` (as D's plan was).

| PR | Scope (steps) | Target | Depends on | Tier (CLAUDE.md §8) | Why it's independently reviewable |
|----|---------------|--------|------------|---------------------|-----------------------------------|
| E0 | this plan and the pointers | `main` | — | T0 docs only | one document |
| E1a | `AnchoredDates` promoted; `PeriodCalculator` refactored onto it | base | E0, D-final | T2 shared date maths under an existing property suite | one behaviour-preserving move |
| E1b | `:core:recurring` module, schedule, engine | base | E1a | T2 pure, property-tested (close to `PeriodCalculator`) | one pure concern plus module wiring |
| E2a | `createRecurring` on both ledger services, ids, `AlreadyHandled` + mapping | base | E1a (parallel with E1b) | T3 transaction write path, audit source, `LedgerError` | ledger-only, no recurring logic |
| E2b | rule and occurrence models, template check, rule CRUD | base | E1b, E2a | T2 entity pattern | lifecycle only |
| E2c | catch-up, confirm, skip | base | E2b | T3 creates transactions unattended; idempotency; never-silent invariant | the generation rules only |
| E2d | pause, resume, cancel; overview reads | base | E2c | T2 state machine and reads over fakes | status and reads only |
| E3 | Room v8, mappers, repositories, wiring | base | E2d | T3 schema + migration, concurrency | adapter and migration only |
| E4a | `ForegroundCatchUp`, `lifecycle-process` on the compile classpath, log events | base | E3 | T3 background writes, concurrency, a dependency declaration | one trigger |
| E4b | mockup (T0, first) then the Recurring screen, More row, confirm sheet | base | E4a | T2 screen with untrusted amount/date input in the sheet | one screen |
| E4c | create and edit form | base | E4b | T2 forms, untrusted input | one form |
| E4d | rule detail and its actions | base | E4c | T2 screen | one screen |
| E4e | rule history (`AuditQueries.forRecurringRule`) | base | E4d | T3 (T2 + `data/` bump) | one section + one query |
| E4f | Home Upcoming section | base | E4b (after E4e in order) | T2 Home read, live refresh | one Home component |
| E-final | slice E → `main` | `main` | E1a–E4f | T0 merge, docs | one capability |

Fifteen PRs, each one session (CLAUDE.md §8: one session per PR). E2a can run in parallel with E1b; everything else is sequential.

**Build phases** (`/orchestrate-pr` step 2: a fresh developer per phase, then a docs phase on Sonnet `medium`; each build phase reports notes for the docs phase):
- **One build phase, then docs:** E1a, E1b, E2a, E2b, E2c, E2d (each is one core layer), E4a (one trigger plus its log events).
- **E3:** (1) Room entities, DAOs, `MIGRATION_7_8` from the exported `8.json` and `migrate7To8`; (2) mappers, repositories and `AppServices` wiring with the over-Room catch-up tests; then docs (including the ER diagram regeneration).
- **E4b:** the mockup first (T0, owner review, its own session step); then (1) ViewModel, row mapper and texts with their tests; (2) the screen, confirm sheet, More row, navigation and goldens; then docs. The symbol import stays its own commit in phase 2.
- **E4c, E4d, E4f:** (1) state, mapper and ViewModel; (2) composables, navigation and goldens; then docs.
- **E4e:** (1) `AuditQueries.forRecurringRule` and `RecurringHistoryMapper`; (2) the history section; then docs.
- **E0, E-final:** T0, no developer.

## 7. Test plan

**Unit (core, Kotest, ≥ 90% on `:core:recurring`, `:core:ledger`, `:core:budget`):** `AnchoredDates` (cases + properties) and the unchanged `PeriodCalculatorTest`; `RecurrenceSchedule` validation; `OccurrenceEngine` (named month-end, leap-year, interval, end and count cases; properties for ordering, bounds and boundary concatenation); `createRecurring` on both ledger services; rule and occurrence models (fail closed, complete audit fields); draft validation; template check; `RecurringService` lifecycle and status; `RecurringCatchUp` (AUTO, CONFIRM, blocked, failed rule isolation, boundaries, idempotency, deleted transaction not recreated, pinned ids); confirm and skip state table; overview ordering and windows; `RuleDates`.

**Integration (app, Robolectric, real in-memory Room):** `migrate7To8`; repositories and mappers (fail closed); catch-up over Room (idempotent, concurrent, atomic on audit failure, UNIQUE holds, generated rows visible in month, search and spending reads); `ForegroundCatchUp` over a real lifecycle registry; `forRecurringRule`; flow tests for the screen, form, detail and Home section. **Instrumented on `pft35`:** encrypted migration 1 → 8.

**Acceptance criteria → tests**

| AC | Test |
|---|---|
| R-1 schedule (daily/weekly/monthly/yearly, interval, start, end or count) | `OccurrenceEngineTest`, `RecurrenceScheduleTest`, `RecurringEditFlowTest` |
| R-2 subscription (provider, cycle, next due, status) | `RecurringRuleDraftTest` (expense only), `RecurringOverviewTest` (next due), `RecurringFlowTest` (badge, provider, cycle), `RecurringStatusTest` |
| R-3 upcoming ahead; automatic vs confirm per item | `RecurringCatchUpTest` (AUTO/CONFIRM), `RecurringOverviewTest` (`upcoming`, `home`), `HomeUpcomingFlowTest`, `RecurringConfirmTest` (early confirm) |
| R-5 missed and overdue surfaced, never silently skipped | `RecurringCatchUpTest` (every date gets an outcome; blocked → PENDING; failed rule leaves the date missing for retry), `RecurringStatusTest` (resume records skips), `RecurringFlowTest` (Overdue) |
| L-6 / X-1 unverified, source recurring | `TransactionServiceRecurringTest`, `RoomRecurringIntegrationTest`, `RecurringFlowTest` |
| L-5 transfers | `TransferServiceRecurringTest`, `RecurringCatchUpTest` (transfer rule), spending read excludes them |
| INT-2 / L-8 audited and attributed | every service test via `shouldHaveAudited`; `RecurringHistoryMapperTest`; `AuditColumnsCheck` |
| X-2 spirit / no duplicates | pinned ids; second run writes nothing; concurrent runs; UNIQUE index |
| CLAUDE.md §3.7 no content in logs | `LogEventShapeTest`, `LoggingScanTest` |

## 8. Security considerations

- **Untrusted input:** the form's name, amount, digits and dates are validated at the UI boundary (`PaiseParser`, ASCII digit check, `DateField`) and again in core (`validated`, `requireAmount`, schedule limits). Route arguments (rule id, due date in the sheet's saved state) are untrusted text, parsed strictly in the ViewModel; a bad value falls back or pops with a fixed notice.
- **Fail closed:** mappers refuse unknown or inconsistent rows without echoing values; `init` blocks refuse inconsistent models; a refused write leaves no row and no audit; a failed date is retried, never guessed; ED7's entry points refuse an existing id instead of replacing.
- **Invariants (CLAUDE.md §3.8):** auto-created transactions are UNVERIFIED and source `recurring`; nothing is skipped without a user action; nothing is created twice; the sum invariant stays in the ledger (recurring never writes transactions or lines itself).
- **Queries:** Room DAOs with bound arguments only; the history query is a fixed `@Query`.
- **Logging:** numbers and enums only (`RecurringCatchUpRan`, `EntityKind.RECURRING_RULE`); no name, amount, date or id.
- **Android surface:** no new permission, component, exported entry or network; `lifecycle-process` adds no manifest entry beyond the already-merged startup provider (`ManifestHardeningTest`). Screens inherit `FLAG_SECURE` from the single activity.
- **Dependencies:** no new artifact; `lifecycle-process` 2.8.7 is already resolved and verified; the OWASP scan already covers the runtime classpath it is on.
- **Per PR:** E2a refuses non-null `budgetIds` and duplicate ids; E2c never catches `CancellationException` and never swallows silently (counted and logged as numbers); E3 migration from exported JSON, encrypted migration on `pft35`; E4a single-flight, no background writer in tests; E4b–E4d no exception text shown or logged; E4e one parameterised query, unknown values shown as "unknown".

## 9. Documentation updates (all required surfaces)

| Surface | What | Step |
|---|---|---|
| Inline KDoc | every public class and function in `:core:recurring`; `AnchoredDates`; `createRecurring` on both services ("only `:core:recurring` calls this"); `TxnSource` KDoc; `AlreadyHandled`; Room entities, DAOs and mappers; `ForegroundCatchUp`; new composables | each |
| `core/recurring/README.md` | Purpose · Responsibilities & boundaries · Public interface · Data it owns · Configuration (`RecurringLimits`, per-rule data in the DB) · Dependencies · How to run & test | E1b, E2b–E2d |
| `core/ledger/README.md` | `time/AnchoredDates`, `createRecurring`, recurring ids, `AlreadyHandled`, `AuditQueries.forRecurringRule` | E1a, E2a, E4e |
| `core/budget/README.md` | `PeriodCalculator` now uses `AnchoredDates` | E1a |
| `app/README.md` | `data/recurring`, `recurring/ForegroundCatchUp`, `ui/recurring`, `ui/home` (Upcoming), `ui/more`, navigation (recurring routes under `MAIN`) | E3, E4a–E4f |
| `docs/features/recurring.md` (new) | what rules and subscriptions are for; schedules (month-end and 29 Feb rules; end date or count); add automatically vs ask me first; Needs you, overdue, confirm (adjust amount and date), skip, confirm early; pause, resume (dates inside a pause are recorded as skipped), cancel, delete and restore (a restored rule fills its gap); what happens when an account is archived; Home's Upcoming; that generated transactions are unverified and count in AUTO budgets | E4b–E4f |
| `docs/features/transactions.md` | source "Recurring"; a generated transaction can be edited, verified and deleted like any other, and deleting it does not bring it back | E4b |
| `docs/architecture/data-model.md` | v8 tables, keys, the UNIQUE index, fail-closed rules, the occurrence as the only link to a transaction; regenerate the ER diagram with `python3 tools/erdiagram/erdiagram.py` (the `erdiagram-fresh` push hook fails otherwise) | E3 |
| `docs/architecture/code-structure.md` | `:core:recurring` layout; `ledger/time/`; `app/recurring/` | E1a, E1b, E4a |
| `docs/architecture/overview.md` | module diagram (`ledger ← recurring`); the foreground trigger and why no core `Flow`; generated transactions go through the ledger services | E1b, E4a |
| `docs/plans/2026-10-28-m1a-core-ledger.md` | pointers (E0); "As built (E)" (E-final) | E0, E-final |
| `docs/plans/2026-11-18-m1a-slice-c-transactions.md`, `2026-11-25-m1a-cobalt-redesign.md` | notes on Q8 and `:151` | E0 |
| `docs/learnings/README.md` + the matching `docs/learnings/digest/` part | one entry per PR; digest lines for standing rules (deterministic recurring ids, the trigger's test rule, `AnchoredDates`) | each |
| Root `README.md` | status, schema v8, module map (`core/recurring`) | E1b (module map), E-final |

## 10. Risks & mitigations

| Risk | Impact | Mitigation |
|---|---|---|
| A due date is generated twice | double-counted money | deterministic occurrence and transaction ids; the per-date transaction re-reads its row; UNIQUE `(rule_id, due_date)`; single-flight trigger; concurrent-run test on Room |
| A due date is silently missed | R-5 broken | set difference from the start (no watermark); boundary-concatenation property on the engine; blocked AUTO → PENDING; a failed rule writes nothing and is retried; resume records skips explicitly |
| Month-end and 29 Feb anchors drift | wrong dates for ever | computed from the anchor (`AnchoredDates`), never chained; named cases and properties; shared with budgets so one fix serves both |
| Day boundary in the wrong zone | an item a day early or late | core takes `today` and `zone`; the trigger asks the clock per run; tests in `Asia/Kolkata` with the clock moved past midnight |
| A huge backlog on first run | slow foreground, many rows | start ≤ 366 days back; each date its own transaction; measured in H3 with the 50k data set |
| The trigger runs inside unrelated Robolectric tests | flaky tests, the known hang | the container attaches it through a parameter tests replace; flow tests call `catchUp` themselves |
| A public `createRecurring` is misused by the UI | manual entries marked recurring | KDoc; reviewer checks no `ui/` caller; M1b replaces it with a general entry point when its second source arrives |
| `TooManyFunctions` / `LongParameterList` mid-PR | stalled E2c/E4c | three services, `RecurringStores` and the `onChange` form entry decided up front (ED12, ED17) |
| Golden churn from new symbols | noisy review | symbols in their own commit; re-record only the affected goldens |
| Restoring a deleted rule creates a backlog the user did not expect | surprise rows | they are unverified or waiting, never silent; the feature doc says so; §12 Q7 lets the owner choose otherwise |

## 11. Rollout & verification

1. After each PR: `check --no-build-cache` green through `runner.py start` (a pass stamps the tree, so the pre-push hook skips its own `check`), coverage ≥ 90% on `:core:recurring`, `:core:ledger` and `:core:budget`.
   After E1b (the first PRs built under the agent usage round 2 workflow), rerun the transcript analysis in `2026-12-07-agent-usage-v2.md` §11 and compare developer peak context, total per PR and the share spent on polls with its §2.
2. After E3: `migrate7To8` on the JVM; `EncryptedMigrationTest` + `EncryptedDatabaseTest` on `pft35` against a v7 database holding real-shaped (redacted) data; the pre-migration backup is written.
3. After E4b–E4d on `pft35` (debug build), with the emulator date set to 7 Dec, driven with `tools/agent/ui.sh list` / `ui.sh tap <text>` (never a raw `uiautomator` dump):
   - create "Rent ₹25,000, every month, first due 5 Nov, ask me first": Needs you shows 5 Nov and 5 Dec as Overdue; confirm 5 Nov at ₹25,500 and skip 5 Dec; the Transactions tab shows one verified ₹25,500 rent on 5 Nov, source Recurring;
   - create "Netflix ₹649, subscription, every month, first due 1 Dec, add automatically": one unverified Netflix on 1 Dec appears; the Groceries-style AUTO budget covering Entertainment counts it;
   - kill the app and reopen twice: no second Netflix and no second rent;
   - archive the Netflix account, move the emulator date to 2 Jan, reopen: 1 Jan waits in Needs you as "Couldn't add automatically"; unarchive and confirm it;
   - pause Netflix, move the date to 5 Mar, resume: 1 Feb and 1 Mar show Skipped in its detail and its history says "Resumed · 2 dates skipped";
   - a transfer rule "SIP ₹5,000 to Investments" creates both legs, not counted as spending;
   - "Confirm early" on next month's rent, then move the date past it: it is not asked again.
4. After E4f: Home shows Upcoming only when something is waiting or due within 7 days; confirming from Home updates Recent.
5. E-final: the feature doc matches the emulator; graph refreshed.
6. **Rollback:** each PR reverts on the base; after E-final, reverting the merge leaves v8 tables unused (Room never downgrades; there is no destructive down-migration), so a forward fix is preferred. Generated transactions are ordinary transactions and stay valid either way.

## 12. Open questions

The owner can accept every default at once, as for slice D.

| # | Question | Default |
|---|---|---|
| Q1 | Are a rule's kind, type, frequency, "every" and first due date fixed after creation (to change them, cancel it and create another)? | **Yes.** Editing them would change which past dates were due; amount, accounts, category, tags, name, end and mode stay editable |
| Q2 | Keep the link from a transaction to its rule only on the occurrence (`recurring_occurrence.transaction_id`), and **not** add `recurring_rule_id` to `ledger_transaction` (amends C Q8)? | **Yes** (§2.2 item 2) |
| Q3 | Where does "Upcoming" live: a Home section (only when something is waiting or due within 7 days, up to 3 rows, "See all") plus a "Recurring" row in More, and no tab? | **Yes** |
| Q4 | Default "When due" for a new rule: "Ask me first"? | **Yes**: nothing is added without you unless you choose it |
| Q5 | A first due date at most 366 days in the past (so one save creates at most a year of backlog)? | **Yes** |
| Q6 | The 7-day lookahead as a constant now, and a setting only when a settings screen needs it (amends M1a §3.2 item 8)? | **Yes** |
| Q7 | Pause and resume: dates inside a pause are recorded as **Skipped** on resume (visible and audited), and a cancelled subscription can be resumed the same way? A restored (undeleted) rule fills its gap instead (automatic dates unverified, ask-first dates waiting)? | **Yes** |
| Q8 | Allow confirming or skipping the **next** upcoming date early (rent paid two days early)? | **Yes**, the next date only |
| Q9 | The confirm sheet lets you change the amount and the date (a variable bill); everything else comes from the rule, and you edit the transaction afterwards for more? | **Yes** |
| Q10 | A subscription's provider is its name (labelled "Provider"), with no separate provider field? | **Yes** |
| Q11 | An HTML mockup of the screens for your review before E4b? | **Yes** |
| Q12 | Archiving or deleting an account, category or tag a rule uses is allowed (its automatic dates then wait for you as "Couldn't add automatically", and the rule detail says what to fix), as for budgets (D Q6)? | **Yes** |
| Q13 | A rule ends on a date **or** after a number of times, not both (R-1)? | **Yes** |
