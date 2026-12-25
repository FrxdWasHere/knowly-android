package io.github.frxdwashere.knowly.core.designsystem

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * QA-WAVE3 item 12: horizontal chip rows at 200% text / Filipino
 * label lengths. A chip inside a horizontal-scroll row is
 * measured with infinite width, so its label must be capped or
 * it never wraps and can exceed the viewport (longest Filipino
 * notebook label ~24 mono chars at 13sp/200% is ~375dp).
 */
class ChipLayoutTest {

    @Test
    fun chipLabelCapFitsSmallestViewportWithPaddingAndIcon() {
        // 320dp smallest common viewport; chip adds 10dp padding
        // per side and up to ~20dp for an icon/swatch + spacer.
        val widestChip = KnowlyChipLabelMaxWidth + 20.dp + 20.dp
        assertTrue(
            "widest chip $widestChip exceeds 320dp viewport",
            widestChip <= 320.dp,
        )
    }

    @Test
    fun chipLabelCapStillFitsNormalLabelsOnOneLine() {
        // At 100% text 13sp mono advances ~7.8dp/char, so the cap
        // keeps ~33-char labels on one line; only genuinely long
        // or 200%-scaled labels wrap.
        assertTrue(KnowlyChipLabelMaxWidth >= 250.dp)
    }
}
