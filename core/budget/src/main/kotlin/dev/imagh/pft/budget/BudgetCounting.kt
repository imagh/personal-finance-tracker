package dev.imagh.pft.budget

/** How a budget decides what it counts (plan BD15); chosen at creation and fixed after it. */
enum class CountingMode {
    /** By scope: overall, or chosen categories and tags. */
    AUTO,

    /** By assignment: only the transactions the owner added to the budget. */
    MANUAL,
}

/**
 * What a budget counts, as a type the compiler can check: an AUTO budget has a [BudgetScope], a MANUAL
 * one has none, so a MANUAL budget with a scope cannot be built (plan BD5, BD15).
 */
sealed interface BudgetCounting {
    /** The stored mode. */
    val mode: CountingMode

    /** The scope of an AUTO budget, or null for MANUAL. */
    val scope: BudgetScope?

    /** Counts spending by [scope]; the default scope is overall. */
    data class Auto(
        override val scope: BudgetScope = BudgetScope(),
    ) : BudgetCounting {
        override val mode: CountingMode get() = CountingMode.AUTO
    }

    /** Counts only the transactions assigned to the budget; it has no scope. */
    data object Manual : BudgetCounting {
        override val mode: CountingMode get() = CountingMode.MANUAL
        override val scope: BudgetScope? get() = null
    }
}
