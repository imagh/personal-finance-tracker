package dev.imagh.pft.app.di

import dev.imagh.pft.app.data.PftDatabase
import dev.imagh.pft.app.data.RoomTransactionRunner
import dev.imagh.pft.app.data.account.RoomAccountRepository
import dev.imagh.pft.app.data.audit.RoomAuditLog
import dev.imagh.pft.app.data.audit.RoomAuditQueries
import dev.imagh.pft.app.data.budget.RoomBudgetRepository
import dev.imagh.pft.app.data.budget.RoomBudgetRevisionRepository
import dev.imagh.pft.app.data.category.RoomCategoryRepository
import dev.imagh.pft.app.data.identity.RoomIdentityRepository
import dev.imagh.pft.app.data.settings.RoomAppSettingsRepository
import dev.imagh.pft.app.data.tag.RoomTagRepository
import dev.imagh.pft.app.data.transaction.RoomTransactionLineRepository
import dev.imagh.pft.app.data.transaction.RoomTransactionQueries
import dev.imagh.pft.app.data.transaction.RoomTransactionRepository
import dev.imagh.pft.budget.BudgetAssignmentCheck
import dev.imagh.pft.budget.BudgetNames
import dev.imagh.pft.budget.BudgetProgressService
import dev.imagh.pft.budget.BudgetService
import dev.imagh.pft.budget.BudgetStores
import dev.imagh.pft.budget.scope.BudgetScopeCheck
import dev.imagh.pft.ledger.account.AccountService
import dev.imagh.pft.ledger.audit.AuditLog
import dev.imagh.pft.ledger.audit.AuditRecorder
import dev.imagh.pft.ledger.audit.AuditedWriter
import dev.imagh.pft.ledger.category.CategoryService
import dev.imagh.pft.ledger.identity.IdentityService
import dev.imagh.pft.ledger.ids.Uuid7
import dev.imagh.pft.ledger.query.RecordNames
import dev.imagh.pft.ledger.query.SpendingQueries
import dev.imagh.pft.ledger.settings.SettingsService
import dev.imagh.pft.ledger.setup.FirstRunService
import dev.imagh.pft.ledger.tag.TagService
import dev.imagh.pft.ledger.transaction.TransactionLines
import dev.imagh.pft.ledger.transaction.TransactionService
import dev.imagh.pft.ledger.transaction.TransferService
import java.time.Clock
import java.time.ZoneId

/**
 * The production object graph: the core services wired over an **open** [PftDatabase]. It is what
 * [AppContainer] hands out once the database has opened, and what the test kit (`RoomTestKit`)
 * builds too, so tests exercise the production wiring rather than a copy of it.
 *
 * It is a class of its own, apart from [AppContainer], because the services cannot exist until the
 * database is open: the container owns *when*, this owns *what*. Constructing it opens nothing and
 * does no I/O.
 *
 * @param database an open database.
 * @param clock the clock core sees. The app passes `EpochMillis.clock(...)`, so every instant core
 *   produces is a whole millisecond and storable (the A4a criterion); a sub-millisecond clock makes
 *   the first write fail loudly.
 * @param auditLog where audit entries go; the Room audit trail of [database] by default. A test passes
 *   a wrapper that fails, to prove a failed audit write rolls the change back.
 * @param zone the time zone months and dates are read in (slice C D5). Config from the environment, so the
 *   device's zone by default; a test pins `Asia/Kolkata`. Core never reads the system zone itself.
 */
