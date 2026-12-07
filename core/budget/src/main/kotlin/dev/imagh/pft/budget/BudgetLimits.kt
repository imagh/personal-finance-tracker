package dev.imagh.pft.budget

/**
 * The budget module's static limits and defaults (CLAUDE.md §3.5: static values are typed constants).
 * The per-budget alert threshold itself is user data (a column, audited when it changes); only its
 * default and its bounds are here.
 */
object BudgetLimits {
    /** Most categories and tags together in one budget's scope (plan BD5). */
    const val MAX_SCOPE_ITEMS = 50

    /** The alert threshold a new budget starts with: 80%, in basis points (plan BD7). */
    const val DEFAULT_ALERT_THRESHOLD_BPS = 8_000

    /** Smallest alert threshold: 0.01%, so a threshold is never zero. */
    const val MIN_ALERT_THRESHOLD_BPS = 1

    /** Largest alert threshold: 100%. */
    const val MAX_ALERT_THRESHOLD_BPS = 10_000

    /** How many past periods a budget's detail lists under "Past periods" (plan BD11). */
    const val HISTORY_PERIODS = 6

    /** The most a "used" percentage ever reads: 1,000%, in basis points. A display cap (plan BD7). */
    const val MAX_USED_BPS = 100_000
}
