package com.tiebatoolbox.android.xgif.core

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class VideoFramesTests {
    @Test fun missingOrZeroMetadataUsesOneCompleteTrackPair() {
        val metadata = VideoInfo(VideoSize.valid(0, 240), 4730)
        val track = VideoInfo(VideoSize.valid(426, 240), null)
        assertEquals(VideoSize(426, 240), metadata.displaySize(track) { error("unexpected seek") })
        assertEquals(4730L, metadata.durationOr(track))
        assertNull(VideoSize.valid(12, null))
        assertNull(VideoSize.valid(-1, 12))
    }

    @Test fun actualBitmapIsNotRotatedTwice() {
        val metadata = VideoInfo(null, 0, 90)
        val track = VideoInfo(null, 1930)
        assertEquals(VideoSize(240, 426), metadata.displaySize(track) { VideoSize(240, 426) })
        assertEquals(1930L, metadata.durationOr(track))
        assertEquals(VideoSize(496, 496), metadata.displaySize(track) { VideoSize(496, 496) })
    }

    @Test fun rotationAndLimitsAreAppliedBeforeAllocation() {
        val info = VideoInfo(null, null)
        val raw = VideoInfo(VideoSize(3840, 2160), 1000, 270)
        assertEquals(VideoSize(480, 853), info.displaySize(raw) { null }.fit(480))
        assertEquals(VideoSize(192, 1920), VideoSize(300, 3000).fit(960))
        assertEquals(VideoSize(426, 240), VideoSize(426, 240).fit(960))
    }

    @Test(expected = IOException::class) fun noVideoIsAnError() {
        val empty = VideoInfo(null, null)
        empty.displaySize(empty) { null }
    }

    @Test fun interleavedChromaWithCropAndRotation() {
        val y = byteArrayOf(0, 0, 16, 235.toByte(), 0, 0, 0, 0, 235.toByte(), 16, 0, 0)
        val uv = byteArrayOf(0, 0, 128.toByte(), 128.toByte())
        val planes = listOf(Plane420(ByteBuffer.wrap(y), 6, 1),
            Plane420(ByteBuffer.wrap(uv), 4, 2), Plane420(ByteBuffer.wrap(uv, 1, 3), 4, 2))
        val pixels = IntArray(4)
        readYuv420(planes, 2, 0, VideoSize(2, 2), 90, VideoSize(2, 2), pixels)
        assertArrayEquals(intArrayOf(-1, -16777216, -16777216, -1), pixels)
    }

    @Test fun reusableBufferMergesIdenticalFramesAndPreservesDuration() {
        val out = ByteArrayOutputStream()
        val frames = GifFrames(out, VideoSize(12, 12), GifTiming(300, 10))
        val pixels = IntArray(144)
        frames.accept(pixels)
        frames.accept(pixels)
        pixels.fill(-1)
        frames.accept(pixels)
        frames.finish()
        val data = out.toByteArray()
        val first = 13 + 768 + 19
        assertEquals(20, data[first + 4].toInt())
        var next = first + 8 + 10 + 1
        while (data[next].toInt() != 0) next += 1 + (data[next].toInt() and 255)
        assertEquals(10, data[next + 5].toInt())
        assertEquals(0x3b, data.last().toInt())
    }
}
