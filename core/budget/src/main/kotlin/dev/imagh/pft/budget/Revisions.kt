package dev.imagh.pft.budget

import dev.imagh.pft.money.Paise
import java.time.LocalDate

/** The pure rules over a budget's limit revisions (plan BD6). */
object Revisions {
    /**
     * The limit that applies to a period starting on [periodStart]: that of the live revision with the
     * greatest `effectiveFrom` on or before it. Independent of the order of [revisions].
     *
     * @throws IllegalStateException if no live revision applies: stored data is inconsistent, so the
     *   call fails closed (the message carries no content).
     */
    fun limitFor(
        revisions: List<BudgetRevision>,
        periodStart: LocalDate,
    ): Paise {
        val applying =
            revisions
                .filter { !it.meta.isDeleted && it.effectiveFrom <= periodStart }
                .maxByOrNull { it.effectiveFrom }
        return checkNotNull(applying) { "A budget has no limit revision for the period" }.limitAmount
    }
}
