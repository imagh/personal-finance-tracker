package dev.imagh.pft.budget.period

/**
 * How a budget's time is cut into periods (plan BD2).
 *
 * The three **repeating** types ([WEEKLY], [MONTHLY], [YEARLY]) follow one another for ever from the
 * schedule's anchor date. The two **single-period** types have exactly one period: [CUSTOM] (a fixed
 * range) and [NONE] (open-ended from the anchor).
 */
enum class PeriodType {
    /** Seven days from the anchor, so a Monday anchor gives Monday to Sunday. */
    WEEKLY,

    /** One calendar-month step from the anchor day; a missing day (31st, 29 Feb) starts on the month's last day. */
    MONTHLY,

    /** One 12-month step from the anchor day, so a 1 April anchor gives Indian financial years. */
    YEARLY,

    /** One range from the anchor to a custom end date. */
    CUSTOM,

    /** One period from the anchor with no end, for a budget that never resets. */
    NONE,
    ;

    /** True for [WEEKLY], [MONTHLY] and [YEARLY]: the types that have a period after this one. */
    val repeats: Boolean
        get() =
            when (this) {
                WEEKLY, MONTHLY, YEARLY -> true
                CUSTOM, NONE -> false
            }
}
