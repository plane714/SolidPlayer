package com.solidplayer.ui.theme

import androidx.compose.animation.core.SpringSpec
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpressiveThemeTokensTest {

    @Test
    fun motionTokensMatchOfficialExpressivePhysics() {
        val motion = ExpressiveMotion

        val defaultSpatial = motion.defaultSpatialSpec<Float>() as SpringSpec<Float>
        val fastSpatial = motion.fastSpatialSpec<Float>() as SpringSpec<Float>
        val slowSpatial = motion.slowSpatialSpec<Float>() as SpringSpec<Float>

        assertEquals(0.8f, defaultSpatial.dampingRatio, 0f)
        assertEquals(380f, defaultSpatial.stiffness, 0f)
        assertEquals(0.6f, fastSpatial.dampingRatio, 0f)
        assertEquals(800f, fastSpatial.stiffness, 0f)
        assertEquals(0.8f, slowSpatial.dampingRatio, 0f)
        assertEquals(200f, slowSpatial.stiffness, 0f)

        assertTrue(fastSpatial.stiffness > defaultSpatial.stiffness)
        assertTrue(defaultSpatial.stiffness > slowSpatial.stiffness)

        val defaultEffects = motion.defaultEffectsSpec<Float>() as SpringSpec<Float>
        val fastEffects = motion.fastEffectsSpec<Float>() as SpringSpec<Float>
        val slowEffects = motion.slowEffectsSpec<Float>() as SpringSpec<Float>

        // Effects springs are critically damped (1.0f) so alpha/color animations never overshoot
        assertEquals(1.0f, defaultEffects.dampingRatio, 0f)
        assertEquals(1600f, defaultEffects.stiffness, 0f)
        assertEquals(1.0f, fastEffects.dampingRatio, 0f)
        assertEquals(3800f, fastEffects.stiffness, 0f)
        assertEquals(1.0f, slowEffects.dampingRatio, 0f)
        assertEquals(800f, slowEffects.stiffness, 0f)

        assertTrue(fastEffects.stiffness > defaultEffects.stiffness)
        assertTrue(defaultEffects.stiffness > slowEffects.stiffness)
    }

    @Test
    fun noOvershootSpatialSpecIsCriticallyDampedAtDefaultStiffness() {
        val spec = ExpressiveMotion.noOvershootSpatialSpec<IntOffset>() as SpringSpec<IntOffset>
        assertEquals(SolidPlayerMotion.NO_OVERSHOOT_SPATIAL_DAMPING, spec.dampingRatio, 0f)
        assertEquals(1.0f, spec.dampingRatio, 0f)
        assertEquals(SolidPlayerMotion.DEFAULT_SPATIAL_STIFFNESS, spec.stiffness, 0f)
    }

    @Test
    fun groupedItemSelectsExpectedCornerShapes() {
        val shapes = SolidPlayerExpressiveShapes

        assertEquals(shapes.groupedSingle, shapes.groupedItem(index = 0, count = 1))

        assertEquals(shapes.groupedTop, shapes.groupedItem(index = 0, count = 2))
        assertEquals(shapes.groupedBottom, shapes.groupedItem(index = 1, count = 2))

        assertEquals(shapes.groupedTop, shapes.groupedItem(index = 0, count = 4))
        assertEquals(shapes.groupedMiddle, shapes.groupedItem(index = 1, count = 4))
        assertEquals(shapes.groupedMiddle, shapes.groupedItem(index = 2, count = 4))
        assertEquals(shapes.groupedBottom, shapes.groupedItem(index = 3, count = 4))
    }

    @Test(expected = IllegalArgumentException::class)
    fun groupedItemRejectsZeroCount() {
        SolidPlayerExpressiveShapes.groupedItem(index = 0, count = 0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun groupedItemRejectsOutOfBoundsIndex() {
        SolidPlayerExpressiveShapes.groupedItem(index = 3, count = 3)
    }

    @Test
    fun emphasizedTypographyPreservesMetricsAndUpgradesWeights() {
        val base = SolidPlayerTypography
        val emphasized = SolidPlayerExpressiveTypography

        val pairs = listOf(
            Triple(base.displayLarge, emphasized.displayLargeEmphasized, FontWeight.Medium),
            Triple(base.displayMedium, emphasized.displayMediumEmphasized, FontWeight.Medium),
            Triple(base.displaySmall, emphasized.displaySmallEmphasized, FontWeight.Medium),
            Triple(base.headlineLarge, emphasized.headlineLargeEmphasized, FontWeight.Medium),
            Triple(base.headlineMedium, emphasized.headlineMediumEmphasized, FontWeight.Medium),
            Triple(base.headlineSmall, emphasized.headlineSmallEmphasized, FontWeight.Medium),
            Triple(base.titleLarge, emphasized.titleLargeEmphasized, FontWeight.Medium),
            Triple(base.titleMedium, emphasized.titleMediumEmphasized, FontWeight.Bold),
            Triple(base.titleSmall, emphasized.titleSmallEmphasized, FontWeight.Bold),
            Triple(base.bodyLarge, emphasized.bodyLargeEmphasized, FontWeight.Medium),
            Triple(base.bodyMedium, emphasized.bodyMediumEmphasized, FontWeight.Medium),
            Triple(base.bodySmall, emphasized.bodySmallEmphasized, FontWeight.Medium),
            Triple(base.labelLarge, emphasized.labelLargeEmphasized, FontWeight.Bold),
            Triple(base.labelMedium, emphasized.labelMediumEmphasized, FontWeight.Bold),
            Triple(base.labelSmall, emphasized.labelSmallEmphasized, FontWeight.Bold),
        )

        pairs.forEach { (standard, emp, expectedWeight) ->
            assertEquals(standard.fontSize, emp.fontSize)
            assertEquals(standard.lineHeight, emp.lineHeight)
            assertEquals(standard.letterSpacing, emp.letterSpacing)
            assertEquals(expectedWeight, emp.fontWeight)
        }
    }
}
