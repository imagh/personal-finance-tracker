package dev.imagh.pft.recurring

import dev.imagh.pft.ledger.audit.AuditedWriter
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.ids.Uuid7
import dev.imagh.pft.ledger.tx.TransactionRunner
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.ledger.validation.Validation
import java.time.LocalDate

/** The kind of record, for errors (never a name). */
private const val RULE = "recurring_rule"

/**
 * Recurring rules: create, edit, delete, restore and read (plan ED12). A concrete service: it states the
 * rules' rules and leaves the transaction, attribution and audit trail to [AuditedWriter]. Pausing, resuming
 * and cancelling, catch-up, confirm, skip and the lists are other classes' work.
 *
 * **Rules** (each is checked before anything is written, so a refused call writes no row and no audit entry,
 * and each reference check runs in the same transaction as the write it guards):
 * - a required, trimmed name of at most 100 characters; **names are not unique**;
 * - a positive amount within the ledger's maximum; a valid schedule whose first date is at most
 *   [RecurringLimits.MAX_PAST_START_DAYS] days before today (a new rule only);
 * - a subscription is an expense; a transfer has a destination other than its source and no category; any
 *   other type has no destination;
 * - references are checked **only where they change** ([RecurringTemplateCheck], plan ED11): a new account,
 *   category or tag must be live and unarchived; one the rule already had may stay however its state has since
 *   changed, so an edit never makes the user fix a field they did not touch.
 *
 * **Edit.** The kind, type, frequency, "every" and first date, and the status, never change. An edit audits
 * only the fields that changed, and one that changes nothing writes nothing.
 *
 * **Lifecycle.** Delete is a tombstone and [restore] undoes it, each idempotent and audited. A restore does
 * not look at the references (ED11 allows an unusable one), and a rule's occurrences are never touched.
 *
 * Nothing here logs or puts user text in an error (CLAUDE.md §3.7).
 *
 * @param runner the transaction the check-then-write sequences run in.
 * @param writer the audited write path.
 * @param stores the rule and occurrence stores, held together to keep the constructor small.
 * @param templateCheck validates the accounts, category and tags a rule points at.
 * @param ids source of new rule ids.
 */
class RecurringService(
    private val runner: TransactionRunner,
    private val writer: AuditedWriter,
    stores: RecurringStores,
    private val templateCheck: RecurringTemplateCheck,
    private val ids: Uuid7,
) {
    private val rules = stores.rules

    /**
     * Creates the rule [draft] describes, ACTIVE, audited as a CREATE.
     *
     * @param today the date the first-date limit is measured from.
     * @throws LedgerError.BlankName / [LedgerError.NameTooLong] for the name.
     * @throws LedgerError.AmountNotPositive / [LedgerError.AmountTooLarge] for the amount.
     * @throws LedgerError.KindMismatch for a subscription that is not an expense, or a category of the wrong kind.
     * @throws LedgerError.SameAccount / [LedgerError.TransferCannotBeItemised] / [LedgerError.InvalidRange] for
     *   the shape of the accounts and category, and for the schedule or a first date that is too old.
     * @throws LedgerError.NotFound / [LedgerError.Deleted] / [LedgerError.Archived] for an account, category or
     *   tag that cannot be used.
     * @throws LedgerError.NotInitialised before first-run setup.
     */
    suspend fun create(
        draft: RecurringRuleDraft,
        today: LocalDate,
    ): RecurringRule {
        val valid = draft.validated(today)
        return runner.inTransaction {
            templateCheck.requireNew(valid.type, valid.references())
            writer.create(rules, RecurringRuleId(ids.next())) { meta -> valid.toRule(meta) }
        }
    }

    /**
     * Applies [edit] to rule [id] and audits an UPDATE with the changed fields; an edit that changes nothing
     * writes nothing. Works on a paused or cancelled rule.
     *
     * @throws LedgerError.NotFound / [LedgerError.Deleted] for an unknown or deleted rule.
     * @throws LedgerError.BlankName / [LedgerError.NameTooLong] / [LedgerError.AmountNotPositive] /
     *   [LedgerError.AmountTooLarge] / [LedgerError.SameAccount] / [LedgerError.TransferCannotBeItemised] /
     *   [LedgerError.InvalidRange] for the values.
     * @throws LedgerError.NotFound / [LedgerError.Deleted] / [LedgerError.Archived] /
     *   [LedgerError.KindMismatch] for an account, category or tag being **added or changed** that cannot be used.
     */
    suspend fun edit(
        id: RecurringRuleId,
        edit: RecurringRuleEdit,
    ): RecurringRule =
        runner.inTransaction {
            val old = Validation.requireNotDeleted(rules.get(id), RULE)
            val valid = edit.validated(old)
            templateCheck.requireNew(old.type, valid.references(), old.references())
            writer.update(rules, id) { it.applying(valid) }
        }

    /**
     * Deletes rule [id] as a tombstone (audited DELETE); already deleted is a no-op. Its occurrences stay.
     *
     * @throws LedgerError.NotFound for an unknown rule.
     */
    suspend fun delete(id: RecurringRuleId): RecurringRule = writer.delete(rules, id)

    /**
     * Brings a deleted rule back (audited RESTORE); not deleted is a no-op. It comes back as it was.
     *
     * @throws LedgerError.NotFound for an unknown rule.
     */
    suspend fun restore(id: RecurringRuleId): RecurringRule = writer.restore(rules, id)

    /** Rule [id], whatever its status, or null if there is no such rule or it is deleted. */
    suspend fun get(id: RecurringRuleId): RecurringRule? = rules.getLive(id)
}
