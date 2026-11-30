package dev.imagh.pft.app.ui.transactions

import dev.imagh.pft.ledger.ids.DeviceId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TxnState
import java.time.Instant

/** The fields a transaction history line can name; each has its own label in [HistoryTexts.field]. */
internal enum class HistoryField {
    AMOUNT,
    DATE,
    ACCOUNT,
    FROM_ACCOUNT,
    TO_ACCOUNT,
    TITLE,
    DESCRIPTION,
    BANK_REF,
    STATUS,
    TYPE,
    CATEGORY,
    TAGS,
    NOTE,
}

/**
 * The names a history needs, looked up by the id text the audit rows hold. Built by the ViewModel from
 * [TransactionHistoryMapper.referencedIds]: names are read **whatever the record's state** (archived and deleted
 * ones included, see `RecordNames`), so a record deleted since an entry was written still reads as its name.
 *
 * @property accounts account names by id.
 * @property categories category names by id.
 * @property tags tag names by id.
 * @property users household members' names.
 * @property devices device labels.
 */
internal class HistoryNames(
    val accounts: Map<String, String>,
    val categories: Map<String, String>,
    val tags: Map<String, String>,
    val users: Map<UserId, String>,
    val devices: Map<DeviceId, String>,
)

/**
 * Every record a list of audit rows points at, so the ViewModel knows which names to read.
 *
 * @property accounts account ids (as text).
 * @property categories category ids.
 * @property tags tag ids.
 * @property users the users who wrote the rows.
 * @property devices the devices they wrote them on.
 */
internal class HistoryRefs(
    val accounts: Set<String>,
    val categories: Set<String>,
    val tags: Set<String>,
    val users: Set<UserId>,
    val devices: Set<DeviceId>,
)

/**
 * The titles of a transaction's own entries.
 *
 * @property created the transaction was created.
 * @property edited a field changed.
 * @property deleted it was deleted.
 * @property restored it was brought back.
 */
internal class HistoryTitles(
    val created: String,
    val edited: String,
    val deleted: String,
    val restored: String,
)

/**
 * The words about one item (line), each given the item's label ("Item 2").
 *
 * @property added the title of an item added later.
 * @property removed the title of an item removed.
 * @property restored the title of an item brought back.
 * @property label the label of an item at a position, or of an item whose position is not known (null).
 * @property change one change of an item: its label and the change text.
 */
internal class ItemWords(
    val added: (String) -> String,
    val removed: (String) -> String,
    val restored: (String) -> String,
    val label: (Int?) -> String,
    val change: (String, String) -> String,
)

/**
 * How a changed field is phrased.
 *
 * @property field the label of a field.
 * @property change a changed field: the label, the old value and the new value ("Amount ₹200.00 → ₹250.00").
 * @property fact a field with a value and no old one ("Category Groceries"), for an item that was added.
 */
internal class ChangeWords(
    val field: (HistoryField) -> String,
    val change: (String, String, String) -> String,
    val fact: (String, String) -> String,
)

/**
 * How a value reads.
 *
 * @property none the text of a value that was not set.
 * @property unknown the text of an id, a number or a date that cannot be read, so no raw value is ever shown.
 * @property typeLabel the word for a type.
 * @property stateLabel the word for a state.
 */
internal class ValueWords(
    val none: String,
    val unknown: String,
    val typeLabel: (TransactionType) -> String,
    val stateLabel: (TxnState) -> String,
)

/**
 * How a moment and a person read.
 *
 * @property date a day (a transaction's own date).
 * @property time the moment an entry was written.
 * @property byline who and where, given a user's name and a device's label.
 */
internal class MomentWords(
    val date: (Instant) -> String,
    val time: (Instant) -> String,
    val byline: (String, String) -> String,
)

/**
 * The words and formats a history needs, already translated by the screen, so the mapper stays a pure function and
 * a test needs no resources (the same split as [RowTexts]).
 */
internal class HistoryTexts(
    val titles: HistoryTitles,
    val item: ItemWords,
    val changes: ChangeWords,
    val values: ValueWords,
    val moment: MomentWords,
)
