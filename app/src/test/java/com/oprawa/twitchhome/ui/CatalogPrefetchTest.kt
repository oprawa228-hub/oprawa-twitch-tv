package com.oprawa.twitchhome.ui

import org.junit.Assert.*
import org.junit.Test

class CatalogPrefetchTest {
    @Test fun queuedStepPreservesColumnAndClampsOnlyOnPartialRows() {
        assertNull(pendingRowTarget(29, 30, 3))
        assertEquals(32, pendingRowTarget(29, 60, 3))
        assertEquals(30, pendingRowTarget(29, 31, 3))
        assertEquals(30, pendingRowTarget(27, 38, 3))
        assertEquals(32, pendingRowTarget(27, 42, 5))
        assertNull(pendingRowTarget(-1, 25, 4))
        assertNull(pendingRowTarget(13, 10, 4))
    }

    @Test fun keepOneRowOnlyAndAvoidDuplicateOrEmptyImages() {
        val images = (0..20).map { "https://image.invalid/$it" }
        assertEquals(images.subList(6, 9), nextPosterRow(images, 5, 3))
        assertTrue(nextPosterRow(images, 20, 3).isEmpty())
        assertTrue(nextPosterRow(images, -1, 2).isEmpty())
        assertEquals(5, nextPosterRow(images, 5, 1000).size)
        assertEquals(listOf(images[1]), nextPosterRow(listOf("", images[1], "", images[1], images[3]), 0, 3))
    }
}
