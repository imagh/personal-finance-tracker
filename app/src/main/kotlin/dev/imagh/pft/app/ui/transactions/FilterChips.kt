package dev.imagh.pft.app.ui.transactions

import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.money.Paise
import dev.imagh.pft.money.PaiseFormat
import java.util.Locale

private const val GROUP_CATEGORY = 0
private const val GROUP_AMOUNT = 1
private const val GROUP_TYPE = 2
private const val GROUP_ACCOUNT = 3
private const val GROUP_PERSON = 4
private const val GROUP_TITLE = 5
private const val GROUP_NOTES = 6

/**
 * The chips row for this filter (slice C C5c): one [ActiveChip] for each active filter (one per chosen category, type,
 * account and person), grouped in the order of [FilterKey.group] and, within a group, by label ignoring case, then by
 * id, so the order never depends on how the sets were built. A label comes from [names] and [texts]; a name that is
 * not known reads [FilterTexts.unknown] instead of nothing.
 */
internal fun FilterState.chips(
    names: FilterNames,
    texts: FilterTexts,
): List<ActiveChip> =
    keys()
        .map { ActiveChip(it, labelOf(it, names, texts)) }
        .sortedWith(
            compareBy<ActiveChip> { it.key.group }
                .thenBy { it.label.lowercase(Locale.ROOT) }
                .thenBy { it.key.tie },
        )

private fun FilterState.labelOf(
    key: FilterKey,
    names: FilterNames,
    texts: FilterTexts,
): String =
    when (key) {
        is FilterKey.Category -> names.categories[key.id] ?: texts.unknown
        is FilterKey.Account -> names.accounts[key.id] ?: texts.unknown
        is FilterKey.Person -> names.people[key.id] ?: texts.unknown
        is FilterKey.Type -> texts.type(key.type)
        FilterKey.Amount ->
            texts.amount(amountMinRupees?.let(::rupeesText), amountMaxRupees?.let(::rupeesText))
        FilterKey.Title -> texts.title(title)
        FilterKey.Notes -> texts.notes(notes)
    }

private fun rupeesText(rupees: Long): String = PaiseFormat.format(Paise(rupees * PAISE_PER_RUPEE))

/**
 * One filter that can be removed on its own: what a chip stands for. [group] fixes the order of the chips row
 * (written out, never an enum position); [tie] orders chips of one group whose labels are equal.
 */
internal sealed interface FilterKey {
    /** Where this key's chips sit in the row: categories first, text last. */
    val group: Int

    /** The stable text that orders two chips of one group with the same label (an id, or the type's name). */
    val tie: String

    /** One chosen category. */
    data class Category(
        val id: CategoryId,
    ) : FilterKey {
        override val group get() = GROUP_CATEGORY
        override val tie get() = id.value
    }

    /** The amount range (both ends are one chip). */
    data object Amount : FilterKey {
        override val group get() = GROUP_AMOUNT
        override val tie get() = ""
    }

    /** One chosen transaction type. */
    data class Type(
        val type: TransactionType,
    ) : FilterKey {
        override val group get() = GROUP_TYPE
        override val tie get() = type.name
    }

    /** One chosen account. */
    data class Account(
        val id: AccountId,
    ) : FilterKey {
        override val group get() = GROUP_ACCOUNT
        override val tie get() = id.value
    }

    /** One chosen person. */
    data class Person(
        val id: UserId,
    ) : FilterKey {
        override val group get() = GROUP_PERSON
        override val tie get() = id.value
    }

    /** The title text. */
    data object Title : FilterKey {
        override val group get() = GROUP_TITLE
        override val tie get() = ""
    }

    /** The notes text. */
    data object Notes : FilterKey {
        override val group get() = GROUP_NOTES
        override val tie get() = ""
    }
}

/** A chip of the chips row: the filter it removes and the words it shows. */
internal data class ActiveChip(
    val key: FilterKey,
    val label: String,
)

/** The names a chip shows, by id (accounts and categories archived ones included, and every person). */
internal data class FilterNames(
    val categories: Map<CategoryId, String>,
    val accounts: Map<AccountId, String>,
    val people: Map<UserId, String>,
)

/**
 * The words around a chip's value, from string resources (a plain function so [chips] stays pure).
 *
 * @property type the name of a transaction type.
 * @property amount the amount chip from its formatted low and high figures: either may be null (no bound on that side),
 *   never both ("Amount ₹100.00 to ₹500.00", "Amount from ₹100.00", "Amount up to ₹500.00").
 * @property title the title chip around the typed text.
 * @property notes the notes chip around the typed text.
 * @property unknown what a chip says for an id with no name.
 */
internal class FilterTexts(
    val type: (TransactionType) -> String,
    val amount: (low: String?, high: String?) -> String,
    val title: (String) -> String,
    val notes: (String) -> String,
    val unknown: String,
)
