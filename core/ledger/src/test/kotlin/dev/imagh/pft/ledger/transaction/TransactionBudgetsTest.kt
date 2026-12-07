package dev.imagh.pft.ledger.transaction

import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.FieldChange
import dev.imagh.pft.ledger.fakes.InMemoryAssignableBudgets.State
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.matchers.shouldHaveAudited
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.ledger.validation.LedgerLimits
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import java.time.Duration

/**
 * Assigning a transaction to budgets (slice D D3b, plan BD16): the rules `TransactionService` applies to
 * `TransactionDraft.budgetIds` over the in-memory port. Each refusal asserts no row **and** no audit entry
 * (`shouldRefuse`); null means "leave as stored", an empty set clears.
 */
class TransactionBudgetsTest :
    FunSpec({
        /** A started fixture and the audit entries of the transaction row only (not its lines). */
        suspend fun started() = TransactionFixture().start()

        fun TransactionFixture.txnEntries(after: Int = 0) =
            trail.drop(after).filter {
                it.entityType ==
                    "ledger_transaction"
            }

        context("create") {
            test("an expense with two budgets stores both, in one CREATE entry carrying budget_ids") {
                val f = started()
                val a = f.budget("b-a")
                val b = f.budget("b-b")

                val txn = f.service.create(f.draft(budgetIds = setOf(b, a))).transaction

                txn.budgetIds shouldBe setOf(a, b)
                f.storedTransactions().single().budgetIds shouldBe setOf(a, b)
                f.txnEntries() shouldHaveSize 1
                f.trail.shouldHaveAudited(
                    "ledger_transaction",
                    txn.meta.id.value,
                    AuditAction.CREATE,
                )
                f.txnEntries().single().changes["budget_ids"] shouldBe FieldChange(null, "b-a,b-b")
            }

            test("no budget ids (null or empty) stores none and audits no budget_ids") {
                val f = started()

                val none = f.service.create(f.draft()).transaction
                val empty = f.service.create(f.draft(budgetIds = emptySet())).transaction

                none.budgetIds shouldBe emptySet()
                empty.budgetIds shouldBe emptySet()
                f.txnEntries().forEach { it.changes.containsKey("budget_ids") shouldBe false }
            }

            test("exactly the most budgets allowed is accepted") {
                val f = started()
                val ids = (1..LedgerLimits.MAX_BUDGETS_PER_TRANSACTION).map { f.budget("b-%02d".format(it)) }.toSet()

                f.service
                    .create(f.draft(budgetIds = ids))
                    .transaction.budgetIds shouldBe ids
            }

            test("one budget over the limit is InvalidRange, even for budgets the port has never heard of") {
                val f = started()
                // Undeclared ids: were the port asked first, this would be NotFound. The size is checked before it.
                val ids = (1..LedgerLimits.MAX_BUDGETS_PER_TRANSACTION + 1).map { BudgetId("ghost-$it") }.toSet()

                f.shouldRefuse<LedgerError.InvalidRange> { f.service.create(f.draft(budgetIds = ids)) }
            }

            test("an income with budgets is NotAssignable, even when every budget is assignable") {
                val f = started()
                val a = f.budget("b-a")

                f.shouldRefuse<LedgerError.NotAssignable> {
                    f.service.create(
                        f.draft(type = TransactionType.INCOME, categoryId = f.salary.meta.id, budgetIds = setOf(a)),
                    )
                }
            }

            test("an income with an unknown budget reports the type, not the budget") {
                val f = started()

                f.shouldRefuse<LedgerError.NotAssignable> {
                    f.service.create(
                        f.draft(
                            type = TransactionType.INCOME,
                            categoryId = f.salary.meta.id,
                            budgetIds = setOf(BudgetId("ghost")),
                        ),
                    )
                }
            }

            test("an income with an empty set is fine") {
                val f = started()

                f.service
                    .create(
                        f.draft(type = TransactionType.INCOME, categoryId = f.salary.meta.id, budgetIds = emptySet()),
                    ).transaction.budgetIds shouldBe emptySet()
            }

            test("each way the port refuses a budget is refused with its own error, and nothing is written") {
                val f = started()
                val deleted = f.budget("b-deleted", State.DELETED)
                val archived = f.budget("b-archived", State.ARCHIVED)
                val auto = f.budget("b-auto", State.AUTO)

                f
                    .shouldRefuse<LedgerError.NotFound> {
                        f.service.create(
                            f.draft(budgetIds = setOf(BudgetId("ghost"))),
                        )
                    }.what shouldBe
                    "budget"
                f
                    .shouldRefuse<LedgerError.Deleted> {
                        f.service.create(
                            f.draft(budgetIds = setOf(deleted)),
                        )
                    }.what shouldBe
                    "budget"
                f
                    .shouldRefuse<LedgerError.Archived> {
                        f.service.create(
                            f.draft(budgetIds = setOf(archived)),
                        )
                    }.what shouldBe
                    "budget"
                f.shouldRefuse<LedgerError.NotAssignable> { f.service.create(f.draft(budgetIds = setOf(auto))) }
            }

            test("one bad budget among good ones refuses the whole save") {
                val f = started()
                val good = f.budget("b-good")
                val auto = f.budget("b-auto", State.AUTO)

                f.shouldRefuse<LedgerError.NotAssignable> { f.service.create(f.draft(budgetIds = setOf(good, auto))) }
            }

            test("which refusal is reported never depends on the order the set holds") {
                val f = started()
                val early = f.budget("b-1", State.DELETED)
                val late = f.budget("b-9", State.ARCHIVED)

                f.shouldRefuse<LedgerError.Deleted> { f.service.create(f.draft(budgetIds = linkedSetOf(late, early))) }
                f.shouldRefuse<LedgerError.Deleted> { f.service.create(f.draft(budgetIds = linkedSetOf(early, late))) }
            }

            test("the error text carries no budget id") {
                val f = started()
                val auto = f.budget("b-secret-id", State.AUTO)

                val error =
                    f.shouldRefuse<LedgerError.NotAssignable> {
                        f.service.create(
                            f.draft(budgetIds = setOf(auto)),
                        )
                    }

                (error.message ?: "").contains("secret") shouldBe false
            }
        }

        context("edit") {
            /** A saved expense in budgets a and b, with the clock moved on so an edit has a new time. */
            suspend fun savedInTwo(): Triple<TransactionFixture, TransactionWithLines, Pair<BudgetId, BudgetId>> {
                val f = started()
                val a = f.budget("b-a")
                val b = f.budget("b-b")
                val saved = f.service.create(f.draft(budgetIds = setOf(a, b)))
                f.kit.clock.advance(Duration.ofMinutes(5))
                return Triple(f, saved, a to b)
            }

            test("adding one budget and removing another audits exactly the budget_ids change in one UPDATE") {
                val (f, saved, ab) = savedInTwo()
                val c = f.budget("b-c")
                val before = f.trail.size

                val edited =
                    f.service.edit(
                        saved.transaction.meta.id,
                        f.draftOf(saved).copy(budgetIds = setOf(ab.second, c)),
                    )

                edited.transaction.budgetIds shouldBe setOf(ab.second, c)
                f.storedTransactions().single().budgetIds shouldBe setOf(ab.second, c)
                f.trail.drop(before) shouldHaveSize 1
                val entry = f.trail.drop(before).single()
                entry.entityType shouldBe "ledger_transaction"
                entry.action shouldBe AuditAction.UPDATE
                entry.changes shouldBe mapOf("budget_ids" to FieldChange("b-a,b-b", "b-b,b-c"))
            }

            test("null keeps the stored budgets: a title-only edit changes only the title") {
                val (f, saved, ab) = savedInTwo()
                val before = f.trail.size

                val edited =
                    f.service.edit(
                        saved.transaction.meta.id,
                        f.draftOf(saved).copy(title = "Market", budgetIds = null),
                    )

                edited.transaction.budgetIds shouldBe setOf(ab.first, ab.second)
                f.storedTransactions().single().budgetIds shouldBe setOf(ab.first, ab.second)
                f.trail
                    .drop(before)
                    .single()
                    .changes shouldBe mapOf("title" to FieldChange("Grocer", "Market"))
            }

            test("an empty set clears every assignment, audited as the old list going to none") {
                val (f, saved, _) = savedInTwo()
                val before = f.trail.size

                val edited = f.service.edit(saved.transaction.meta.id, f.draftOf(saved).copy(budgetIds = emptySet()))

                edited.transaction.budgetIds shouldBe emptySet()
                f.storedTransactions().single().budgetIds shouldBe emptySet()
                f.trail
                    .drop(before)
                    .single()
                    .changes shouldBe mapOf("budget_ids" to FieldChange("b-a,b-b", null))
            }

            test("saving the same set again writes nothing") {
                val (f, saved, ab) = savedInTwo()
                val before = f.trail.size

                f.service.edit(
                    saved.transaction.meta.id,
                    f.draftOf(saved).copy(budgetIds = linkedSetOf(ab.second, ab.first)),
                )

                f.trail.drop(before).shouldBeEmpty()
            }

            test("an archived or deleted budget already assigned stays through an edit, given or kept") {
                val (f, saved, ab) = savedInTwo()
                f.kit.assignableBudgets.declare(ab.first, State.ARCHIVED)
                f.kit.assignableBudgets.declare(ab.second, State.DELETED)

                f.service.edit(saved.transaction.meta.id, f.draftOf(saved).copy(title = "Kept", budgetIds = null))
                val given =
                    f.service.edit(
                        saved.transaction.meta.id,
                        f.draftOf(saved).copy(title = "Given", budgetIds = setOf(ab.first, ab.second)),
                    )

                given.transaction.budgetIds shouldBe setOf(ab.first, ab.second)
                f.storedTransactions().single().budgetIds shouldBe setOf(ab.first, ab.second)
            }

            test("a budget that is not assignable is refused when it is added, whatever else is kept") {
                val (f, saved, ab) = savedInTwo()
                val deleted = f.budget("b-deleted", State.DELETED)
                val archived = f.budget("b-archived", State.ARCHIVED)
                val auto = f.budget("b-auto", State.AUTO)
                val keep = setOf(ab.first, ab.second)
                val id = saved.transaction.meta.id

                f.shouldRefuse<LedgerError.NotFound> {
                    f.service.edit(
                        id,
                        f.draftOf(saved).copy(
                            budgetIds =
                                keep + BudgetId("ghost"),
                        ),
                    )
                }
                f.shouldRefuse<LedgerError.Deleted> {
                    f.service.edit(
                        id,
                        f.draftOf(saved).copy(
                            budgetIds =
                                keep + deleted,
                        ),
                    )
                }
                f.shouldRefuse<LedgerError.Archived> {
                    f.service.edit(
                        id,
                        f.draftOf(saved).copy(
                            budgetIds =
                                keep + archived,
                        ),
                    )
                }
                f.shouldRefuse<LedgerError.NotAssignable> {
                    f.service.edit(
                        id,
                        f.draftOf(saved).copy(
                            budgetIds =
                                keep + auto,
                        ),
                    )
                }
            }

            test("an edit giving more than the most budgets is InvalidRange and writes nothing") {
                val (f, saved, _) = savedInTwo()
                val ids =
                    (1..LedgerLimits.MAX_BUDGETS_PER_TRANSACTION + 1)
                        .map {
                            f.budget(
                                "c-%02d".format(it),
                            )
                        }.toSet()

                f.shouldRefuse<LedgerError.InvalidRange> {
                    f.service.edit(saved.transaction.meta.id, f.draftOf(saved).copy(budgetIds = ids))
                }
            }

            test("the most budgets allowed is accepted on an edit") {
                val (f, saved, _) = savedInTwo()
                val ids = (1..LedgerLimits.MAX_BUDGETS_PER_TRANSACTION).map { f.budget("c-%02d".format(it)) }.toSet()

                f.service
                    .edit(
                        saved.transaction.meta.id,
                        f.draftOf(saved).copy(budgetIds = ids),
                    ).transaction.budgetIds shouldBe
                    ids
            }

            test("changing to income while budgets are assigned is NotAssignable, whether kept or given") {
                val (f, saved, ab) = savedInTwo()
                val income =
                    f.draftOf(saved).let {
                        it.copy(
                            type = TransactionType.INCOME,
                            lines =
                                it.lines.map { l ->
                                    l.copy(categoryId = f.salary.meta.id)
                                },
                        )
                    }
                val id = saved.transaction.meta.id

                f.shouldRefuse<LedgerError.NotAssignable> { f.service.edit(id, income.copy(budgetIds = null)) }
                f.shouldRefuse<LedgerError.NotAssignable> {
                    f.service.edit(
                        id,
                        income.copy(budgetIds = setOf(ab.first)),
                    )
                }
            }

            test("changing to income with an empty set clears the budgets and succeeds") {
                val (f, saved, _) = savedInTwo()
                val income =
                    f.draftOf(saved).let {
                        it.copy(
                            type = TransactionType.INCOME,
                            lines =
                                it.lines.map { l ->
                                    l.copy(categoryId = f.salary.meta.id)
                                },
                        )
                    }

                val edited = f.service.edit(saved.transaction.meta.id, income.copy(budgetIds = emptySet()))

                edited.transaction.type shouldBe TransactionType.INCOME
                edited.transaction.budgetIds shouldBe emptySet()
                f.storedTransactions().single().budgetIds shouldBe emptySet()
            }

            test("changing to income with no budgets assigned and null succeeds") {
                val f = started()
                val saved = f.service.create(f.draft())
                val income =
                    f.draftOf(saved).let {
                        it.copy(
                            type = TransactionType.INCOME,
                            lines =
                                it.lines.map { l ->
                                    l.copy(categoryId = f.salary.meta.id)
                                },
                        )
                    }

                f.service
                    .edit(saved.transaction.meta.id, income)
                    .transaction.type shouldBe TransactionType.INCOME
            }

            test("marking verified keeps the budgets") {
                val f = started()
                val a = f.budget("b-a")
                val seeded = f.service.create(f.draft(budgetIds = setOf(a)))

                f.service.markVerified(seeded.transaction.meta.id).budgetIds shouldBe setOf(a)
                f.storedTransactions().single().budgetIds shouldBe setOf(a)
            }
        }

        context("delete and restore") {
            test("delete and restore leave the budgets as they were, and restore does not check the budgets") {
                val f = started()
                val a = f.budget("b-a")
                val b = f.budget("b-b")
                val saved = f.service.create(f.draft(budgetIds = setOf(a, b)))
                val id = saved.transaction.meta.id

                f.service.delete(id).budgetIds shouldBe setOf(a, b)
                f.storedTransactions().single().budgetIds shouldBe setOf(a, b)

                // A budget deleted or archived meanwhile does not block the restore (BD16).
                f.kit.assignableBudgets.declare(a, State.DELETED)
                f.kit.assignableBudgets.declare(b, State.ARCHIVED)
                f.service.restore(id).budgetIds shouldBe setOf(a, b)
                f.service
                    .get(id)!!
                    .transaction.budgetIds shouldBe setOf(a, b)
                // Delete and restore audit a snapshot of the row, which shows the assignments were kept, not changed.
                f.txnEntries().first { it.action == AuditAction.DELETE }.changes["budget_ids"] shouldBe
                    FieldChange("b-a,b-b", null)
                f.txnEntries().first { it.action == AuditAction.RESTORE }.changes["budget_ids"] shouldBe
                    FieldChange(null, "b-a,b-b")
            }
        }

        context("transfers") {
            test("both legs of a created and of an edited transfer have no budgets") {
                val f = started()
                val other = f.newAccount("SBI")

                val created = f.transfers.create(f.transferDraft(f.account.meta.id, other.meta.id))
                val edited =
                    f.transfers.edit(
                        created.groupId,
                        f.transferDraft(f.account.meta.id, other.meta.id, amount = 70_000),
                    )

                listOf(created.out, created.into, edited.out, edited.into).forEach {
                    it.transaction.budgetIds shouldBe
                        emptySet()
                }
                f.storedTransactions().forEach { it.budgetIds shouldBe emptySet() }
            }
        }

        context("all or nothing") {
            test(
                "a failure after the transaction row leaves no row, audit or budgets, and a retry succeeds once",
            ) {
                val f = started()
                val a = f.budget("b-a")
                val b = f.budget("b-b")
                // The transaction row (with its budgets) is written first; the first line insert then fails.
                val failing = f.serviceOver(FailingLines(f.kit.transactionLineRepository, failOnInsert = 1))
                val draft = f.draft(budgetIds = setOf(a, b))

                f.shouldRefuse<IllegalStateException> { failing.create(draft) }

                f.storedTransactions() shouldBe emptyList()
                val saved = f.service.create(draft)
                f.storedTransactions() shouldHaveSize 1
                f.storedTransactions().single().budgetIds shouldBe setOf(a, b)
                f.txnEntries() shouldHaveSize 1
                saved.transaction.budgetIds shouldBe setOf(a, b)
            }

            test(
                "an edit that fails after the transaction row keeps the old budgets, and a retry succeeds once",
            ) {
                val f = started()
                val a = f.budget("b-a")
                val c = f.budget("b-c")
                val saved = f.service.create(f.draft(budgetIds = setOf(a)))
                f.kit.clock.advance(Duration.ofMinutes(5))
                // Edit the amount so the line is updated too; the first line update fails after the transaction row.
                val failing = f.serviceOver(FailingLines(f.kit.transactionLineRepository, failOnUpdate = 1))
                val draft =
                    f.draft(
                        amount = 60_000,
                        lineId =
                            saved.lines
                                .single()
                                .meta.id,
                        budgetIds = setOf(c),
                    )

                f.shouldRefuse<IllegalStateException> { failing.edit(saved.transaction.meta.id, draft) }

                f.storedTransactions().single().budgetIds shouldBe setOf(a)
                f.service
                    .edit(saved.transaction.meta.id, draft)
                    .transaction.budgetIds shouldBe setOf(c)
                f.txnEntries().filter { it.action == AuditAction.UPDATE } shouldHaveSize 1
            }
        }
    })
