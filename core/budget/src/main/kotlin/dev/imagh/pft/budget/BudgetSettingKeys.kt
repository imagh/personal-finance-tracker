package dev.imagh.pft.budget

import dev.imagh.pft.ledger.ids.BudgetId

/**
 * The budget module's runtime setting: which budgets the owner pinned to Home (plan BD17, §12 Q12).
 *
 * The setting is an **ordered, comma-separated list of budget ids** stored through `SettingsService`, so every
 * change is audited and there is no schema change. It is runtime and per-user, so it lives in the database
 * (CLAUDE.md §3.5). The stored text is **untrusted** (a second device, or a hand-edited backup, could have
 * written anything), so it is only read through [parseHomeIds], which keeps the good ids and drops the rest, and
 * written through [formatHomeIds], which writes only what [parseHomeIds] would read back.
 *
 * A pinned id is only a *candidate*: whether the budget exists, is deleted or archived is checked where the
 * cards are built (`BudgetProgressService.homeCards`); an id is never used to build a query.
 */
object BudgetSettingKeys {
    /** The setting's key: lower-case, as `SettingsService` requires. */
    const val HOME_BUDGET_IDS = "home_budget_ids"

    /** The most budgets that can be pinned to Home. Six ids of at most [MAX_ID_LENGTH] characters fit the setting. */
    const val MAX_HOME_BUDGETS = 6

    /**
     * The longest id accepted. Ids are 36-character UUIDs; the cap keeps six of them and their commas
     * (`6 * 40 + 5 = 245`) inside the setting value limit (256), whatever else is stored.
     */
    private const val MAX_ID_LENGTH = 40

    private const val SEPARATOR = ","

    /** An id's whole alphabet: what UUID text and the ids this app writes use. No spaces, so nothing is trimmed. */
    private val ID_SHAPE = Regex("[A-Za-z0-9_-]{1,$MAX_ID_LENGTH}")

    /**
     * The pinned ids in [stored] (the setting's text, or null if it was never set), in pin order.
     *
     * Strict: an entry that is blank, has a space or any character outside letters, digits, `-` and `_`, or is
     * longer than 40 characters is **dropped**; a repeated id keeps its first place; at most
     * [MAX_HOME_BUDGETS] good ids are kept (bad entries do not use up places). It never throws.
     */
    fun parseHomeIds(stored: String?): List<BudgetId> =
        stored
            .orEmpty()
            .split(SEPARATOR)
            .filter { ID_SHAPE.matches(it) }
            .distinct()
            .take(MAX_HOME_BUDGETS)
            .map(::BudgetId)

    /**
     * The setting text for [ids]: the same rules as [parseHomeIds] (repeats, unreadable ids and any past the
     * sixth are left out), joined with commas, so the result always parses back to what it holds.
     */
    fun formatHomeIds(ids: List<BudgetId>): String =
        ids
            .map { it.value }
            .filter { ID_SHAPE.matches(it) }
            .distinct()
            .take(MAX_HOME_BUDGETS)
            .joinToString(SEPARATOR)
}
