package dev.imagh.pft.app.ui.transactions

import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.ledger.query.TransactionFilter
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.validation.LedgerLimits
import dev.imagh.pft.money.Paise

/** Paise in one rupee: the sheet works in whole rupees and core in paise. */
internal const val PAISE_PER_RUPEE = 100L

/** The most rupees a filter bound may be: [Paise.MAX_AMOUNT] in rupees, so turning it into paise cannot overflow. */
internal val MAX_FILTER_RUPEES: Long = Paise.MAX_AMOUNT.value / PAISE_PER_RUPEE

/**
 * What the filters sheet has chosen (slice C C5c, D5, D7): the sheet's draft, the Transactions tab's active filter
 * and what is kept in saved state, all one value. Pure; nothing here reads a database or draws.
 *
 * - **Categories** are top-level ones only (a parent stands for its children inside core). Empty means "All".
 * - **Amount** is a range in **whole rupees**, so a slider's float position never becomes money: the sheet turns its
 *   position into rupees ([withAmountRange]) and [toFilter] turns rupees into [Paise]. A null end is no bound.
 * - **Text** is what was typed, kept as typed except for the cut to core's length
 *   ([LedgerLimits.MAX_SEARCH_TEXT_LENGTH]). Blank is no text. Text with no word in it (punctuation) is **kept**, and
 *   core then finds nothing, because a non-null text with no word must match nothing and never everything.
 *
 * @property categoryIds the chosen top-level categories.
 * @property amountMinRupees the least amount in rupees, or null for none.
 * @property amountMaxRupees the greatest amount in rupees, or null for none.
 * @property types the chosen transaction types.
 * @property accountIds the chosen accounts.
 * @property people who recorded the transaction; empty for everyone.
 * @property title words the title must have; blank for none.
 * @property notes words the description or an item's note must have; blank for none.
 */
internal data class FilterState(
    val categoryIds: Set<CategoryId> = emptySet(),
    val amountMinRupees: Long? = null,
    val amountMaxRupees: Long? = null,
    val types: Set<TransactionType> = emptySet(),
    val accountIds: Set<AccountId> = emptySet(),
    val people: Set<UserId> = emptySet(),
    val title: String = "",
    val notes: String = "",
) {
    /** True if any filter is set, so the chips row shows and the list is narrowed. */
    val isActive: Boolean get() = keys().isNotEmpty()

    /**
     * This state made safe for core: each rupee bound kept inside 0 to [MAX_FILTER_RUPEES], the two ends put the
     * right way round, and the text cut to core's length. Everything that reaches core, a stored value included,
     * goes through it, so a bad value is repaired and never refused.
     */
    fun normalised(): FilterState {
        val low = amountMinRupees?.coerceIn(0, MAX_FILTER_RUPEES)
        val high = amountMaxRupees?.coerceIn(0, MAX_FILTER_RUPEES)
        val ordered = low != null && high != null && low > high
        return copy(
            amountMinRupees = if (ordered) high else low,
            amountMaxRupees = if (ordered) low else high,
            title = title.take(LedgerLimits.MAX_SEARCH_TEXT_LENGTH),
            notes = notes.take(LedgerLimits.MAX_SEARCH_TEXT_LENGTH),
        )
    }

    /**
     * The filter core reads. Blank text becomes null (no text); the amounts are whole rupees times 100 in paise.
     * Never throws: the state is [normalised] first.
     */
    fun toFilter(): TransactionFilter {
        val safe = normalised()
        return TransactionFilter(
            categoryIds = safe.categoryIds,
            amountMin = safe.amountMinRupees?.let { Paise(it * PAISE_PER_RUPEE) },
            amountMax = safe.amountMaxRupees?.let { Paise(it * PAISE_PER_RUPEE) },
            types = safe.types,
            accountIds = safe.accountIds,
            createdBy = safe.people,
            titleText = safe.title.takeUnless { it.isBlank() },
            noteText = safe.notes.takeUnless { it.isBlank() },
        )
    }

    /**
     * The amount range [low] to [high] in whole rupees on a slider that runs from 0 to [ceiling] rupees. The ends
     * are put the right way round. An end at the slider's stop (0, or [ceiling]) is **no bound**, so the whole
     * slider is no amount filter and a month with a larger amount is not cut off.
     */
    fun withAmountRange(
        low: Long,
        high: Long,
        ceiling: Long,
    ): FilterState {
        val start = minOf(low, high).coerceIn(0, MAX_FILTER_RUPEES)
        val end = maxOf(low, high).coerceIn(0, MAX_FILTER_RUPEES)
        return copy(
            amountMinRupees = start.takeIf { it > 0 },
            amountMaxRupees = end.takeIf { it < ceiling },
        )
    }

    /** The title words [text], cut to core's length. */
    fun withTitle(text: String): FilterState = copy(title = text.take(LedgerLimits.MAX_SEARCH_TEXT_LENGTH))

    /** The note words [text], cut to core's length. */
    fun withNotes(text: String): FilterState = copy(notes = text.take(LedgerLimits.MAX_SEARCH_TEXT_LENGTH))

    /** Every filter off: what the sheet's Clear and the chips row's all-clear X give. */
    fun cleared(): FilterState = FilterState()

    /** This state without the filter [key]: the other filters, and the other chips of the same group, stay. */
    fun without(key: FilterKey): FilterState =
        when (key) {
            is FilterKey.Category -> copy(categoryIds = categoryIds - key.id)
            FilterKey.Amount -> copy(amountMinRupees = null, amountMaxRupees = null)
            is FilterKey.Type -> copy(types = types - key.type)
            is FilterKey.Account -> copy(accountIds = accountIds - key.id)
            is FilterKey.Person -> copy(people = people - key.id)
            FilterKey.Title -> copy(title = "")
            FilterKey.Notes -> copy(notes = "")
        }

    /**
     * This state without the categories, accounts and people that are not in the given sets (deleted since the filter
     * was chosen), so a filter never stays on for something nobody can see or remove. Types and text are kept.
     */
    fun keeping(
        categories: Set<CategoryId>,
        accounts: Set<AccountId>,
        users: Set<UserId>,
    ): FilterState =
        copy(
            categoryIds = categoryIds.filterTo(mutableSetOf()) { it in categories },
            accountIds = accountIds.filterTo(mutableSetOf()) { it in accounts },
            people = people.filterTo(mutableSetOf()) { it in users },
        )

    /** One key for each active filter, in no particular order (`chips` orders them). */
    fun keys(): List<FilterKey> =
        categoryIds.map { FilterKey.Category(it) } +
            listOfNotNull(FilterKey.Amount.takeIf { amountMinRupees != null || amountMaxRupees != null }) +
            types.map { FilterKey.Type(it) } +
            accountIds.map { FilterKey.Account(it) } +
            people.map { FilterKey.Person(it) } +
            listOfNotNull(
                FilterKey.Title.takeUnless { title.isBlank() },
                FilterKey.Notes.takeUnless { notes.isBlank() },
            )
}

/** [item] added if it is not in this set, removed if it is (a checkbox tap). */
internal fun <T> Set<T>.toggled(item: T): Set<T> = if (item in this) this - item else this + item
