package dev.imagh.pft.app.ui.transactions

import dev.imagh.pft.ledger.account.Account
import dev.imagh.pft.ledger.account.AccountService
import dev.imagh.pft.ledger.category.Category
import dev.imagh.pft.ledger.category.CategoryKind
import dev.imagh.pft.ledger.category.CategoryService
import dev.imagh.pft.ledger.identity.IdentityService
import dev.imagh.pft.ledger.identity.UserProfile
import dev.imagh.pft.ledger.query.LedgerEntry
import java.util.Locale

/**
 * What the filters sheet offers to choose from (slice C C5c), read through the core services' lists.
 *
 * @property categories the active top-level categories, expense ones first and then income ones, each kind in core's
 *   order (a parent also stands for its children inside core, so children are not listed).
 * @property accounts the active accounts, in core's order (an archived account is not offered).
 * @property people every household member, by name ignoring case, then id; the sheet shows them only when there are
 *   two or more, because one person's own entries are everything.
 */
internal data class FilterOptions(
    val categories: List<Category> = emptyList(),
    val accounts: List<Account> = emptyList(),
    val people: List<UserProfile> = emptyList(),
) {
    companion object {
        /** The kinds in the order the sheet lists them: written out, not read from the enum's position. */
        private val KINDS = listOf(CategoryKind.EXPENSE, CategoryKind.INCOME)

        /** Reads the choices through [categories], [accounts] and [identity]. */
        suspend fun read(
            accounts: AccountService,
            categories: CategoryService,
            identity: IdentityService,
        ): FilterOptions =
            FilterOptions(
                categories = KINDS.flatMap { kind -> categories.lists(kind).active.filter { it.parentId == null } },
                accounts = accounts.lists().active,
                people =
                    identity.users().sortedWith(
                        compareBy<UserProfile> { it.displayName.lowercase(Locale.ROOT) }.thenBy { it.id.value },
                    ),
            )
    }
}

/** The slider's end is rounded up to this many rupees, and it is never shorter than one of them. */
private const val CEILING_STEP_RUPEES = 100L

/**
 * Where the amount slider ends for a month holding [entries]: the largest amount (a transfer's is its outgoing leg's)
 * in rupees, rounded **up** to ₹100, and at least ₹100 so an empty month still has a range. Integer arithmetic only.
 */
internal fun amountCeilingRupees(entries: List<LedgerEntry>): Long {
    val largestPaise =
        entries.maxOfOrNull {
            when (it) {
                is LedgerEntry.Single -> it.transaction.amount.value
                is LedgerEntry.Transfer -> it.outgoing.amount.value
            }
        } ?: 0L
    val rupees = Math.floorDiv(largestPaise + PAISE_PER_RUPEE - 1, PAISE_PER_RUPEE)
    val rounded = Math.floorDiv(rupees + CEILING_STEP_RUPEES - 1, CEILING_STEP_RUPEES) * CEILING_STEP_RUPEES
    return maxOf(CEILING_STEP_RUPEES, rounded)
}
