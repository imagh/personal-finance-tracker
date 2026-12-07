package dev.imagh.pft.ledger.query

import java.time.LocalDate
import java.time.ZoneId

/**
 * A half-open span of time, `[startMs, endMs)`, as epoch milliseconds: the unit `occurred_at` is stored in.
 * Built by [TransactionFilter.window] and [ofDates], which compute it from a month or a date range in the
 * caller's zone, so no zone arithmetic happens in the data layer. A bound that does not exist is
 * [Long.MIN_VALUE] or [Long.MAX_VALUE]. A window with `startMs >= endMs` holds nothing.
 *
 * @property startMs the first instant inside, inclusive.
 * @property endMs the first instant outside, exclusive.
 */
data class TimeWindow(
    val startMs: Long,
    val endMs: Long,
) {
    companion object {
        /** No bound on either side: every instant. */
        val ALL = TimeWindow(Long.MIN_VALUE, Long.MAX_VALUE)

        /**
         * The window of whole days [first] to [lastInclusive] in [zone]: from the start of [first]'s day to the
         * start of the day after [lastInclusive]. A day is as long as the zone's own clock makes it (23 or 25
         * hours across a daylight-saving change). A null [lastInclusive] has no end: `endMs` is [Long.MAX_VALUE],
         * the "no bound" value, so every later instant is inside. A [lastInclusive] before [first] gives an
         * empty window, not an error.
         *
         * This is the one place a calendar date becomes epoch milliseconds (budget periods and
         * [TransactionFilter.window] both use it).
         *
         * @throws java.time.DateTimeException if a date is so extreme that the instant does not exist;
         *   callers keep dates within years 1 to 9999 and cannot reach it.
         * @throws ArithmeticException if a date is so extreme that its epoch milliseconds overflow.
         */
        fun ofDates(
            first: LocalDate,
            lastInclusive: LocalDate?,
            zone: ZoneId,
        ): TimeWindow =
            TimeWindow(
                first.startMs(zone),
                lastInclusive?.plusDays(1)?.startMs(zone) ?: Long.MAX_VALUE,
            )

        private fun LocalDate.startMs(zone: ZoneId): Long = atStartOfDay(zone).toInstant().toEpochMilli()
    }
}
