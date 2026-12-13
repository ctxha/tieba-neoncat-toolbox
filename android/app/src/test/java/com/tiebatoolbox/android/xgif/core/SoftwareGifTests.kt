package com.tiebatoolbox.android.xgif.core

import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class SoftwareGifTests {
    @Test fun bFramesArePresentedByTimeAndRepeatedAtHigherFps() {
        val pts = longArrayOf(0, 300, 100, 200, 700, 500, 400, 600, 800).map { it * 1000L }.toLongArray()
        val order = intArrayOf(0, 2, 3, 1, 6, 5, 7, 4, 8)
        assertArrayEquals(order, presentationPlan(pts, GifTiming(900, 10)))
        assertArrayEquals(IntArray(18) { order[it/2] }, presentationPlan(pts, GifTiming(900, 20)))
    }

    @Test fun nonZeroStartAndFrameLimit() {
        val pts = LongArray(600) { 5_000_000L + it * 50000L }
        val plan = presentationPlan(pts, GifTiming(30000, 20))
        assertEquals(220, plan.size)
        assertEquals(0, plan.first())
        assertTrue(plan.last() in 596..599)
    }

    @Test fun signedPlanesAreCenteredAndCropped() {
        fun plane(data: ByteArray, stride: Int) = Plane420(ByteBuffer.wrap(data), stride, 1, signed = true)
        val y = plane(byteArrayOf(-112, 107, 0, 0, 107, -112, 0, 0), 4)
        val c = plane(byteArrayOf(0, 0), 2)
        val pixels = IntArray(4)
        readYuv420(listOf(y,c,c), 0, 0, VideoSize(2,2), 0, VideoSize(2,2), pixels)
        assertArrayEquals(intArrayOf(-16777216, -1, -1, -16777216), pixels)
    }
}
