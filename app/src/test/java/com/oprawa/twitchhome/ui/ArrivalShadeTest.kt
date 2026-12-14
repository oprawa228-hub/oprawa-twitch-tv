package com.oprawa.twitchhome.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ArrivalShadeTest {
    @Test fun fadePreservesTheExistingOpacityAtEveryStep() {
        for (i in 0..100) {
            val progress = i / 100f
            assertEquals(.78f + .22f * progress, 1f - arrivalShade(progress), .00001f)
        }
    }

    @Test fun shadeDoesNotOvershootDuringInterruptedTransitions() {
        assertEquals(.22f, arrivalShade(-1f), .00001f)
        assertEquals(0f, arrivalShade(2f), .00001f)
    }
}
