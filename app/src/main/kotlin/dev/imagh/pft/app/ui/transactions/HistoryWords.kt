package dev.imagh.pft.app.ui.transactions

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.common.MomentWords
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TxnState
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * The history's words in the current locale and the user's [zone], rebuilt when either changes: the strings come from
 * resources and the dates are formatted by the locale's own medium style, so the mapper stays a pure function.
 */
@Composable
internal fun historyTexts(zone: ZoneId): HistoryTexts {
    val resources = LocalContext.current.resources
    // Read so a locale or font change rebuilds the words.
    val configuration = LocalConfiguration.current
    return remember(resources, configuration, zone) { buildHistoryTexts(resources, zone) }
}

private fun buildHistoryTexts(
    resources: Resources,
    zone: ZoneId,
): HistoryTexts {
    fun text(
        @StringRes id: Int,
        vararg args: Any,
    ) = resources.getString(id, *args)

    val day = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withZone(zone)
    val moment = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withZone(zone)
    return HistoryTexts(
        titles =
            HistoryTitles(
                created = text(R.string.history_created),
                edited = text(R.string.history_edited),
                deleted = text(R.string.history_deleted),
                restored = text(R.string.history_restored),
            ),
        item =
            ItemWords(
                added = { text(R.string.history_item_added, it) },
                removed = { text(R.string.history_item_removed, it) },
                restored = { text(R.string.history_item_restored, it) },
                label = {
                    if (it ==
                        null
                    ) {
                        text(R.string.history_item_unknown)
                    } else {
                        text(R.string.transaction_item_title, it)
                    }
                },
                change = { item, change -> text(R.string.history_item_change, item, change) },
            ),
        changes =
            ChangeWords(
                field = { text(fieldRes(it)) },
                change = { label, from, to -> text(R.string.history_change, label, from, to) },
                fact = { label, value -> text(R.string.history_fact, label, value) },
            ),
        values =
            ValueWords(
                none = text(R.string.history_none),
                unknown = text(R.string.history_unknown),
                typeLabel = { text(typeRes(it)) },
                stateLabel = { text(stateRes(it)) },
            ),
        moment =
            MomentWords(
                date = { day.format(it) },
                time = { moment.format(it) },
                byline = { user, device -> text(R.string.history_byline, user, device) },
            ),
    )
}

@StringRes
private fun fieldRes(field: HistoryField): Int =
    when (field) {
        HistoryField.AMOUNT -> R.string.history_field_amount
        HistoryField.DATE -> R.string.transaction_date_label
        HistoryField.ACCOUNT -> R.string.transaction_account_label
        HistoryField.FROM_ACCOUNT -> R.string.transaction_from_label
        HistoryField.TO_ACCOUNT -> R.string.transaction_to_label
        HistoryField.TITLE -> R.string.history_field_title
        HistoryField.DESCRIPTION -> R.string.transaction_detail_note
        HistoryField.BANK_REF -> R.string.transaction_detail_bank_ref
        HistoryField.STATUS -> R.string.transaction_detail_status
        HistoryField.TYPE -> R.string.transaction_type_label
        HistoryField.CATEGORY -> R.string.transaction_detail_category
        HistoryField.TAGS -> R.string.transaction_detail_tags
        HistoryField.NOTE -> R.string.transaction_detail_item_note
    }

@StringRes
private fun typeRes(type: TransactionType): Int =
    when (type) {
        TransactionType.EXPENSE -> R.string.money_expense
        TransactionType.INCOME -> R.string.money_income
        TransactionType.TRANSFER -> R.string.money_transfer
    }

@StringRes
private fun stateRes(state: TxnState): Int =
    when (state) {
        TxnState.VERIFIED -> R.string.transaction_verified
        TxnState.UNVERIFIED -> R.string.transaction_unverified
    }
