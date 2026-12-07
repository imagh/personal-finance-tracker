package dev.imagh.pft.app.ui.common

import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.ids.DeviceId
import dev.imagh.pft.ledger.ids.UserId
import java.time.Instant

/**
 * The names a history needs, looked up by the id text the audit rows hold. Built by the ViewModel from a history
 * mapper's `referencedIds`: names are read **whatever the record's state** (archived and deleted ones
 * included, see `RecordNames`), so a record deleted since an entry was written still reads as its name.
 *
 * @property accounts account names by id.
 * @property categories category names by id.
 * @property tags tag names by id.
 * @property users household members' names.
 * @property devices device labels.
 * @property budgets budget names by id (a transaction's history, D4g), archived and deleted ones included; empty
 *   for a history that names none.
 */
internal class HistoryNames(
    val accounts: Map<String, String>,
    val categories: Map<String, String>,
    val tags: Map<String, String>,
    val users: Map<UserId, String>,
    val devices: Map<DeviceId, String>,
    val budgets: Map<String, String> = emptyMap(),
)

/**
 * Every record a list of audit rows points at, so the ViewModel knows which names to read.
 *
 * @property accounts account ids (as text).
 * @property categories category ids.
 * @property tags tag ids.
 * @property users the users who wrote the rows.
 * @property devices the devices they wrote them on.
 * @property budgets budget ids (a transaction's history, D4g); empty for a history that points at none.
 */
internal class HistoryRefs(
    val accounts: Set<String>,
    val categories: Set<String>,
    val tags: Set<String>,
    val users: Set<UserId>,
    val devices: Set<DeviceId>,
    val budgets: Set<String> = emptySet(),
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

/** Entries oldest first, ties broken by the entry's own id (a UUIDv7, so creation order): a total order. */
internal val OLDEST_FIRST: Comparator<AuditEntry> = compareBy({ it.at }, { it.id.value })

/**
 * The history entry of audit row [row]: [title] and [changes] as given, who and where from these names (a user or
 * device with no name reads as [unknown], so no raw id is ever drawn) and when from [moment].
 */
internal fun HistoryNames.entryOf(
    row: AuditEntry,
    title: String,
    changes: List<String>,
    moment: MomentWords,
    unknown: String,
): HistoryEntry =
    HistoryEntry(
        title = title,
        changes = changes,
        byline = moment.byline(users[row.userId] ?: unknown, devices[row.deviceId] ?: unknown),
        time = moment.time(row.at),
    )

/** The name of each id in this set that has one; a blank id (never stored) is skipped, not looked up. */
internal suspend fun Set<String>.named(lookup: suspend (String) -> String?): Map<String, String> =
    filter { it.isNotBlank() }.mapNotNull { id -> lookup(id)?.let { id to it } }.toMap()
