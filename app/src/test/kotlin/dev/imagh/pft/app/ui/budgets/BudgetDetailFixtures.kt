package dev.imagh.pft.app.ui.budgets

import dev.imagh.pft.app.ui.transactions.DayEntries
import dev.imagh.pft.app.ui.transactions.EntryFixtures
import dev.imagh.pft.app.ui.transactions.EntryFixtures.line
import dev.imagh.pft.app.ui.transactions.EntryFixtures.txn
import dev.imagh.pft.budget.BudgetEntry
import dev.imagh.pft.budget.BudgetSummary
import dev.imagh.pft.budget.PeriodProgress
import dev.imagh.pft.ledger.query.LedgerEntry
import dev.imagh.pft.money.Paise
import java.time.LocalDate

/** Hand-built detail state for the screen and golden tests: fake data only, no repositories. */
internal object BudgetDetailFixtures {
    /** An expense of [wholeRupees] of which [countedRupees] count (all of it unless told otherwise). */
    fun entry(
        id: String,
        wholeRupees: Long,
        countedRupees: Long = wholeRupees,
        title: String = "Big Basket",
    ): BudgetEntry =
        BudgetEntry(
            LedgerEntry.Single(
                txn(id = id, amount = wholeRupees * 100, title = title),
                listOf(line(txn = id, amount = wholeRupees * 100)),
            ),
            Paise(countedRupees * 100),
        )

    /** The detail of [summary]: its figures, [entries] grouped on 10 Nov, the stepper's ends and the rest as given. */
    fun state(
        summary: BudgetSummary,
        canPrevious: Boolean = false,
        canNext: Boolean = false,
        entries: List<BudgetEntry> = emptyList(),
        past: List<PeriodProgress> = emptyList(),
        covers: List<ScopeName> = emptyList(),
        pinned: Boolean = false,
        homeFull: Boolean = false,
    ) = BudgetDetailUiState(
        loaded = true,
        detail = BudgetFixtures.detail(summary, canPrevious, canNext, entries),
        today = BudgetFixtures.today,
        past = past,
        days =
            entries
                .groupBy {
                    it.entry.transaction.occurredAt
                        .toString()
                        .take(DATE_TEXT_LENGTH)
                }.map { (day, ofDay) -> DayEntries(LocalDate.parse(day), ofDay.map { it.entry }, Paise.ZERO) },
        counted = entries.associate { it.entry.transaction.meta.id to it.counted },
        names = EntryFixtures.names,
        covers = covers,
        pinned = pinned,
        homeFull = homeFull,
    )

    /** "2026-11-10": the length of an ISO date, to group instants by their day in the fixtures' UTC. */
    private const val DATE_TEXT_LENGTH = 10
}
