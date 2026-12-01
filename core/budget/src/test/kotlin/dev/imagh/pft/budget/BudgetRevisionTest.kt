package dev.imagh.pft.budget

import dev.imagh.pft.ledger.entity.EntityMeta
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.ids.BudgetRevisionId
import dev.imagh.pft.ledger.ids.DeviceId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.ledger.matchers.shouldHaveCompleteAuditFields
import dev.imagh.pft.money.Paise
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.time.Instant
import java.time.LocalDate

/** The revision model: every column audited, the limit as paise text, the date as ISO text. */
class BudgetRevisionTest :
    FunSpec({
        test("audits budget_id, effective_from and limit_amount") {
            val revision =
                BudgetRevision(
                    EntityMeta(BudgetRevisionId("r1"), Instant.EPOCH, Instant.EPOCH, UserId("u1"), DeviceId("d1")),
                    BudgetId("b1"),
                    LocalDate.of(2026, 12, 1),
                    Paise(9_000_00),
                )

            revision.shouldHaveCompleteAuditFields()
            revision.auditFields() shouldBe
                mapOf("budget_id" to "b1", "effective_from" to "2026-12-01", "limit_amount" to "900000")
            revision.auditType shouldBe "budget_revision"
        }
    })