class AppServices(
    val database: PftDatabase,
    clock: Clock,
    auditLog: AuditLog = RoomAuditLog(database.auditDao()),
    val zone: ZoneId = ZoneId.systemDefault(),
) {
    /** Id generator on the clock. */
    val ids = Uuid7(clock)

    /** The Room transaction runner. */
    val runner = RoomTransactionRunner(database)

    /** Users and devices. */
    val identityRepository = RoomIdentityRepository(database.identityDao())

    /** App settings. */
    val settingsRepository = RoomAppSettingsRepository(database.appSettingDao())

    /** Accounts. */
    val accountRepository = RoomAccountRepository(database.accountDao())

    /** Categories. */
    val categoryRepository = RoomCategoryRepository(database.categoryDao())

    /** Tags. */
    val tagRepository = RoomTagRepository(database.tagDao())

    /** Budgets with their scope join rows, written in one Room transaction each. */
    val budgetRepository = RoomBudgetRepository(database.budgetDao(), runner)

    /** Budget limit revisions. */
    val budgetRevisionRepository = RoomBudgetRevisionRepository(database.budgetRevisionDao())

    /** Transactions (payment facts). */
    val transactionRepository = RoomTransactionRepository(database.transactionDao(), runner)

    /** Transaction lines (items) with their tags, written in one Room transaction each. */
    val transactionLineRepository = RoomTransactionLineRepository(database.transactionLineDao(), runner)

    /** Builds audit entries into the audit log. */
    val recorder = AuditRecorder(auditLog, ids, clock)

    /** First-run setup and current identity. */
    val identity = IdentityService(runner, identityRepository, settingsRepository, recorder, ids, clock)

    /** Audited runtime settings. */
    val settings = SettingsService(runner, settingsRepository, identity, recorder, clock)

    /** The audited write path every service uses. */
    val writer = AuditedWriter(runner, identity, recorder, clock)

    /** Accounts: create, edit, archive, delete, restore and the lists. */
    val accounts = AccountService(runner, writer, accountRepository, transactionRepository, ids)

    /** Categories: create, edit, archive, delete, restore, reorder, the pickable list and the default seeding. */
    val categories = CategoryService(runner, writer, categoryRepository, transactionLineRepository, ids)

    /** Tags: create, rename, archive, delete, restore, the lists and the picker list. */
    val tags = TagService(runner, writer, tagRepository, transactionLineRepository, ids)

    /** First-run setup: the identity and the default categories in one transaction. */
    val firstRun = FirstRunService(runner, identity, categories)

    /** Validates the categories and tags a budget's scope adds (slice D D2b). */
    private val budgetScopeCheck = BudgetScopeCheck(categoryRepository, tagRepository)

    /** Budgets: create, edit, archive, unarchive, delete, restore, read, list and the assignable list. */
    val budgets =
        BudgetService(
            runner,
            writer,
            BudgetStores(budgetRepository, budgetRevisionRepository),
            budgetScopeCheck,
            settings,
            ids,
        )

    /** The line rules both transaction services share (slice C D3): one instance, so the sum check is in one place. */
    private val transactionLines =
        TransactionLines(
            writer,
            transactionLineRepository,
            categoryRepository,
            tagRepository,
            ids,
            BudgetAssignmentCheck(budgetRepository),
        )

    /**
     * Transactions: create, edit, delete, restore, mark verified and read, each with its lines (items).
     * With [transfers], the only writer of transactions and lines that the app's other layers call; both write
     * lines through one shared [TransactionLines], which enforces the sum invariant. The repositories above
     * are wiring, not for the UI. Delete and restore of a transfer act on both legs.
     */
    val transactions =
        TransactionService(
            runner,
            writer,
            transactionRepository,
            transactionLines,
            accountRepository,
            ids,
        )

    /**
     * Transfers between two accounts: create and edit, the two legs written together in one Room transaction.
     * Delete and restore of a transfer go through [transactions], which acts on both legs.
     */
    val transfers =
        TransferService(
            runner,
            writer,
            transactionRepository,
            transactionLines,
            accountRepository,
            ids,
        )

    /**
     * The month list, search and account balances over live rows (slice C D5): pass [zone] with each call.
     * Reads only; transactions are written through [transactions] and [transfers].
     */
    val transactionQueries =
        RoomTransactionQueries(database.transactionQueryDao(), accountRepository, categoryRepository, runner)

    /**
     * The live expenses in a window, uncapped, for budgets (slice D D2a). It is [transactionQueries] seen
     * through core's [SpendingQueries], not a second object.
     */
    val spendingQueries: SpendingQueries = transactionQueries

    /**
     * How each budget stands: the tab's overview, a budget's detail and past periods, and Home's cards (slice D
     * D2c). Counts in core over [spendingQueries], one read per call.
     */
    val budgetProgress =
        BudgetProgressService(runner, budgetRepository, budgetRevisionRepository, spendingQueries, categoryRepository)

    /** The audit history of one transaction and its lines, removed lines included. */
    val auditQueries = RoomAuditQueries(database.auditDao())

    /** The name of an account, category or tag by id, deleted ones included: what the audit history names. */
    val recordNames = RecordNames(accountRepository, categoryRepository, tagRepository)

    /** The name of a budget by id, deleted ones included: what a transaction's history and detail name (D4g). */
    val budgetNames = BudgetNames(budgetRepository)
}
