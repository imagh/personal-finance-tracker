# `:core:recurring` — recurring transactions and subscriptions

## Purpose

The recurring-rule logic of the household ledger (PRD R-1 to R-5): when a rule falls due, the rule and
occurrence models with rule create, edit, delete and restore, and, in later steps of slice E, pause, resume
and cancel, catch-up and the confirm and skip actions. Pure Kotlin/JVM, no Android
imports, no zone, no third-party runtime dependency (only `:core:ledger` and, through it, `:core:money`).

**Built so far (steps E1b and E2b):** the schedule and the occurrence engine in `schedule/`,
`RecurringLimits`, the rule and occurrence models, their repository interfaces, the template check and
`RecurringService` (create, edit, delete, restore, get). Pause, resume, cancel, catch-up and the reads arrive
in E2c and E2d, Room in E3 and the screens in E4 (plan `docs/plans/2026-12-07-m1a-slice-e-recurring.md`).

## Responsibilities & boundaries

- **Owns:** `Frequency`, `RecurrenceSchedule` and `OccurrenceEngine` (the dates a schedule falls due on, as
  calendar dates), `RecurringLimits` (the static bounds), the rule and occurrence models, the rule rules
  (`RecurringService`) and the check of what a rule points at (`RecurringTemplateCheck`).
- **Does not own:** the month arithmetic (`AnchoredDates` is in `:core:ledger`, shared with `:core:budget`),
  persistence (Room implements the repository interfaces in `app`, from E3), the conversion of a date to
  epoch milliseconds (a time-zone matter, done by the caller), UI, logging, money (`:core:money`), ids,
  audit and `LedgerError` (`:core:ledger`).
- **Layering:** `money <- ledger <- recurring`. This module does **not** depend on `:core:budget`; `app`
  depends on it and it never depends on `app`.
- **Untrusted input:** `RecurrenceSchedule.validated()` is the boundary for what a user picks (the step,
  the end date, the count, the start). It refuses anything out of range with `LedgerError.InvalidRange`
  (a fixed message; no date or number appears in an error), and the engine runs it on every call, so an
  invalid or corrupt stored schedule never produces a date.
- **Untrusted input, rules:** `RecurringRuleDraft` and `RecurringRuleEdit` are untrusted until the service
  has validated them (name, amount, shape of the accounts and category, schedule, first date), before any
  write. A refused call writes no row and no audit entry. `RecurringRule` and `Occurrence` also fail closed on
  construction with `IllegalArgumentException` (fixed message) when their parts disagree.
- **No logging, no user text in errors.** Nothing here logs.

## Public interface

Package `dev.imagh.pft.recurring.schedule`.

| API | Behaviour |
|-----|-----------|
| `Frequency` | `DAILY`, `WEEKLY`, `MONTHLY`, `YEARLY`. |
| `RecurrenceSchedule(frequency, every, start, endDate, maxCount)` | Plain data (not checked on construction, so a stored row can be rebuilt through it). `every` is the step in `Frequency` units; `start` is due date 0; at most one of `endDate` (the last day a date may fall on, inclusive) and `maxCount` (how many dates there are in all) is set. |
| `RecurrenceSchedule.validated(): RecurrenceSchedule` | Returns the schedule or throws `LedgerError.InvalidRange` when: `every` is outside `1..99`; both `endDate` and `maxCount` are set; `endDate` is before `start`; `maxCount` is outside `1..1,200`; `start` or `endDate` is outside years 1 to 9999. |
| `OccurrenceEngine.dueDates(schedule, from, through): List<LocalDate>` | The due dates in `[from, through]`, both inclusive, ascending. Empty when `from > through` or the range is before the start or after the end. Splitting a range at any day loses no date and repeats none (`dueDates(a, b) + dueDates(b + 1, c) == dueDates(a, c)`), which is what catch-up relies on. The list is as long as the range, so callers ask for a bounded one. |
| `OccurrenceEngine.isDueDate(schedule, date): Boolean` | Whether `date` is one of the schedule's due dates. |
| `OccurrenceEngine.firstOnOrAfter(schedule, date): LocalDate?` | The first due date on or after `date` (the start if `date` is earlier), or null once the schedule has ended. |

