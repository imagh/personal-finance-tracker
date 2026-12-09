# Recurring

Status: **Partly built (plan slice E, step E4c):** the Recurring screen, the "Needs you" list, the confirm sheet and
the create and edit form. A rule's detail and history, pause/resume/cancel from the app and Home's Upcoming
arrive in later steps (E4d to E4f), and this page grows with them. PRD: R-1 to R-5. Plan:
[2026-12-07-m1a-slice-e-recurring.md](../plans/2026-12-07-m1a-slice-e-recurring.md); the look is in
[2026-12-07-m1a-slice-e-recurring-mockups.html](../plans/2026-12-07-m1a-slice-e-recurring-mockups.html).

A recurring rule is a payment that repeats (rent, a subscription, a salary). Each time a date comes due, the rule
either adds the transaction by itself or waits for you to confirm it. This page describes what you can do with
them today.

## Opening the screen

**More**, then **Recurring** ("Rules and subscriptions"). It is a pushed screen with a Back button; the tab bar is
hidden. The subtitle reads "3 active" (the number of active rules). With no rules the screen says "No recurring
rules yet". The **Add rule** button opens the form (see below).

## What the screen shows

- **Needs you.** Dates waiting for you: rules that ask first, and dates the app could not add by itself. Each row
  has the rule's name, "Due 1 Dec" and its amount, and a chip: **Overdue** (a date before today) or **Today**.
  A rule with several waiting dates has one row per date.
- **Active.** Every active rule, with "Every month · next 1 Jan · adds automatically" (or "asks you"), a
  **Subscription** badge for a subscription, and its amount. A rule with no date left reads "Every month · no more
  dates". A rule with a date waiting is in both lists.
- **Paused and cancelled (n).** Collapsed; tap to open. Rows read "Paused since 3 Nov" or "Cancelled".

The amount is shown without a sign decision of its own: an expense reads like an expense row elsewhere, an income
like an income, a transfer with no sign.

## Confirming a date

Tap a row under **Needs you** to open a sheet with the rule's name, the due date, and the **Amount** and **Date**
filled in from the rule. Change either (the date may be any day from 1900 to 2100), then:

- **Confirm** adds the transaction as **Verified** with the source **Recurring** and removes the row. An amount you
  type is checked like anywhere else.
- **Skip** records the date as skipped: no transaction, and the row goes away for good.

Both buttons are disabled while the app is working, so a double tap adds one transaction. If it fails, a fixed
"Couldn't add it. Try again." (or "Couldn't skip it. Try again.") appears inside the sheet and what you typed is kept.
If the date was already handled meanwhile (for example from another place), the sheet closes and the list refreshes.

## Adding and editing a rule

**Add rule** opens a form; **Edit rule** on a blocked date's sheet opens the same form for that rule.

- **Kind.** Repeating or Subscription. A subscription is always an expense and its name field reads "Provider".
- **Type.** Expense, Income or Transfer (not shown for a subscription). A transfer has "From account" and "To
  account" and no category.
- **Name, Amount, Account, Category, Tags** as in the transaction form.
- **Every** (1 to 99) and a unit (days, weeks, months, years), and **First due on**.
- **Ends.** Never, On a date, or After a number of times (1 to 1200).
- **When due.** **Ask me first** (the default: each date waits under Needs you) or **Add automatically**.

A line under the form previews the schedule: "Next: 1 Jan", and, when the first date is today or earlier, "3 past
dates will be added now" or "will wait for you". **Saving a new rule checks for dates already due once**, so they
appear straight away (under Needs you, or as transactions). A transaction a rule adds by itself is **unverified**
(you can verify it later) and counts in budgets that include automatic transactions. If that check fails, the rule
is still saved and the check is retried when the app next comes to the foreground.

**Editing** keeps Kind, Type, Every, the unit and First due as plain read-only facts: they are fixed when the rule
is created, so to change them, cancel the rule and add another. Name, Amount, Account, To account, Category, Tags,
Ends and When due can be changed; the change is saved as one audited edit.

"Every" and the count accept digits only; anything else is refused with a message on the field. A save that fails
shows a fixed "Couldn't save. Try again." and keeps what you typed; it never repeats a name or an amount.

## "Couldn't add automatically"

A rule that adds by itself cannot do it when something it uses is unusable: the account or destination account is
archived or deleted, or its category or a tag is gone. The date then waits under **Needs you** with "Couldn't add
automatically". Its sheet says why ("the account is archived") without naming anything, and offers **Edit rule**
instead of Confirm, so a date is never added to the wrong place. Fix the rule, and the date can be confirmed.

## Staying current

Due dates are generated when the app comes to the foreground. If that happens while the screen is open, the
screen refreshes by itself; it also refreshes whenever you come back to it.

## For TalkBack

Each row reads its name, its due state and its amount once; a chip is text, not colour alone. Every button is at
least 48dp tall.

## Privacy

Names, amounts and dates are never logged. A failure is logged as an action and a result only.
