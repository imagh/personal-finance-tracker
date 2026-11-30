package dev.imagh.pft.app.ui.transactions

import android.os.Bundle
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.ledger.transaction.TransactionType

private const val KEY_CATEGORIES = "categories"
private const val KEY_TYPES = "types"
private const val KEY_ACCOUNTS = "accounts"
private const val KEY_PEOPLE = "people"
private const val KEY_MIN = "min"
private const val KEY_MAX = "max"
private const val KEY_TITLE = "title"
private const val KEY_NOTES = "notes"

/**
 * This filter as a [Bundle] for the Transactions tab's `SavedStateHandle` (slice C C5c, D7): ids and type names as
 * text, the range as whole rupees, the text as typed. Types are kept by name, never by position.
 */
internal fun FilterState.toBundle(): Bundle =
    Bundle().apply {
        putStringArrayList(KEY_CATEGORIES, ArrayList(categoryIds.map { it.value }))
        putStringArrayList(KEY_TYPES, ArrayList(types.map { it.name }))
        putStringArrayList(KEY_ACCOUNTS, ArrayList(accountIds.map { it.value }))
        putStringArrayList(KEY_PEOPLE, ArrayList(people.map { it.value }))
        amountMinRupees?.let { putLong(KEY_MIN, it) }
        amountMaxRupees?.let { putLong(KEY_MAX, it) }
        putString(KEY_TITLE, title)
        putString(KEY_NOTES, notes)
    }

/**
 * The filter in [saved], read as untrusted (a restored bundle is input): a value of the wrong kind is ignored, an
 * unknown type name or a blank id is dropped, and the result is [FilterState.normalised] (range ordered and kept
 * inside what money can be, text cut). Null or empty is no filter.
 */
internal fun filterStateOf(saved: Bundle?): FilterState {
    if (saved == null) return FilterState()
    return FilterState(
        categoryIds = saved.texts(KEY_CATEGORIES).mapTo(mutableSetOf(), ::CategoryId),
        types = saved.texts(KEY_TYPES).mapNotNullTo(mutableSetOf(), ::typeNamed),
        accountIds = saved.texts(KEY_ACCOUNTS).mapTo(mutableSetOf(), ::AccountId),
        people = saved.texts(KEY_PEOPLE).mapTo(mutableSetOf(), ::UserId),
        amountMinRupees = saved.rupees(KEY_MIN),
        amountMaxRupees = saved.rupees(KEY_MAX),
        title = saved.text(KEY_TITLE),
        notes = saved.text(KEY_NOTES),
    ).normalised()
}

/** The non-blank strings under [key]; empty if it is missing or is not a list of strings. */
private fun Bundle.texts(key: String): List<String> =
    (get(key) as? List<*>).orEmpty().filterIsInstance<String>().filter { it.isNotBlank() }

private fun Bundle.text(key: String): String = get(key) as? String ?: ""

private fun Bundle.rupees(key: String): Long? = get(key) as? Long

private fun typeNamed(name: String): TransactionType? = TransactionType.entries.firstOrNull { it.name == name }
