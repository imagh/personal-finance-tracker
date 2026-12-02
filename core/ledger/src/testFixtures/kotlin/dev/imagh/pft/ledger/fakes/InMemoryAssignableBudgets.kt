package dev.imagh.pft.ledger.fakes

import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.transaction.AssignableBudgets
import dev.imagh.pft.ledger.validation.LedgerError

/**
 * The in-memory [AssignableBudgets]: a table of budget id to [State], filled by the test, so
 * `:core:ledger` tests can exercise the assignment rules without `:core:budget` (plan BD14). An id the
 * test never declared is unknown. It checks the ids **in the order given**, like the real check, so a test
 * can tell which refusal is reported first.
 */
class InMemoryAssignableBudgets : AssignableBudgets {
    /** What the budget behind an id is, as far as the port can tell. */
    enum class State {
        /** A live, unarchived MANUAL budget: it can be assigned. */
        ASSIGNABLE,

        /** Archived: it cannot be newly assigned. */
        ARCHIVED,

        /** Deleted: it cannot be newly assigned. */
        DELETED,

        /** A live AUTO budget: it counts by scope, so it never takes assignments. */
        AUTO,
    }

    private val states = mutableMapOf<BudgetId, State>()

    /** Declares budget [id] to be in [state] (replacing any earlier state). */
    fun declare(
        id: BudgetId,
        state: State = State.ASSIGNABLE,
    ) {
        states[id] = state
    }

    override suspend fun requireAssignable(ids: List<BudgetId>) {
        for (id in ids) {
            when (states[id]) {
                State.ASSIGNABLE -> Unit
                State.ARCHIVED -> throw LedgerError.Archived("budget")
                State.DELETED -> throw LedgerError.Deleted("budget")
                State.AUTO -> throw LedgerError.NotAssignable()
                null -> throw LedgerError.NotFound("budget")
            }
        }
    }
}
