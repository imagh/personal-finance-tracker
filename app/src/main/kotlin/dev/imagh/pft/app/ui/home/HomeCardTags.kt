package dev.imagh.pft.app.ui.home

/** Test hooks: stable tags on the parts of a [HomeCardPager] (semantics only; they carry no meaning for users). */
internal object HomeCardTags {
    const val PAGER = "home-card-pager"
    const val INDICATOR = "home-card-indicator"

    /** The tag of page [index] (0 is "This month"). */
    fun page(index: Int): String = "home-card-page-$index"
}