**The rule (plan ED2).** Due date *k* (0 is the start) is computed **from the start, never chained from the
previous date**, so a rule on the 31st comes back to the 31st after February:

- DAILY: `start + k·every` days. WEEKLY: `start + 7·k·every` days.
- MONTHLY: `AnchoredDates.monthsFrom(start, k·every)`: the start's day, or the last day of a shorter month
  (31 Jan, 28 Feb, 31 Mar, 30 Apr...).
- YEARLY: `AnchoredDates.monthsFrom(start, 12·k·every)`: a 29 Feb start is 28 Feb in a common year and
  29 Feb again in the next leap year.
- A date exists only while `k < maxCount` (when set), it is on or before `endDate` (when set), and its year
  is 9999 or less.

The first date of a range is found by an estimate (`ceil` of the days over the step, or the month count
floor-divided by the step in months, plus one if that date is still before the range), never by walking from
the start, and the engine stops at the range end, so a range near year 9999 is short, not an error. Day and
month counts are `Long`, and a range is clamped to years 1 to 9999 before any date is built, so no input
overflows `LocalDate`.

Package `dev.imagh.pft.recurring`.

| API | Behaviour |
|-----|-----------|
| `RecurringRule` | The rule: name, `kind`, `type`, `amount`, accounts, `categoryId`, `tagIds`, the schedule as flat fields (`frequency`, `repeatEvery`, `startDate`, `endDate`, `maxCount`; `schedule` offers them as a `RecurrenceSchedule`), `mode`, `status`, `statusSince`. `init` fails closed: a transfer has a destination and no category, other types have no destination, a subscription is an expense, `statusSince` is null exactly when ACTIVE, and the schedule passes `schedule.validated()` (so a bad one is `LedgerError.InvalidRange`, not `IllegalArgumentException`). Amount positivity is the service's check (and the Room mapper's in E3). |
| `RuleKind`, `RuleMode`, `RuleStatus` | `RECURRING` / `SUBSCRIPTION`; `AUTO` / `CONFIRM`; `ACTIVE` / `PAUSED` / `CANCELLED`. |
| `RecurringRuleDraft`, `RecurringRuleEdit` | What the user enters for a new rule, and for an edit (name, amount, accounts, category, tags, end or count, mode). Untrusted until validated. |
| `Occurrence`, `OccurrenceState` | What became of one due date: `PENDING`, `CREATED` or `SKIPPED`. `transactionId` is set exactly when CREATED. At most one per `(rule, due date)`. |
| `RecurringRuleRepository`, `OccurrenceRepository` | The store interfaces Room implements in E3. |
| `RecurringStores(rules, occurrences)` | Holds both stores, so a service constructor stays within detekt's limit. |
| `RecurringTemplateCheck(accounts, categories, tags)` | Public class with `internal` operations (so `RecurringService`'s public constructor can take it): `requireNew` refuses a new reference that is missing, deleted or archived (a category also of the wrong kind); `problems` reads which references of a rule are unusable now. |
| `TemplateProblem(record, recordId, state)` | One unusable reference: `TemplateRecord` (`ACCOUNT`, `DESTINATION`, `CATEGORY`, `TAG`), the id (never a name), and `ProblemState` (`MISSING`, `DELETED`, `ARCHIVED`; DELETED wins over ARCHIVED). |
| `RecurringService(runner, writer, stores, templateCheck, ids)` | `create(draft, today)`, `edit(id, edit)`, `delete(id)`, `restore(id)`, `get(id)`. |

**Rule rules (plan ED11, ED12).**

- Names are required, trimmed, at most 100 characters, and **not unique**. The amount is positive and within
  the ledger's maximum.
- The first date of a **new** rule may be at most `MAX_PAST_START_DAYS` (366) days before today; an edit
  never re-checks it. Kind, type, frequency, "every" and start date are fixed after creation (plan §12 Q1);
  an edit changes only the rest, and one that changes nothing writes nothing.
- A subscription that is not an expense is `KindMismatch`. A transfer with no destination is
  `NotFound("account")`, with the same account `SameAccount`, with a category `TransferCannotBeItemised`; a
  destination on a non-transfer is `InvalidRange`. There is no per-rule tag limit.
- **References are checked where they change (ED11).** A new account, destination, category or tag must be
  live and unarchived; one the rule already had may be stale, so an edit never makes the user fix a field
  they did not touch. A kept category is still read for its kind.
- Edit is allowed on a paused or cancelled rule. Delete is a tombstone and restore undoes it (both audited
  and idempotent); restore does not check the references, and a rule's occurrences are never touched.

## Data it owns

The rules and their occurrences (the Room tables, schema v8, arrive in E3). Every write goes through
`AuditedWriter`, so each create, edit, delete and restore is audited under the types `recurring_rule` and
`recurring_occurrence`. A CREATE entry omits null fields; `tag_ids` is the ids sorted by text and joined with
`,` (null when there are none), so the same set always audits the same way. Enums are audited by name, dates
as ISO text and the amount in paise.

The in-memory fakes (`InMemoryRecurringRuleRepository`, `InMemoryOccurrenceRepository`) are under
`src/test/.../fakes/` and stay in this module's tests until slice F moves them to `testFixtures`.
`InMemoryOccurrenceRepository` mirrors the table's UNIQUE `(rule, due date)`: it throws
`IllegalStateException` on a duplicate, on update too (exempting the row's own id).

## Configuration

Static values are typed constants in `RecurringLimits` (CLAUDE.md §3.5), not environment settings: they are
not secrets and do not vary per install. Per-rule choices (mode, status, schedule) are database data,
audited when they change, in later steps.

| Constant | Value | Meaning |
|----------|-------|---------|
| `MAX_EVERY` | 99 | Largest "every N" of a schedule |
| `MAX_COUNT` | 1,200 | Most dates a schedule may be limited to |
| `MAX_PAST_START_DAYS` | 366 | How far back a new rule's first date may be (used from E2b) |
| `LOOKAHEAD_DAYS` | 7 | How many days ahead upcoming dates and the Home reminder look (used from E4) |
| `HOME_ROWS` | 3 | Upcoming rows on Home (used from E4) |
| `DETAIL_DATES` | 24 | Dates a rule's detail lists under "Upcoming" (used from E4) |

The year limits (1 to 9999) are the range `BudgetSchedule` and `TransactionFilter` use.

## Dependencies

- `api(project(":core:ledger"))`: `AnchoredDates`, `LedgerError`, and (from E2) ids, `AuditedWriter` and
  the repositories the services read. `:core:money` comes with it. Not `:core:budget`.
- Tests: `testFixtures(project(":core:ledger"))` (`LedgerTestKit`, the in-memory store, the audit matchers),
  plus Kotest (runner, assertions, property) from the `pft.kotlin-core` plugin.

## How to run & test

```bash
./gradlew :core:recurring:check    # tests, ktlint, detekt and the 90% JaCoCo line-coverage floor
```

Tests are Kotest `FunSpec`s under `src/test/kotlin/dev/imagh/pft/recurring/`. The rule side (E2b) has
`RecurringRuleTest` and `OccurrenceTest` (construction and audit fields), `RecurringRuleDraftTest` and
`RecurringRuleEditTest` (the pure checks), `RecurringTemplateCheckTest`, and `RecurringServiceCreateTest`,
`RecurringServiceEditTest` and `RecurringServiceLifecycleTest` against the real `AuditedWriter` and the
in-memory ledger store (outcomes and audit entries, never mock calls). The schedule side: `RecurrenceScheduleTest`
checks each `validated()` rule at both edges of its bound. `OccurrenceEngineTest` has the example sequences
(daily, weekly from a Wednesday, monthly from 31 Jan, monthly every 2, yearly from 29 Feb 2028), the end
date, the count, ranges, year 9999 and agreement between `isDueDate`, `firstOnOrAfter` and `dueDates`.
`OccurrenceEnginePropertiesTest` runs `checkAll` over generated schedules (starts in years 1900 to 2200
including month ends and 29 Feb, every 1 to 99, an end date, a count or neither): dates strictly increase,
are in range and each is due; the dates equal the JDK's `start.plusMonths(k·every)` and the like (an
independent oracle that is never chained); a range split at any day loses and doubles nothing; and a range
equals the run from the start, filtered.
