# `:core:recurring` — recurring transactions and subscriptions

## Purpose

The recurring-rule logic of the household ledger (PRD R-1 to R-5): when a rule falls due, and, in later
steps of slice E, the rule model, its catch-up and its confirm and skip actions. Pure Kotlin/JVM, no Android
imports, no zone, no third-party runtime dependency (only `:core:ledger` and, through it, `:core:money`).

**Built so far (step E1b):** the schedule and the occurrence engine in `schedule/`, and `RecurringLimits`.
The rule and occurrence models, the services and the screens arrive in E2a to E4f (plan
`docs/plans/2026-12-07-m1a-slice-e-recurring.md`).

## Responsibilities & boundaries

- **Owns:** `Frequency`, `RecurrenceSchedule` and `OccurrenceEngine` (the dates a schedule falls due on, as
  calendar dates), and `RecurringLimits` (the static bounds).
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

## Data it owns

Nothing yet. The rule and occurrence tables (schema v8) arrive in E2b and E3; this step has no state, no
persistence and no audit.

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

Tests are Kotest `FunSpec`s under `src/test/kotlin/dev/imagh/pft/recurring/`. `RecurrenceScheduleTest`
checks each `validated()` rule at both edges of its bound. `OccurrenceEngineTest` has the example sequences
(daily, weekly from a Wednesday, monthly from 31 Jan, monthly every 2, yearly from 29 Feb 2028), the end
date, the count, ranges, year 9999 and agreement between `isDueDate`, `firstOnOrAfter` and `dueDates`.
`OccurrenceEnginePropertiesTest` runs `checkAll` over generated schedules (starts in years 1900 to 2200
including month ends and 29 Feb, every 1 to 99, an end date, a count or neither): dates strictly increase,
are in range and each is due; the dates equal the JDK's `start.plusMonths(k·every)` and the like (an
independent oracle that is never chained); a range split at any day loses and doubles nothing; and a range
equals the run from the start, filtered.
