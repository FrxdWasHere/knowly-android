package io.github.frxdwashere.knowly.core.designsystem

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Card layer gating: the default Paper & Ink card keeps its press
 * layer and sheet shadow exactly; layers are dropped only where
 * they cannot change a pixel (non-clickable, Potato/reduced-motion
 * stillness, dark/Quiet/Outline/Flat flatness), and the disabled
 * alpha layer exists only while disabled.
 */
class CardLayerTest {

    private val normal = KnowlyMotionPolicy()
    private val potato = KnowlyMotionPolicy(potato = true)
    private val reducedMotion = KnowlyMotionPolicy(reducedMotion = true)

    private fun layers(
        variant: KnowlyCardVariant = KnowlyCardVariant.Sheet,
        elevation: KnowlyElevation = KnowlyElevation.Sheet,
        clickable: Boolean = true,
        motion: KnowlyMotionPolicy = normal,
        isDark: Boolean = false,
    ) = knowlyCardLayers(variant, elevation, clickable, motion, isDark)

    @Test fun defaultClickableSheetKeepsPressAndShadow() {
        val plan = layers()
        assertTrue("press-settle layer retained", plan.pressLayer)
        assertEquals(KnowlyElevation.Sheet.lightDp, plan.shadowElevation)
    }

    @Test fun nonClickableCardHasNoPressLayerButKeepsShadow() {
        val plan = layers(clickable = false)
        assertFalse(plan.pressLayer)
        assertEquals(KnowlyElevation.Sheet.lightDp, plan.shadowElevation)
    }

    @Test fun potatoFlattensShadowAndStillsPress() {
        val plan = layers(motion = potato)
        assertFalse(plan.pressLayer)
        assertEquals(0.dp, plan.shadowElevation)
    }

    @Test fun reducedMotionStillsPressButKeepsShadow() {
        val plan = layers(motion = reducedMotion)
        assertFalse(plan.pressLayer)
        assertEquals(KnowlyElevation.Sheet.lightDp, plan.shadowElevation)
    }

    @Test fun darkSheetIsFlat() {
        assertEquals(0.dp, layers(isDark = true).shadowElevation)
        // Float/overlay keep their deep falloff in dark.
        assertEquals(
            KnowlyElevation.Float.darkDp,
            layers(elevation = KnowlyElevation.Float, isDark = true)
                .shadowElevation,
        )
    }

    @Test fun flatVariantNeverShadowsButStillPresses() {
        // List rows: no per-item shadow layer in any mode, press
        // settle retained while motion is on.
        for (motion in listOf(normal, potato, reducedMotion)) {
            for (dark in listOf(false, true)) {
                assertEquals(
                    0.dp,
                    layers(
                        variant = KnowlyCardVariant.Flat,
                        elevation = KnowlyElevation.Overlay,
                        motion = motion,
                        isDark = dark,
                    ).shadowElevation,
                )
            }
        }
        assertTrue(layers(variant = KnowlyCardVariant.Flat).pressLayer)
        assertFalse(
            layers(variant = KnowlyCardVariant.Flat, motion = potato)
                .pressLayer,
        )
    }

    @Test fun quietAndOutlineNeverShadow() {
        for (variant in listOf(
            KnowlyCardVariant.Quiet,
            KnowlyCardVariant.Outline,
        )) {
            assertEquals(
                0.dp,
                layers(
                    variant = variant,
                    elevation = KnowlyElevation.Overlay,
                ).shadowElevation,
            )
        }
    }

    @Test fun explicitNoneElevationIsFlat() {
        assertEquals(
            0.dp,
            layers(elevation = KnowlyElevation.None).shadowElevation,
        )
        assertEquals(
            KnowlyElevation.Lift.lightDp,
            layers(elevation = KnowlyElevation.Lift).shadowElevation,
        )
    }

    @Test fun disabledAlphaLayerOnlyWhileDisabled() {
        assertFalse(knowlyDisabledAlphaNeeded(enabled = true))
        assertTrue(knowlyDisabledAlphaNeeded(enabled = false))
    }
}
