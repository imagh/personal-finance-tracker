package dev.imagh.pft.budget

/**
 * The two stores a [BudgetService] writes, handed over together so the service stays within detekt's constructor
 * limit (six) once it also holds the settings service for Home's pin list (plan BD4, §12 Q12). A plain holder:
 * no behaviour.
 *
 * @property budgets the budget store.
 * @property revisions the limit-revision store.
 */
class BudgetStores(
    val budgets: BudgetRepository,
    val revisions: BudgetRevisionRepository,
)
