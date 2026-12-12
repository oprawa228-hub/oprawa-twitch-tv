package com.oprawa.twitchhome.data

import org.junit.Assert.assertEquals
import org.junit.Test

class RecentSearchesTest {
    @Test fun normalizesSpacesAndCanonicalUnicodeWithoutChangingCase() {
        assertEquals("Игра Ёж 🎮", RecentSearches.normalize("  Игра\t\nЕ\u0308ж\u00a0\u2003🎮\u3000"))
        assertEquals("", RecentSearches.normalize("\t\r\n\u00a0\u0085\u2003"))
    }

    @Test fun truncationKeepsAnEntireSupplementaryCharacter() {
        val prefix = "я".repeat(99)
        assertEquals(prefix + "🎮", RecentSearches.normalize(prefix + "🎮 ещё"))
        assertEquals("🦊".repeat(100), RecentSearches.normalize("🦊".repeat(101)))
    }

    @Test fun whitespaceAtTheLimitCannotLeaveATrailingSpace() {
        val prefix = "a".repeat(99)
        assertEquals(prefix, RecentSearches.normalize("$prefix    z"))
        assertEquals("q".repeat(100), RecentSearches.normalize(" ".repeat(200) + "q".repeat(101)))
    }

    @Test fun ignoresMalformedSurrogatesAndControlCharacters() {
        assertEquals("cat 🐾", RecentSearches.normalize("c\uD800a\u0000t\uDC00 🐾"))
        assertEquals("", RecentSearches.normalize("\u0000\uD801"))
    }
}
