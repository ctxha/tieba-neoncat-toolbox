package com.tiebatoolbox.android.xgif.core

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class H264RoundTripTests {
    @Test fun preserveNativeCadenceBelowTheFpsCap() {
        val timing = GifTiming(200, 20, longArrayOf(0, 70000, 130000))
        assertEquals(3, timing.count)
        assertEquals(listOf(7, 6, 7), (0..2).map { timing.delay(it) })
    }

    // Nine synthetic gray levels. H.264 decoder output is padded to 352 rows
    // and has B pictures in non-display order. No Android media service is present.
    @Test fun convertRealMp4InDisplayOrder() = runBlocking {
        val dir = File("build/gif-tests").also { it.mkdirs() }
        val input = File(dir, "gray-ramp.mp4")
        val result = File(dir, "gray-ramp.gif")
        requireNotNull(javaClass.getResourceAsStream("/gray-ramp.mp4")).use { stream ->
            input.outputStream().use { stream.copyTo(it) }
        }
        var progress = 0
        AndroidGifConverter.convertMp4ToGif(input, result, XGifQuality.ORIGINAL) { n, total ->
            assertEquals(9, total)
            assertEquals(++progress, n)
        }
        assertEquals(9, progress)
        val clip = File(dir, "gray-clip.gif")
        var count = 0
        AndroidGifConverter.convertMp4ToGif(input, clip, XGifQuality.ORIGINAL, VideoClip(300, 200)) { n, total ->
            assertEquals(4, total)
            assertEquals(++count, n)
        }
        assertEquals(4, count)
        val clipped = clip.readBytes()
        // Four samples at 20 fps become two distinct 100 ms frames after deduplication.
        var offset = 13 + 768 + 19
        repeat(2) {
            assertEquals(0x21, clipped[offset].toInt())
            assertEquals(10, clipped[offset + 4].toInt())
            offset += 8
            assertEquals(0x2c, clipped[offset].toInt())
            val hasPalette = clipped[offset + 9].toInt() and 128 != 0
            offset += 11 + if (hasPalette) 768 else 0
            while (clipped[offset].toInt() != 0) offset += 1 + (clipped[offset].toInt() and 255)
            offset++
        }
        assertEquals(clipped.lastIndex, offset)
        assertEquals(0x3b, clipped.last().toInt())
        val bytes = result.readBytes()
        fun byte(at: Int) = bytes[at].toInt() and 255
        fun word(at: Int) = byte(at) or (byte(at + 1) shl 8)
        assertEquals(480, word(6))
        assertEquals(346, word(8))
        var at = 13 + 768 + 19 // Global palette and loop extension.
        var previous = -1
        repeat(9) { frame ->
            assertEquals(0x21, byte(at))
            assertEquals(10, word(at + 4))
            at += 8
            assertEquals(0x2c, byte(at))
            val local = byte(at + 9) and 128 != 0
            at += 10
            val palette = if (local) at else 13
            if (local) at += 768
            // With an 8-bit palette the first two 9-bit codes are clear, pixel.
            assertEquals(8, byte(at++))
            assertTrue(byte(at) >= 3)
            assertEquals(256, word(at + 1) and 511)
            val pixel = (word(at + 2) shr 1) and 511
            assertTrue(pixel in 0..255)
            val level = byte(palette + 3 * pixel)
            assertTrue("incorrect display order at $frame", level > previous)
            if (frame == 3) {
                // The selected fourth frame is the GIF's first, with its own global palette.
                val firstCode = 13 + 768 + 19 + 8 + 10 + 3
                val index = ((clipped[firstCode].toInt() and 255) shr 1) or
                    ((clipped[firstCode + 1].toInt() and 1) shl 7)
                assertEquals(level, clipped[13 + index * 3].toInt() and 255)
            }
            previous = level
            while (byte(at) > 0) at += byte(at) + 1
            at++
        }
        assertEquals(0x3b, byte(at))
    }
}
