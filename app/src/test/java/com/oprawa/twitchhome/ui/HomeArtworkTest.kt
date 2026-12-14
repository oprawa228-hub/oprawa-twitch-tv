package com.oprawa.twitchhome.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeArtworkTest {
    private fun requested(focus: Int, visible: Set<Int> = emptySet()) =
        (0..4).filter { needsHomeArtwork(it, focus, it in visible) }

    @Test fun initialHeroOnlyLoadsTheFirstShelf() {
        assertEquals(listOf(0), requested(-1))
    }

    @Test fun dpadPreparesTheNextShelfIncludingOnFocusRestoration() {
        assertEquals(listOf(0, 1), requested(0))
        assertEquals(listOf(0, 1, 2, 3), requested(2))
    }

    @Test fun scrollCanRevealRowsWithoutFocus() {
        assertEquals(listOf(0, 3, 4), requested(-1, setOf(3, 4)))
    }

    @Test fun firstScrollDoesNotLoadTheWholeArchive() {
        assertEquals(listOf(0, 1, 2), requested(1, setOf(1, 2)))
    }
}
