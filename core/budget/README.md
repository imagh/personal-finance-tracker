# `:core:budget` — budgets

## Purpose

The budget logic of the household ledger: what a budget's periods are, the budget model with its dated
limit revisions, and the budget lifecycle (and, in later slice D steps, spending counts, progress and
pace). Pure Kotlin/JVM, no Android imports, no zone, no third-party runtime dependency (only
`:core:ledger` and, through it, `:core:money`).

**Built so far:** the period maths in `period/` (D1) and the model, repositories and `BudgetService`
(D2b). Counting and progress (D2c), Room (D3) and assigning transactions (D3b) follow; this README
grows with each.

## Responsibilities & boundaries

- **Owns:** `PeriodType`, `BudgetSchedule`, `BudgetPeriod` and `PeriodCalculator` (where a budget's
  periods start and end, as calendar dates); `Budget`, `BudgetRevision` and what they are made of; the
  budget rules in `BudgetService`; the repository interfaces `BudgetRepository` and
  `BudgetRevisionRepository`; `BudgetAssignmentCheck`, the implementation of the ledger's
  `AssignableBudgets` port (a transaction's `budgetIds` belong to `:core:ledger`).
- **Does not own:** persistence (Room implements the repository interfaces in `app`, from step D3),
  the conversion of a period to epoch milliseconds (a time-zone matter: `:core:ledger` gets
  `TimeWindow.ofDates` in D2a), UI, logging, money (`:core:money`), ids, audit and `LedgerError`
  (`:core:ledger`).
- **Layering:** `money <- ledger <- budget`. `app` depends on this module; this module never depends
  on `app`, and `:core:ledger` never depends on it.
- **Untrusted input:** `BudgetSchedule` is the boundary for the dates a user picks. It refuses a
  missing or stray end date, an end before the start, and any year outside 1 to 9999, with
  `LedgerError.InvalidRange` (a fixed message; no date appears in an error). `BudgetDraft` and
  `BudgetEdit` are the boundary for everything else a user types (see "Budgets" below): a name, a limit,
  a threshold and a scope are checked before anything is written, and a refused call leaves no row and
  no audit entry.
- **No logging, no user text in errors.** Nothing here logs. `LedgerError.DuplicateName("budget")` names
  the kind of record, never the name; no error carries an amount, a name or an id.

## Public interface

### Budgets (package `dev.imagh.pft.budget`)

| API | Behaviour |
|-----|-----------|
| `BudgetService(runner, writer, budgets, revisions, scopeCheck, ids)` | The lifecycle, below. Concrete, no interface (one implementation). |
| `create(draft): Budget` | Validates, then writes the budget and its revision 1 (effective from the anchor), both audited CREATE and attributed, in one transaction. |
| `edit(id, edit, today): Budget` | Name, threshold, scope (AUTO only) and the limit. A changed limit is written as the revision for the start of the period shown on `today`. A name-only edit writes no revision; an edit that changes nothing writes nothing. |
| `archive` / `unarchive` / `delete` / `restore(id): Budget` | Audited and idempotent. Delete is a tombstone and leaves every revision as it is; restore refuses a name a live budget has taken since. |
| `get(id, today): BudgetWithLimit?` | The budget and its limit for the period shown on `today`; null if unknown or deleted (an archived one is returned). |
| `lists(): BudgetLists(active, archived)` | Overall budgets first, then by name ignoring case, then by id. Deleted budgets are in neither. |
| `assignable(date): List<Budget>` | The budgets the transaction form offers for a transaction dated `date`: active MANUAL budgets with a period containing `date`, in `lists()` order. A monthly or yearly budget anchored after `date` and a CUSTOM one that ended before it are absent; a NONE budget contains every date on or after its anchor. |
| `Budget(meta, name, schedule, counting, alertThresholdBps)` | The entity. Stored as flat columns (`periodType`, `anchorDate`, `customEndDate`, `countingMode`, `scopeKind`, `categoryIds`, `tagIds`) because the audit check wants a property per column; `schedule`, `counting`, `scope` and `isOverall` read them back. Parts that disagree (a MANUAL budget with a scope, `OVERALL` with ids, `SELECTED` with none, AUTO with no kind) fail closed with `IllegalArgumentException`. |
| `BudgetRevision(meta, budgetId, effectiveFrom, limitAmount)` | The limit from a date on. Its id is `NameBasedId.of("budget-revision", budgetId, effectiveFrom)`, so a second edit in the same period updates it. Never tombstoned. |
| `BudgetCounting` (`Auto(scope)` / `Manual`), `CountingMode`, `BudgetScope`, `ScopeKind` | AUTO counts by scope (empty scope = overall); MANUAL has no scope. The mode is fixed at creation. |
| `BudgetDraft(name, schedule, limit, counting, alertThresholdBps)`, `BudgetEdit(name, limit, scope, alertThresholdBps)` | Untrusted input. An edit has no period fields and no mode; its `scope` is null for a MANUAL budget and non-null for an AUTO one, else `InvalidRange`. |
| `Revisions.limitFor(revisions, periodStart): Paise` | The live revision with the greatest `effectiveFrom` on or before the period start, whatever the list order; none is `IllegalStateException` (stored data is inconsistent). |
| `BudgetRepository`, `BudgetRevisionRepository` | The persistence boundary Room implements in D3 (`allLive()`, `forBudget(id)`). |
| `BudgetAssignmentCheck(budgets)` | The budget side of `:core:ledger`'s `AssignableBudgets` port (D3b, BD16): `requireAssignable(ids)` passes only live, unarchived MANUAL budgets and checks the ids in the order given (`NotFound`, `Deleted`, `Archived`, then `NotAssignable` for an AUTO budget). `TransactionLines` passes only the **added** ids, so a budget archived after it was assigned never blocks an edit. Errors name no budget. |
| `scope.BudgetScopeCheck(categories, tags)` | Public class with `internal` operations so the service's public constructor can take it (six parameters). Checks scope references only where they change. |

**The rules, in one place.**

- A name is trimmed, 1 to 100 characters, and unique among live budgets ignoring case
  (`Validation.nameKey`); archived budgets hold their name, deleted ones free it, `restore` checks again.
- The limit is positive and at most `LedgerLimits.MAX_AMOUNT`; the threshold is 1 to 10,000 basis points;
  a scope names at most `BudgetLimits.MAX_SCOPE_ITEMS` (50) categories and tags in total.
- An added category must be live, unarchived and an expense category (`NotFound`, `Deleted`, `Archived`,
  `KindMismatch`); an added tag must be live and unarchived. A reference already in the scope may stay
  however its state has since changed, so an edit of the name never fails on an old scope.
- **Limit revisions (B-4).** Create writes revision 1 on the anchor. An edit that changes the limit writes
  the revision for `PeriodCalculator.shown(schedule, today).start`: insert if none, **update** if that
  period already has one (the id is deterministic), so earlier periods keep their limit. For CUSTOM and
  NONE there is one period, so an edit always updates revision 1 and the previous limit stays visible
  in the revision's UPDATE audit entry.

### Periods (package `dev.imagh.pft.budget.period`)

All pure functions over `java.time.LocalDate`.

| API | Behaviour |
|-----|-----------|
| `PeriodType { WEEKLY, MONTHLY, YEARLY, CUSTOM, NONE }`, `repeats` | `repeats` is true for WEEKLY, MONTHLY and YEARLY. CUSTOM and NONE are the **single-period** types: no stepper, no past periods. |
| `BudgetSchedule(type, anchor, customEnd = null)` | The anchor is the date the user picks as "Starts on". `customEnd` is set for CUSTOM and for no other type. Validated in `init`, so `copy()` is checked too. |
| `BudgetPeriod(start, endInclusive)` | `endInclusive == null` is an **open** period (NONE only). `contains(date)` (`in`), `days: Int?` (both ends counted; null for an open period). An end before the start is refused. |
| `PeriodCalculator.containing(schedule, date)` | The period holding `date`: null before the anchor, and after a CUSTOM range. For NONE, the one open period whenever `date` is on or after the anchor. |
| `PeriodCalculator.first(schedule)` | The period that starts on the anchor. |
| `PeriodCalculator.previous(schedule, period)` / `next(schedule, period)` | Null at the first period, and always null for CUSTOM and NONE; `next` is also null once the next period would start after year 9999. |
| `PeriodCalculator.shown(schedule, today)` | The period containing `today`, else the first (today is before the anchor, or a CUSTOM range has ended). |
| `PeriodCalculator.previousPeriods(schedule, period, n)` | Up to `n` earlier periods, newest first; stops at the first; empty for CUSTOM and NONE; a negative `n` is refused. |

### The five period types

- **WEEKLY:** period *k* starts at `anchor + 7k` days (a Monday anchor gives Monday to Sunday).
- **MONTHLY:** period *k* starts in the month `anchor + k months`, on the anchor's day or on the
  month's last day if it is shorter.
- **YEARLY:** the same rule with a 12-month step. A 1 April anchor gives Indian financial years.
- **CUSTOM:** one range, `[anchor, customEnd]`; a date outside it has no period.
- **NONE:** one open period `[anchor, ...)`. A NONE budget may start in the past or the future.

### The 31st rule and the 29 February rule

Every period start is computed **from the anchor, never chained from the previous start**.

- A MONTHLY anchor on the 31st starts on 31 Jan, 28 Feb (29 in a leap year), **31 Mar** (not 28 Mar),
  30 Apr, and so on. Chaining from February's start would stick on the 28th for ever.
- A YEARLY anchor on 29 Feb starts on 28 Feb in a common year and on **29 Feb again** in the next
  leap year: 29 Feb 2028, 28 Feb 2029, 28 Feb 2030, 28 Feb 2031, 29 Feb 2032. A period ends the day
  before the next one starts, so those periods run 29 Feb 2028 - 27 Feb 2029 (364 days) and
  28 Feb 2031 - 28 Feb 2032 (366 days). Every other YEARLY period is 365 or 366 days.

The periods of a repeating schedule are contiguous and never empty: `next(p).start == p.end + 1`
and `previous(next(p)) == p`.

## Data it owns

Two audited entities, written only through `AuditedWriter` (audit types `budget` and `budget_revision`):

| Entity | Audited fields |
|--------|----------------|
| `Budget` | `name`, `period_type`, `anchor_date`, `custom_end_date`, `counting_mode`, `scope_kind` (empty for MANUAL), `category_ids` and `tag_ids` (ids sorted and joined with `,`, empty when none), `alert_threshold_bps` |
| `BudgetRevision` | `budget_id`, `effective_from`, `limit_amount` (paise) |

Their Room tables arrive in D3 (schema v7). Money is `Paise`, percentages are basis points; there is no
floating point.

## Configuration

Static values are typed constants in `BudgetLimits` (CLAUDE.md §3.5), not environment settings: they
are not secrets and do not vary per install.

| Constant | Value | Meaning |
|----------|-------|---------|
| `MAX_SCOPE_ITEMS` | 50 | Most categories and tags together in one budget's scope |
| `DEFAULT_ALERT_THRESHOLD_BPS` | 8,000 | The alert threshold a new budget starts with (80%) |
| `MIN_ALERT_THRESHOLD_BPS` / `MAX_ALERT_THRESHOLD_BPS` | 1 / 10,000 | The bounds of the per-budget threshold |

The **per-budget alert threshold** itself is runtime, per-budget user data: a column on `budget`,
audited when it changes (CLAUDE.md §3.5), set on create and changed with `edit`. The period rules are
fixed by design, and the year limits (1 to 9999) are the same range `TransactionFilter` uses.

## Dependencies

- `api(project(":core:ledger"))`: ids (`BudgetId`, `BudgetRevisionId`), `AuditedWriter`, `Validation`,
  `LedgerError`, the category and tag repositories the scope check reads. `:core:money` comes with it.
- Tests: `testFixtures(project(":core:ledger"))` (`LedgerTestKit`, the in-memory store and entity
  repository, the audit matchers), plus Kotest (runner, assertions, property) from the
  `pft.kotlin-core` plugin.

## How to run & test

```bash
./gradlew :core:budget:check    # tests, ktlint, detekt and the 90% JaCoCo line-coverage floor
```

Tests are Kotest `FunSpec`s. The budget model and service tests are in `src/test/kotlin/dev/imagh/pft/budget/`
over `BudgetFixture` (a `LedgerTestKit` plus the in-memory `InMemoryBudgetRepository` and
`InMemoryBudgetRevisionRepository` in `.../fakes/`, whose `allLive()` and `forBudget()` return rows
newest first so a service that relied on insertion order is exposed); every refusal test asserts no row
and no audit entry, and a failing-store wrapper proves create and edit are all or nothing.

The period tests are under `src/test/kotlin/dev/imagh/pft/budget/period/`. The calendar
rules have example tests (the 31st, the leap year, year 9999) and property tests (`checkAll` over
anchors in years 1900 to 2200, including generated 29 Feb and 28th to 31st anchors): every date from
the anchor on is in exactly one period, `next` and `previous` undo each other, and a YEARLY start
keeps the anchor's month and day.
