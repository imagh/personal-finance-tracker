package dev.imagh.pft.app.ui.transactions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.log.EntityKind
import dev.imagh.pft.app.ui.common.launchSave
import dev.imagh.pft.ledger.category.CategoryKind
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.transaction.TransactionType
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Creates or edits one expense, income or transfer (slice C D8) with one item, or with several once split (the items
 * editor, slice C D9). Its save shape is `launchSave`, shared with the other forms. Add, edit and itemise are one
 * ViewModel, so one Save writes the whole transaction and its items atomically.
 *
 * - **Validation is core's.** Each text goes through `FieldState.check` with core's own rule
 *   (`Validation.requireOptionalName` with the title, note and bank-reference limits) and the amount through the
 *   shared `checkAmount` (then positive: zero is `InvalidAmount`). An account must be chosen, and a transfer's
 *   destination must be another one. Every invalid field shows its error at once and nothing is saved; the core
 *   services validate again on save.
 * - **Type.** A new form opens as an expense, or as the route's `type` preset (`EXPENSE`, `INCOME`, `TRANSFER`;
 *   anything else, or none, is an expense; ignored when editing). Switching expense and income clears a category
 *   (an item's too) of the other kind and sets [TransactionEditUiState.categoryCleared]; a transfer keeps the
 *   category hidden, so switching to it and back loses nothing. A stored transfer never changes type, a stored
 *   expense or income never becomes a transfer, and a split form cannot become one.
 * - **Items.** [onItemsChange] is the one entry for the items editor; what each change does is the pure
 *   `afterItems` (`ItemsEditorState.kt`). The route's `split` flag (exactly `true`) opens the form already split.
 *   A split form saves only when its items add up to the amount exactly (core's `Breakdown` checks again), and
 *   each item keeps its stored id, so an edit audits only the items that changed; removing down to one item
 *   returns the plain form.
 * - **Date and time (Q6).** A new entry takes the time of day the form was opened at; changing the date keeps the
 *   time of day. An edit whose date is unchanged keeps the stored instant to the millisecond; one whose date
 *   changed keeps the stored time of day. The zone is the clock's, read when the form opens.
 * - **Edit mode** reads the transaction (or, for a transfer, both legs from either leg's id) and prefills every
 *   field; an itemised transaction opens split, with all its items. The id is untrusted text: a blank, unknown,
 *   deleted or malformed one ends in [TransactionEditUiState.notFound]. Each item keeps its id and note, so an
 *   edit audits only what changed. An archived category, tag or account already on the transaction (or an item)
 *   stays as stored unless changed.
 * - **Budgets (slice D D4g, plan BD16).** An expense can be assigned to MANUAL budgets. The field offers the active
 *   MANUAL budgets whose period contains the date ([TransactionEditUiState.offeredBudgets], read again when
 *   [onDateChange] moves the day) and is absent ([budgetsShown]) when there is nothing to offer and nothing
 *   chosen. [onBudgetsDone] sets the whole selection; a chosen budget stays chosen when the day moves outside its
 *   period or it is archived (the picker marks it), so an edit never drops it silently. Switching to income or
 *   transfer clears the selection, and a save always carries the whole set (an edit prefills the stored one), so
 *   changing another field never loses an assignment. Core validates the selection again; a budget that vanished
 *   meanwhile (missing, deleted, archived, not assignable) is refused with a fixed [TransactionEditUiState.budgetRefused]
 *   message, saves nothing and logs nothing.
 * - **One save.** [submit] sets `saving` before it launches the write and ignores calls while saving, once saved,
 *   before the form has loaded and after not-found. It must be called on the main thread (the UI does), which
 *   makes the check-then-set atomic.
 * - **A vanished transaction** (deleted after the form loaded) ends an edit in not-found with nothing logged; a
 *   reference that vanished while creating shows the fixed failure message, also with nothing logged.
 * - **An unexpected failure** saves nothing, resets `saving`, sets `saveFailed` (a fixed message, never exception
 *   text), keeps the typed text and logs one enum-only `entity_save_failed kind=TRANSACTION` line. Retrying is
 *   safe: each write is one audited transaction. No title, note, bank reference, amount or id is ever logged.
 * - **Reading** is not caught: a corrupt row fails loudly, as on the lists.
 *
 * @param store reads the stored transaction and writes what the form made (through the core services).
 * @param lookups the lists the pickers offer and the names shown.
 * @param clock gives the clock for "now" and the zone, read when the form opens.
 * @param request what the route opened the form with (untrusted text).
 */
internal class TransactionEditViewModel(
    private val store: EditStore,
    private val lookups: EditLookups,
    clock: () -> Clock,
    private val request: TransactionEditRequest,
) : ViewModel() {
    private val opened: Clock = clock()
    private val zone: ZoneId = opened.zone
    private val mutableState = MutableStateFlow(TransactionEditUiState())

    /** The screen's state; nothing is drawn until [TransactionEditUiState.loaded]. */
    val state: StateFlow<TransactionEditUiState> = mutableState.asStateFlow()

    /** The time of day an entry has: now for a new one, the stored one for an edit. Main thread only. */
    private var timeOfDay: LocalTime = LocalTime.ofInstant(opened.instant(), zone).truncatedTo(ChronoUnit.MILLIS)

    /** The stored transaction being edited, once read; null when creating. Main thread only. */
    private var stored: StoredTransaction? = null

    /** The read of the budgets on offer for the newest date, cancelled by the next date change. Main thread only. */
    private var offerRead: Job? = null

    // Reads the lists the pickers offer and, when editing, the transaction; ends in not found if it is unusable.
    init {
        viewModelScope.launch {
            val form =
                TransactionEditUiState(
                    editing = request.id != null,
                    loaded = true,
                    choices = lookups.choices(),
                    names = lookups.names(),
                    date = LocalDate.now(opened),
                )
            val raw = request.id
            val found = raw?.let { store.read(it) }
            stored = found
            found?.let {
                timeOfDay =
                    it.transaction.occurredAt
                        .atZone(zone)
                        .toLocalTime()
            }
            val shown =
                when {
                    raw == null -> form.copy(type = presetType(request.type), typeOptions = NEW_TYPES)
                    found == null -> form.copy(notFound = true)
                    else -> form.filledFrom(found, zone)
                }
            // The budgets on offer for the day the form opens on (an edit's own day).
            val ready = shown.copy(offeredBudgets = lookups.assignable(shown.date))
            // Only exactly "true" asks for the items section; Split itself refuses a transfer and a form already split.
            mutableState.value = if (request.split == "true") ready.afterItems(ItemsChange.Split) else ready
        }
    }

    /** The type was chosen (see the class comment for what it clears); a type not on offer is ignored. */
    fun onTypeChange(type: TransactionType) =
        mutableState.update { form ->
            if (type == form.type || type !in form.selectableTypes) return@update form
            val kind = categoryKindOf(type)

            fun CategoryId?.mismatched() = kind != null && this != null && form.names.categories[this]?.kind != kind
            val mismatch = form.categoryId.mismatched() || form.items.any { it.categoryId.mismatched() }
            form.copy(
                type = type,
                categoryId = form.categoryId.takeUnless { it.mismatched() },
                items = form.items.map { if (it.categoryId.mismatched()) it.copy(categoryId = null) else it },
                categoryCleared = mismatch,
                // Only an expense can be assigned to budgets, so another type drops the selection (not restored by
                // switching back).
                budgetIds = form.budgetIds.takeIf { type == TransactionType.EXPENSE }.orEmpty(),
                budgetRefused = false,
                saveFailed = false,
            )
        }

    /** The text field [field] was edited to [text]; its error, and any save-failed message, clears. */
    fun onTextChange(
        field: EditField,
        text: String,
    ) = mutableState.update { form ->
        when (field) {
            EditField.AMOUNT -> form.copy(amount = form.amount.edit(text))
            EditField.TITLE -> form.copy(title = form.title.edit(text))
            EditField.DESCRIPTION -> form.copy(description = form.description.edit(text))
            EditField.BANK_REF -> form.copy(bankRef = form.bankRef.edit(text))
        }.copy(saveFailed = false)
    }

    /** The account (a transfer's source) was chosen. */
    fun onAccountPick(id: AccountId) =
        mutableState.update { it.copy(accountId = id, accountError = null, saveFailed = false) }

    /** A transfer's destination was chosen. */
    fun onToAccountPick(id: AccountId) =
        mutableState.update { it.copy(toAccountId = id, toAccountError = null, saveFailed = false) }

    /**
     * The day was changed; the time of day stays. The budgets on offer are read again for the new day (a chosen
     * budget stays chosen even if its period no longer contains it; the picker marks it). A newer change cancels
     * the read of an older one, so a slow answer for an old day never replaces the offer for the new one.
     */
    fun onDateChange(date: LocalDate) {
        mutableState.update { it.copy(date = date, saveFailed = false) }
        offerRead?.cancel()
        offerRead =
            viewModelScope.launch {
                val offer = lookups.assignable(date)
                mutableState.update { it.copy(offeredBudgets = offer) }
            }
    }

    /** A category was picked; the cleared-category notice goes. */
    fun onCategoryPick(id: CategoryId) =
        mutableState.update { it.copy(categoryId = id, categoryCleared = false, saveFailed = false) }

    /** The tag picker's Done: [ids] is the whole new set (an archived tag the user did not drop is in it). */
    fun onTagsDone(ids: Set<TagId>) = mutableState.update { it.copy(tagIds = ids, saveFailed = false) }

    /** The budget picker's Done: [ids] is the whole new set (a budget no longer offered that was kept is in it). */
    fun onBudgetsDone(ids: Set<BudgetId>) =
        mutableState.update { it.copy(budgetIds = ids, budgetRefused = false, saveFailed = false) }

    /** Something was done in the items editor (`ItemsEditorState.kt` says what each change does). */
    fun onItemsChange(change: ItemsChange) = mutableState.update { it.afterItems(change) }

    /**
     * Save was tapped: validates every field and, if all are valid, saves. Errors appear on the field(s) at
     * fault and nothing is saved then. Ignored while saving, once saved, before the form has loaded, and when the
     * transaction was not found.
     */
    fun submit() {
        val current = mutableState.value
        if (current.blocked) return
        val verdict = current.validated()
        val values = verdict.values
        if (values == null) {
            mutableState.value = verdict.form.copy(saveFailed = false)
            return
        }
        mutableState.value = verdict.form.copy(saving = true, saveFailed = false, budgetRefused = false)
        // Built now, so a later edit of the form cannot change what is saved.
        val draft = current.draftFor(values, occurredAt(current.date, stored, zone, timeOfDay))
        val target = stored
        viewModelScope.launchSave(
            EntityKind.TRANSACTION,
            { outcome -> mutableState.update { it.after(outcome) } },
            // A budget that vanished meanwhile is the user's to choose again: a fixed message, nothing logged.
            { rule -> rule.refusesBudgets().also { if (it) mutableState.update { form -> form.budgetRefusal() } } },
        ) {
            store.save(draft, target)
        }
    }

    companion object {
        /** The types a new transaction can be, in the order shown. */
        private val NEW_TYPES = listOf(TransactionType.EXPENSE, TransactionType.INCOME, TransactionType.TRANSFER)

        /** The type the route's preset names; anything else is an expense. Matched by name, never by position. */
        private fun presetType(raw: String?): TransactionType =
            TransactionType.entries.firstOrNull { it.name == raw } ?: TransactionType.EXPENSE

        /** The kind of category a type takes, or null for a transfer (it takes none). */
        private fun categoryKindOf(type: TransactionType): CategoryKind? =
            when (type) {
                TransactionType.EXPENSE -> CategoryKind.EXPENSE
                TransactionType.INCOME -> CategoryKind.INCOME
                TransactionType.TRANSFER -> null
            }

        /**
         * A factory that builds the ViewModel over [services] (there is no DI framework).
         *
         * @param clock gives the clock for "now" and the zone.
         * @param request what the route opened the form with (untrusted).
         */
        fun factory(
            services: AppServices,
            clock: () -> Clock,
            request: TransactionEditRequest,
        ): ViewModelProvider.Factory =
            viewModelFactory {
                initializer {
                    TransactionEditViewModel(
                        EditStore(services.transactions, services.transfers),
                        EditLookups(services.accounts, services.categories, services.tags, services.budgets),
                        clock,
                        request,
                    )
                }
            }
    }
}
