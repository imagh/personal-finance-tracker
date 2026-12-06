package dev.imagh.pft.app.ui.search

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.common.CollapsingHeaderScaffold
import dev.imagh.pft.app.ui.common.DayGroup
import dev.imagh.pft.app.ui.common.EmptyState
import dev.imagh.pft.app.ui.common.HeaderIconButton
import dev.imagh.pft.app.ui.common.HeaderStyle
import dev.imagh.pft.app.ui.theme.PftSymbol
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.transactions.TransactionRowMapper
import dev.imagh.pft.app.ui.transactions.rowTexts
import dev.imagh.pft.ledger.query.LedgerEntry
import dev.imagh.pft.ledger.validation.LedgerLimits

/**
 * The search screen (slice C C5b), drawn from [state] alone: a `Standard` "Search" header with Back, the search field
 * and, under it, the matches as one [DayGroup] per day, newest first, across every month.
 *
 * - **Empty query.** The field and nothing else: no rows and no message ([SearchUiState.query] blank).
 * - **No matches.** "No matches" under the field, only once a search has been read for the text
 *   ([SearchUiState.searched]), never for text still waiting out the typing delay.
 * - **Capped.** With [SearchUiState.truncated] a line above the rows says "Showing the first 500".
 * - **Rows.** The same [dev.imagh.pft.app.ui.common.TransactionRow] as the Transactions tab, with no day totals (the
 *   rows are only the matches, so a day's net would mislead). With [onOpen] a row is a button that opens that
 *   entry's detail; left null, rows are not tappable.
 * - **The field.** It reports every edit exactly as typed ([onQueryChange]) and cuts nothing itself: the ViewModel
 *   bounds the text. It takes focus the first time the screen is shown (the keyboard opens), but not again when the
 *   screen is shown again on Back from a detail. The search key closes the keyboard.
 * - **Tab bar.** The search is not a tab root, so the host hides the bar.
 *
 * @param state what to show.
 * @param onQueryChange called with the field's full new text on every edit.
 * @param onBack called for the header's Back button.
 * @param onOpen called with the entry whose row was tapped, or null for rows that are not tappable.
 * @param snackbarHost the host the route shows its messages on.
 */
@Composable
internal fun SearchScreen(
    state: SearchUiState,
    onQueryChange: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpen: ((LedgerEntry) -> Unit)? = null,
    snackbarHost: @Composable () -> Unit = {},
) {
    val texts = rowTexts()
    val backLabel = stringResource(R.string.form_back)
    CollapsingHeaderScaffold(
        title = stringResource(R.string.search_title),
        modifier = modifier,
        style = HeaderStyle.Standard,
        actions = { HeaderIconButton(PftSymbol.BACK, backLabel, onBack) },
        snackbarHost = snackbarHost,
    ) {
        item(key = FIELD_KEY) { SearchField(state.query, onQueryChange) }
        if (state.searched && state.days.isEmpty()) {
            item(key = EMPTY_KEY) { EmptyState(stringResource(R.string.search_no_matches)) }
        }
        if (state.truncated) {
            item(key = TRUNCATED_KEY) {
                Text(
                    stringResource(R.string.search_truncated, LedgerLimits.MAX_SEARCH_RESULTS),
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = PftTheme.spacing.gutter, vertical = PftTheme.spacing.sm),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        items(state.days, key = { it.day.toString() }) { day ->
            val rows =
                remember(day, state.names, texts, onOpen) {
                    day.entries.map { entry ->
                        TransactionRowMapper.toModel(entry, state.names, texts, onClick = onOpen?.let { { it(entry) } })
                    }
                }
            DayGroup(day.day, state.today, rows)
        }
    }
}

private const val FIELD_KEY = "search-field"
private const val EMPTY_KEY = "search-empty"
private const val TRUNCATED_KEY = "search-truncated"

/** The search field: a single line, no capitalisation, the search key closing the keyboard, focused on first show. */
@Composable
private fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
) {
    val focus = LocalFocusManager.current
    val requester = remember { FocusRequester() }
    // Saved, so coming back from a detail does not open the keyboard again.
    var focusPending by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        if (focusPending) {
            requester.requestFocus()
            focusPending = false
        }
    }
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = PftTheme.spacing.gutter, vertical = PftTheme.spacing.sm)
                .focusRequester(requester),
        label = { Text(stringResource(R.string.search_field_label)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
    )
}
