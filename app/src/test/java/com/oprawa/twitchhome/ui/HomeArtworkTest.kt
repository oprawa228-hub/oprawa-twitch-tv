package com.oprawa.twitchhome.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeArtworkTest {
    private fun requested(focus: Int, scrolled: Boolean = false) =
        (0..4).filter { needsHomeArtwork(it, focus, scrolled) }

    @Test fun initialHeroOnlyLoadsTheFirstShelf() {
        assertEquals(listOf(0), requested(-1))
    }

    @Test fun dpadPreparesTheNextShelfIncludingOnFocusRestoration() {
        assertEquals(listOf(0, 1), requested(0))
        assertEquals(listOf(0, 1, 2, 3), requested(2))
    }

    @Test fun scrollCanRevealRowsWithoutFocus() {
        assertEquals((0..4).toList(), requested(-1, scrolled = true))
    }
}
