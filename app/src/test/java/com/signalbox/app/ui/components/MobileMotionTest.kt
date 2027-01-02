package com.signalbox.app.ui.components

import androidx.compose.ui.graphics.TransformOrigin
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MobileMotionTest {
    @Test
    fun sheetResistanceIsSymmetricAndLevelsOffAtBothEdges() {
        val offsets = (0..100).map { resistedPull(it.toFloat(), 16f) }
        assertEquals(0f, offsets.first())
        assertTrue(offsets.last() < 16f)
        assertTrue(offsets.zipWithNext().all { (a, b) -> b > a })
        assertTrue(offsets[1] - offsets[0] > offsets[100] - offsets[99])
        assertEquals(-offsets.last(), resistedPull(-100f, 16f))
    }

    @Test
    fun bridgeFormsBeforeTheCirclesTouch() {
        assertTrue(innerEdge(halfSeparation(0f) / GlassRadius) > 0f)
        val approaching = halfSeparation(0.4f)
        assertTrue(approaching > GlassRadius)
        assertEquals(0f, innerEdge(approaching / GlassRadius))
        assertEquals(0f, innerEdge(halfSeparation(1f) / GlassRadius))
    }

    @Test
    fun onlyAFreshTouchMovesThePivot() {
        val input = TapOrigin()
        assertEquals(TransformOrigin.Center, input.recent(0))
        input.record(0.86f, 0.93f, 1200)
        assertEquals(TransformOrigin(0.86f, 0.93f), input.recent(1250))
        assertEquals(TransformOrigin.Center, input.recent(1800))
        input.record(-0.5f, 1.1f, 2000)
        assertEquals(TransformOrigin(0f, 1f), input.recent(2000))
    }

    @Test
    fun allEntrancesGrowAndSettleAfterASingleSmallRebound() {
        for (start in listOf(0.24f, 0.35f, 0.54f)) {
            val scale = (0..1000).map { pageScale(SingleRebound.transform(it / 1000f), start) }
            val peak = scale.indexOf(scale.max())
            assertEquals(start, scale.first())
            assertTrue(scale[peak] in 1.01f..1.02f)
            assertTrue(scale.take(peak + 1).zipWithNext().all { (a, b) -> a <= b })
            assertTrue(scale.drop(peak).zipWithNext().all { (a, b) -> a >= b })
            assertEquals(1f, scale.last())
        }
    }
}
