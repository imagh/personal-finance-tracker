# `:core:budget` — budgets

## Purpose

The budget logic of the household ledger: what a budget's periods are, and (in later slice D steps)
the budget model, its lifecycle, spending counts, progress and pace. Pure Kotlin/JVM, no Android
imports, no zone, no third-party runtime dependency (only `:core:ledger` and, through it,
`:core:money`).

**Built so far (step D1):** the period maths in `period/`. The budget model and services (D2b), the
spending read (D2a), counting and progress (D2c) and the `scope/` package follow in later steps of
slice D; this README grows with each.

## Responsibilities & boundaries

- **Owns:** `PeriodType`, `BudgetSchedule`, `BudgetPeriod` and `PeriodCalculator`: where a budget's
  periods start and end, as calendar dates.
- **Does not own:** persistence (Room implements the repository interfaces in `app`, from step D3),
  the conversion of a period to epoch milliseconds (a time-zone matter: `:core:ledger` gets
  `TimeWindow.ofDates` in D2a), UI, logging, money (`:core:money`), ids, audit and `LedgerError`
  (`:core:ledger`).
- **Layering:** `money <- ledger <- budget`. `app` depends on this module; this module never depends
  on `app`, and `:core:ledger` never depends on it.
- **Untrusted input:** `BudgetSchedule` is the boundary for the dates a user picks. It refuses a
  missing or stray end date, an end before the start, and any year outside 1 to 9999, with
  `LedgerError.InvalidRange` (a fixed message; no date appears in an error).

## Public interface

Package `dev.imagh.pft.budget.period`. All pure functions over `java.time.LocalDate`.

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

None yet. Step D2b adds the budget model and its revisions, and D3 their Room schema (v7).

## Configuration

None yet. The period rules are fixed by design. The year limits (1 to 9999) are the same range
`TransactionFilter` uses and are not configurable.

## Dependencies

- `api(project(":core:ledger"))`: `LedgerError` today; budget ids, audit and validation in later steps.
  `:core:money` comes with it.
- Tests: `testFixtures(project(":core:ledger"))` (in-memory fakes, used from D2b), plus Kotest
  (runner, assertions, property) from the `pft.kotlin-core` plugin.

## How to run & test

```bash
./gradlew :core:budget:check    # tests, ktlint, detekt and the 90% JaCoCo line-coverage floor
```

Tests are Kotest `FunSpec`s under `src/test/kotlin/dev/imagh/pft/budget/period/`. The calendar
rules have example tests (the 31st, the leap year, year 9999) and property tests (`checkAll` over
anchors in years 1900 to 2200, including generated 29 Feb and 28th to 31st anchors): every date from
the anchor on is in exactly one period, `next` and `previous` undo each other, and a YEARLY start
keeps the anchor's month and day.
