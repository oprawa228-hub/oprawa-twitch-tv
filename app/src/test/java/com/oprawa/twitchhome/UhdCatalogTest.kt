package com.oprawa.twitchhome

import org.junit.Assert.*
import org.junit.Test

class UhdCatalogTest {
    @Test fun streamer() = assertTrue(supportsUhdCatalog("kirkwood",320,1920,1080,3840,2160))
    @Test fun standardWindow() = assertFalse(supportsUhdCatalog("kirkwood",320,1920,1080,1920,1080))
    @Test fun nativeWindow() = assertFalse(supportsUhdCatalog("kirkwood",320,3840,2160,3840,2160))
    @Test fun otherHardware() = assertFalse(supportsUhdCatalog("other",320,1920,1080,3840,2160))
    @Test fun adjustedDensity() = assertFalse(supportsUhdCatalog("kirkwood",240,1920,1080,3840,2160))
}