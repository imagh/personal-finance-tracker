package dev.imagh.pft.budget

/**
 * A revision store that fails on one chosen write, to prove a budget write is all or nothing: the failure
 * is the **second** write of the call, after the budget row was really written. It fails at the store
 * boundary (what Room would do on a constraint failure), not through a mock assertion.
 */
internal class FailingRevisions(
    private val real: BudgetRevisionRepository,
    private val failOnInsert: Int = Int.MAX_VALUE,
    private val failOnUpdate: Int = Int.MAX_VALUE,
) : BudgetRevisionRepository by real {
    private var inserts = 0
    private var updates = 0

    /** Fails the [failOnInsert]th insert (1-based); the earlier ones are really written. */
    override suspend fun insert(entity: BudgetRevision) {
        inserts++
        check(inserts != failOnInsert) { "store failure" }
        real.insert(entity)
    }

    /** Fails the [failOnUpdate]th update (1-based); the earlier ones are really written. */
    override suspend fun update(entity: BudgetRevision) {
        updates++
        check(updates != failOnUpdate) { "store failure" }
        real.update(entity)
    }
}
