package net.jejer.hipda.ui.designsystem.motion

import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class HiMotionTokensTest {

    @Test
    fun springTokens_matchProductDesignSection62() {
        assertSpring(HiMotion.spatialFast<Float>(), expectedDamping = 0.9f, expectedStiffness = 1400f)
        assertSpring(HiMotion.spatialDefault<Float>(), expectedDamping = 0.9f, expectedStiffness = 700f)
        assertSpring(HiMotion.spatialSlow<Float>(), expectedDamping = 0.9f, expectedStiffness = 300f)
        assertSpring(HiMotion.spatialSnap<Float>(), expectedDamping = 0.85f, expectedStiffness = 1400f)

        assertSpring(HiMotion.effectsFast<Float>(), expectedDamping = 1.0f, expectedStiffness = 3800f)
        assertSpring(HiMotion.effectsDefault<Float>(), expectedDamping = 1.0f, expectedStiffness = 1600f)
        assertSpring(HiMotion.effectsSlow<Float>(), expectedDamping = 1.0f, expectedStiffness = 800f)

        assertSpring(HiMotion.liquidLensPosition<Float>(), expectedDamping = 1.0f, expectedStiffness = 1000f)
        assertSpring(HiMotion.liquidLensVelocity<Float>(), expectedDamping = 0.5f, expectedStiffness = 300f)
        assertSpring(HiMotion.liquidLensPress<Float>(), expectedDamping = 1.0f, expectedStiffness = 1000f)
        assertSpring(HiMotion.liquidLensScaleX<Float>(), expectedDamping = 0.6f, expectedStiffness = 250f)
        assertSpring(HiMotion.liquidLensScaleY<Float>(), expectedDamping = 0.7f, expectedStiffness = 250f)
    }

    @Test
    fun exitToken_doublesStiffnessAndForcesCriticalDampingWithoutOvershoot() {
        val pairs = listOf(
            HiMotion.spatialFast<Float>() to 2800f,
            HiMotion.spatialDefault<Float>() to 1400f,
            HiMotion.spatialSlow<Float>() to 600f,
            HiMotion.spatialSnap<Float>() to 2800f,
            HiMotion.effectsFast<Float>() to 7600f,
            HiMotion.effectsDefault<Float>() to 3200f,
            HiMotion.effectsSlow<Float>() to 1600f,
        )
        pairs.forEach { (enter, expectedExitStiffness) ->
            val exitSpec = HiMotion.exit(enter)
            assertSpring(exitSpec, expectedDamping = 1.0f, expectedStiffness = expectedExitStiffness)
        }

        val withAutoThreshold = HiMotion.spatialDefault<IntOffset>()
        val exitWithThreshold = HiMotion.exit(withAutoThreshold)
        assertEquals(IntOffset.VisibilityThreshold, exitWithThreshold.visibilityThreshold)
        assertSpring(exitWithThreshold, expectedDamping = 1.0f, expectedStiffness = 1400f)
    }

    @Test
    fun springTokens_autoFillDefaultVisibilityThresholdsAndPreserveExplicitOverride() {
        val floatSpec: SpringSpec<Float> = HiMotion.spatialFast()
        val colorSpec: SpringSpec<Color> = HiMotion.effectsSlow()
        val dpSpec: SpringSpec<Dp> = HiMotion.spatialDefault()
        val dpOffsetSpec: SpringSpec<DpOffset> = HiMotion.spatialDefault()
        val offsetSpec: SpringSpec<Offset> = HiMotion.spatialSlow()
        val sizeSpec: SpringSpec<Size> = HiMotion.spatialSlow()
        val rectSpec: SpringSpec<Rect> = HiMotion.spatialDefault()
        val intOffsetSpec: SpringSpec<IntOffset> = HiMotion.spatialSnap()
        val intSizeSpec: SpringSpec<IntSize> = HiMotion.spatialDefault()
        val intSpec: SpringSpec<Int> = HiMotion.spatialFast()
        val explicitDpSpec: SpringSpec<Dp> = HiMotion.spatialDefault(visibilityThreshold = 2.dp)

        assertNull(floatSpec.visibilityThreshold)
        assertNull(colorSpec.visibilityThreshold)
        assertEquals(1400f, floatSpec.stiffness, 0.001f)
        assertEquals(800f, colorSpec.stiffness, 0.001f)
        assertEquals(Dp.VisibilityThreshold, dpSpec.visibilityThreshold)
        assertEquals(DpOffset.VisibilityThreshold, dpOffsetSpec.visibilityThreshold)
        assertEquals(Offset.VisibilityThreshold, offsetSpec.visibilityThreshold)
        assertEquals(Size.VisibilityThreshold, sizeSpec.visibilityThreshold)
        assertEquals(Rect.VisibilityThreshold, rectSpec.visibilityThreshold)
        assertEquals(IntOffset.VisibilityThreshold, intOffsetSpec.visibilityThreshold)
        assertEquals(IntSize.VisibilityThreshold, intSizeSpec.visibilityThreshold)
        assertEquals(Int.VisibilityThreshold, intSpec.visibilityThreshold)
        assertEquals(2.dp, explicitDpSpec.visibilityThreshold)
        assertSame(dpSpec, HiMotion.spatialDefault<Dp>())
    }

    @Test
    fun periodicAndTimingTokens_matchProductDesignSection62() {
        assertEquals(1000, HiMotion.spinnerPeriodMillis)
        assertEquals(1500, HiMotion.skeletonPeriodMillis)
        assertEquals(150L, HiMotion.loadingShowDelay)
        assertEquals(250L, HiMotion.loadingMinShow)
        assertEquals(1000L, HiMotion.highlightHold)

        val spinnerVector = HiMotion.spinnerPeriod<Float>().vectorize(Float.VectorConverter)
        assertEquals(1000, spinnerVector.durationMillis)
        assertEquals(0, spinnerVector.delayMillis)
        val start = AnimationVector1D(0f)
        val end = AnimationVector1D(1f)
        val zeroVel = AnimationVector1D(0f)
        // spinnerPeriod 必须是线性（LinearEasing）
        assertEquals(0.25f, spinnerVector.getValueFromNanos(250_000_000L, start, end, zeroVel).value, 0.001f)
        assertEquals(0.50f, spinnerVector.getValueFromNanos(500_000_000L, start, end, zeroVel).value, 0.001f)
        assertEquals(0.75f, spinnerVector.getValueFromNanos(750_000_000L, start, end, zeroVel).value, 0.001f)

        val skeletonVector = HiMotion.skeletonPeriod<Float>().vectorize(Float.VectorConverter)
        assertEquals(1500, skeletonVector.durationMillis)
        assertEquals(0, skeletonVector.delayMillis)

        val spinnerRepeatable = HiMotion.spinnerRepeatable<Float>()
        assertEquals(RepeatMode.Restart, spinnerRepeatable.repeatMode)
        assertEquals(1000, spinnerRepeatable.animation.vectorize(Float.VectorConverter).durationMillis)

        // skeletonRepeatable 采用 Reverse 往返，单程 750ms，完整呼吸周期严格为 1500ms
        val skeletonRepeatable = HiMotion.skeletonRepeatable<Float>()
        assertEquals(RepeatMode.Reverse, skeletonRepeatable.repeatMode)
        val singleLegMillis = skeletonRepeatable.animation.vectorize(Float.VectorConverter).durationMillis
        assertEquals(750, singleLegMillis)
        assertEquals(HiMotion.skeletonPeriodMillis, singleLegMillis * 2)
    }

    @Test
    fun motionScheme_delegatesToSixStandardHiMotionTokens() {
        val scheme = HiMotion.motionScheme
        assertSame(HiMotion.spatialFast<Float>(), scheme.fastSpatialSpec<Float>())
        assertSame(HiMotion.spatialDefault<Float>(), scheme.defaultSpatialSpec<Float>())
        assertSame(HiMotion.spatialSlow<Float>(), scheme.slowSpatialSpec<Float>())
        assertSame(HiMotion.effectsFast<Float>(), scheme.fastEffectsSpec<Float>())
        assertSame(HiMotion.effectsDefault<Float>(), scheme.defaultEffectsSpec<Float>())
        assertSame(HiMotion.effectsSlow<Float>(), scheme.slowEffectsSpec<Float>())
    }

    @Test
    fun transitionBuilders_constructEnterAndExitTransitions() {
        assertNotNull(hiFadeIn())
        assertNotNull(hiFadeOut())
        assertNotNull(hiSlideInHorizontally())
        assertNotNull(hiSlideOutHorizontally())
        assertNotNull(hiScaleIn())
        assertNotNull(hiScaleOut())
        assertNotNull(hiExpandVertically())
        assertNotNull(hiShrinkVertically())
    }

    private fun <T> assertSpring(
        spec: SpringSpec<T>,
        expectedDamping: Float,
        expectedStiffness: Float,
    ) {
        assertEquals(expectedDamping, spec.dampingRatio, 0.0001f)
        assertEquals(expectedStiffness, spec.stiffness, 0.0001f)
    }
}
