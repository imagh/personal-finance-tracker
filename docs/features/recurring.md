# Recurring

Status: **Partly built (plan slice E, step E4b):** the Recurring screen, the "Needs you" list and the confirm sheet.
Creating and editing a rule, a rule's detail and history, pause/resume/cancel from the app and Home's Upcoming
arrive in later steps (E4c to E4f), and this page grows with them. PRD: R-1 to R-5. Plan:
[2026-12-07-m1a-slice-e-recurring.md](../plans/2026-12-07-m1a-slice-e-recurring.md); the look is in
[2026-12-07-m1a-slice-e-recurring-mockups.html](../plans/2026-12-07-m1a-slice-e-recurring-mockups.html).

A recurring rule is a payment that repeats (rent, a subscription, a salary). Each time a date comes due, the rule
either adds the transaction by itself or waits for you to confirm it. This page describes what you can do with
them today.

## Opening the screen

**More**, then **Recurring** ("Rules and subscriptions"). It is a pushed screen with a Back button; the tab bar is
hidden. The subtitle reads "3 active" (the number of active rules). With no rules the screen says "No recurring
rules yet". The **Add rule** button is on the screen; the form behind it arrives in a later step.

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
