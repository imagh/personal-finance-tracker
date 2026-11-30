package dev.imagh.pft.app.ui.transactions

import android.os.Bundle
import dev.imagh.pft.ledger.query.TransactionSort

private const val KEY_SORT_KEY = "key"
private const val KEY_SORT_DESCENDING = "descending"

/**
 * This sort as a [Bundle] for the Transactions tab's `SavedStateHandle` (slice C C5d, D7): the key by its **name**,
 * never by its position, and the direction as a boolean.
 */
internal fun TransactionSort.toBundle(): Bundle =
    Bundle().apply {
        putString(KEY_SORT_KEY, key.name)
        putBoolean(KEY_SORT_DESCENDING, descending)
    }

/**
 * The sort in [saved], read as untrusted (a restored bundle is input): a key that is missing, of the wrong kind or
 * not one of [TransactionSort.Key]'s names gives [TransactionSort.DEFAULT] whole (not a half-trusted direction), and
 * a direction that is missing or of the wrong kind is descending. The key name is looked up, never `valueOf`-ed.
 */
internal fun sortOf(saved: Bundle?): TransactionSort {
    val name = saved?.get(KEY_SORT_KEY) as? String
    val key = TransactionSort.Key.entries.firstOrNull { it.name == name }
    return if (saved == null || key == null) {
        TransactionSort.DEFAULT
    } else {
        TransactionSort(key, descending = saved.get(KEY_SORT_DESCENDING) as? Boolean ?: true)
    }
}

/**
 * True when the list under this sort is grouped by day: only the **payment date** (`OCCURRED`) is. Date added and Date
 * updated are different instants from the day a row is filed under, so grouping by payment day would scramble their
 * order; amount and title have no day at all. Every other key is a flat list.
 */
internal val TransactionSort.groupsByDay: Boolean
    get() = key == TransactionSort.Key.OCCURRED
