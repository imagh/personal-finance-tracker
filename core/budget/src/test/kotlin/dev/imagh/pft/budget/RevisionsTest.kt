package dev.imagh.pft.budget

import dev.imagh.pft.ledger.entity.EntityMeta
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.ids.BudgetRevisionId
import dev.imagh.pft.ledger.ids.DeviceId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.money.Paise
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.time.Instant
import java.time.LocalDate

private fun revision(
    from: LocalDate,
    limit: Long,
    deleted: Boolean = false,
) = BudgetRevision(
    EntityMeta(
        BudgetRevisionId("r-$from"),
        Instant.EPOCH,
        Instant.EPOCH,
        UserId("u"),
        DeviceId("d"),
        deletedAt = if (deleted) Instant.EPOCH else null,
    ),
    BudgetId("b"),
    from,
    Paise(limit),
)

/** [Revisions.limitFor]: the live revision with the greatest effectiveFrom on or before the period start (BD6). */
class RevisionsTest :
    FunSpec({
        val nov = LocalDate.of(2026, 11, 1)
        val dec = LocalDate.of(2026, 12, 1)
        val jan = LocalDate.of(2027, 1, 1)

        test("a period takes the latest revision on or before its start, whatever the list order") {
            val revisions = listOf(revision(dec, 900), revision(nov, 800), revision(jan, 1_000))

            Revisions.limitFor(revisions, nov) shouldBe Paise(800)
            Revisions.limitFor(revisions, LocalDate.of(2026, 11, 30)) shouldBe Paise(800)
            Revisions.limitFor(revisions, dec) shouldBe Paise(900)
            Revisions.limitFor(revisions, jan) shouldBe Paise(1_000)
            Revisions.limitFor(revisions.reversed(), dec) shouldBe Paise(900)
            Revisions.limitFor(revisions, LocalDate.of(2030, 1, 1)) shouldBe Paise(1_000)
        }

        test("a revision after the period start does not apply") {
            Revisions.limitFor(listOf(revision(nov, 800), revision(dec, 900)), LocalDate.of(2026, 11, 15)) shouldBe
                Paise(800)
        }

        test("a tombstoned revision is ignored") {
            Revisions.limitFor(listOf(revision(nov, 800), revision(dec, 900, deleted = true)), jan) shouldBe Paise(800)
        }

        test("no revision on or before the start is a stored-data bug: it fails closed with no content") {
            val none = shouldThrow<IllegalStateException> { Revisions.limitFor(emptyList(), nov) }
            val later = shouldThrow<IllegalStateException> { Revisions.limitFor(listOf(revision(dec, 4_242)), nov) }

            none.message shouldBe later.message
            (later.message ?: "").contains("4242") shouldBe false
        }
    })
