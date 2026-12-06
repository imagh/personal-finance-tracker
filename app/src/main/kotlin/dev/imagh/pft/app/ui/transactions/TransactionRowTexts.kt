package dev.imagh.pft.app.ui.transactions

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import dev.imagh.pft.R
import dev.imagh.pft.ledger.transaction.TransactionType

/**
 * The row words in the current locale, rebuilt when it changes. Shared by the Transactions tab and Home's
 * recent list, so both name a row's parts the same way ([TransactionRowMapper.toModel]).
 */
@Composable
internal fun rowTexts(): RowTexts {
    val resources = LocalContext.current.resources
    val labels =
        mapOf(
            TransactionType.EXPENSE to stringResource(R.string.money_expense),
            TransactionType.INCOME to stringResource(R.string.money_income),
            TransactionType.TRANSFER to stringResource(R.string.money_transfer),
        )
    val uncategorised = stringResource(R.string.transaction_uncategorised)
    val unknown = stringResource(R.string.transaction_unknown_account)
    return remember(resources, labels, uncategorised, unknown) {
        RowTexts(
            items = { resources.getString(R.string.transaction_items, it) },
            typeLabel = { labels.getValue(it) },
            uncategorised = uncategorised,
            unknown = unknown,
            partOf = { resources.getString(R.string.transaction_part_of, it) },
        )
    }
}
