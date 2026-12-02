# Budgets

Status: **The Budgets tab and its list are built** (plan slice D, step D4b), with every budget read from the stored
transactions. Creating and editing a budget (D4c), a budget's detail with its past periods (D4d), its history (D4e),
Home's budget cards (D4f), assigning transactions to a budget from the transaction form (D4g) and Home's Budgets
quick action (D4h) arrive in the later steps of the slice; this page grows with each. PRD: M1a §4 (budgets), B-3
(unverified spending), B-4 (limit history). Plan:
[2026-11-30-m1a-slice-d-budgets.md](../plans/2026-11-30-m1a-slice-d-budgets.md); the owner-approved look is
[2026-12-02-budgets-cobalt-mockup.html](../plans/2026-12-02-budgets-cobalt-mockup.html).

This page describes what a budget is, how the list reads, and archiving and deleting. Until the form (D4c) lands, a
budget can only come from the services; the screen has no add button and a row does not open anything yet, because
a control that does nothing is never drawn.

## What a budget is

A budget is a **spending limit over a period**, with an **alert level**: the share of the limit at which you are warned.

- **Five kinds of period.** Every week, every month, every year (from a start date you pick, so a 1 April start
  gives Indian financial years), a **fixed range** of dates, or **no end** (one open-ended period from the start
  date, for a trip or a goal that never resets).
- **Two ways to count.** **By category** (automatic): the budget adds up the expenses in the categories and tags it
  covers, or all spending when it covers none. **I'll add them** (manual): the budget adds up only the expenses you
  assigned to it. The choice is made when the budget is created and cannot change.
- **A limit** that is kept with its history: a past period keeps the limit it had.
- **Only expenses count.** Income and transfers never do. A transaction that is deleted drops out; restoring it
  brings it back.
- **Every create, edit, archive, delete and undo is recorded** in the audit trail with who did it and from which
  phone.

## The Budgets tab

Open it from the fifth tab of the bar, **Budgets** (the bar now reads Home, Transactions, Budgets, Accounts, More).
It is a list like Accounts: the title sits mid-header, the first row starts about 38% of the way down the screen and
the header collapses to a bar when you scroll.

- **Rows are in one grouped card**, **overall budgets first** (the ones that count all spending), then by name
  ignoring capital letters.
- **Each row shows**, left to right: a round badge (the category's own icon for a budget over exactly one category,
  a ring symbol for every other budget), the **name**, and at the end **how much was spent** in the period, coloured
  by status (green under the alert level, amber from the alert level up to the limit, red over it). Under the name is
  one line of words, and under that a **meter**.
- **The line of words** reads "of ₹8,000.00 · ₹1,500.00 left · 9 days left". An over budget says "over by
  ₹1,200.00" where it said what is left. A budget with **no end** says "no end" in place of the days, a fixed range
  that has finished says "ended 31 Oct", and a budget whose first period has not started says "starts on 1 Jan" and
  nothing else. The days left count today, so the last day says "1 day left".
- **The meter** fills with what has been spent, up to the limit; a thin **tick** marks the alert level. Spending
  that is not yet verified is drawn as a **hatched** stretch after the solid fill, and the words **"₹3,600.00
  unverified"** appear under the meter, only when there is some.
- **Status is never colour alone.** A budget at or past its alert level (and within its limit) carries an
  **"Alert reached"** pill beside its name (under it when they do not both fit on one line); a budget past its limit carries an **"Over"** pill; a budget below its
  alert level has no pill.
- **TalkBack** reads the row's words, the amount spent ("Budget near its limit, ₹6,500.00") and the meter's own
  summary ("81% used, alert at 80%") once each. The unverified amount is read from its visible words, not twice.
- **Which period?** The period that contains today (or the first one, for a budget that has not started or a range
  that has finished). Figures are read again each time you open the tab or come back to it.
- **No budgets yet?** The screen says "No budgets yet" (never before the first read has finished).

### Archive and delete

Each row has a three-dots button ("Actions for Groceries" for TalkBack) that opens a menu.

- **Archive** (on an active budget) moves it to the **Archived (n)** section under the list, collapsed until you tap
  it. Archived budgets keep their name, their history and their figures, so a finished budget is not lost.
- **Unarchive** (on an archived budget) moves it back.
- **Delete** is offered **only on an archived budget**, so a budget is never deleted by one slip from the main list.
  It shows **"Budget deleted"** with **Undo** for a few seconds; Undo brings the budget back (to the Archived
  section, as it was), and letting the message time out, or leaving the screen, makes the delete stand. The delete
  is recorded in the audit trail and can be restored later.
- If an action fails unexpectedly, a fixed "Couldn't ... Try again." message appears and nothing changes; the failure
  is logged as a kind and an action only, never a name or an amount.

## Behaviours worth knowing

- **Overspend is a plain amount.** The figure at the end of an over budget is what you spent (₹4,200.00 of
  ₹3,000.00), never a negative number; the "over by" words and the red tone say it is over.
- **A budget with no limit on record** (inconsistent stored data) stops the list from drawing rather than showing a
  made-up figure.
- **Where the arithmetic lives.** Counting, the alert level, the days and the percentages are decided in the budget
  module (`core/budget`); the screen only maps its answer to words and colours.
