package dev.imagh.pft.app.ui.transactions

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.common.AuditHistoryList
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.ledger.transaction.LedgerTransaction
import dev.imagh.pft.ledger.transaction.TxnSource

/** "Added by Akash on Pixel · Entered by hand": who created the transaction, on which device, and where from. */
@Composable
internal fun Origin(
    state: TransactionDetailUiState,
    transaction: LedgerTransaction,
) {
    val spacing = PftTheme.spacing
    val unknown = stringResource(R.string.history_unknown)
    val names = state.history?.names
    val by = names?.users?.get(transaction.meta.createdByUserId) ?: unknown
    val on = names?.devices?.get(transaction.meta.createdOnDeviceId) ?: unknown
    val source = stringResource(sourceRes(transaction.source))
    Text(
        stringResource(R.string.transaction_detail_added_by, by, on) + " · " + source,
        Modifier.fillMaxWidth().padding(horizontal = spacing.gutter + spacing.xs, vertical = spacing.lg),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
    )
}

private fun sourceRes(source: TxnSource): Int =
    when (source) {
        TxnSource.MANUAL -> R.string.transaction_source_manual
        TxnSource.SMS -> R.string.transaction_source_sms
        TxnSource.EMAIL -> R.string.transaction_source_email
        TxnSource.IMPORT -> R.string.transaction_source_import
        TxnSource.RECURRING -> R.string.transaction_source_recurring
    }

/** The history, newest first, drawn by the shared block. */
@Composable
internal fun History(state: TransactionDetailUiState) {
    val read = state.history ?: return
    val texts = historyTexts(state.zone)
    val entries =
        remember(read, texts) { TransactionHistoryMapper.toHistory(read.entries, read.names, texts, read.incoming) }
    AuditHistoryList(entries)
}
