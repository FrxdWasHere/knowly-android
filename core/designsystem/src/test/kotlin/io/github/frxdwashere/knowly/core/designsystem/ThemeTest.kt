package io.github.frxdwashere.knowly.core.designsystem

import org.junit.Assert.assertEquals
import org.junit.Test

class ThemeTest {
    @Test fun nightBackgroundIsExactToken() {
        // Dark containers must equal the background exactly (no grey boxes);
        // the scheme construction in Theme.kt uses this single token.
        assertEquals(0xFF151310L, (KnowlyColors.NightBackground.value shr 32).toLong())
    }
}
