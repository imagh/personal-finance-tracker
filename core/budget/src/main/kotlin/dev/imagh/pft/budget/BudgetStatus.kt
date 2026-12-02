package dev.imagh.pft.budget

/**
 * Where a budget stands in a period (plan BD7). Decided by comparing paise, never a rounded percentage:
 * the amounts [BudgetProgress.spent], [BudgetProgress.thresholdAmount] and the limit.
 */
enum class BudgetStatus {
    /** Spent is below the alert threshold amount. */
    UNDER,

    /** Spent has reached the alert threshold amount and is still within the limit (the limit itself is within). */
    AT_THRESHOLD,

    /** Spent is more than the limit, by at least one paisa. */
    OVER,
}
