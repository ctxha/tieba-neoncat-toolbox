package com.tiebatoolbox.android.xgif.core

import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer
import kotlin.math.roundToInt

internal data class VideoSize(val w: Int, val h: Int) {
    fun oriented(degrees: Int) = if (degrees == 90 || degrees == 270) VideoSize(h, w) else this
    fun fit(maxWidth: Int): VideoSize {
        val scale = minOf(1.0, maxWidth.toDouble() / w, 1920.0 / h)
        return VideoSize((w * scale).roundToInt().coerceAtLeast(1), (h * scale).roundToInt().coerceAtLeast(1))
    }
    companion object {
        fun valid(w: Int?, h: Int?) = if (w != null && h != null && w > 0 && h > 0) VideoSize(w, h) else null
    }
}

internal data class VideoInfo(val size: VideoSize?, val durationMs: Long?, val rotation: Int? = null) {
    fun durationOr(other: VideoInfo): Long {
        val duration = listOfNotNull(durationMs, other.durationMs).firstOrNull { it in 1..144000000 }
            ?: throw IOException("无法从 MP4 或视频轨道读取有效时长。")
        return duration.coerceAtLeast(100)
    }

    // Width and height must come from one source. A decoded Bitmap is already oriented.
    fun displaySize(track: VideoInfo, frame: () -> VideoSize?): VideoSize {
        val raw = size ?: track.size
        return raw?.oriented(rotation ?: track.rotation ?: 0) ?: frame()
            ?: throw IOException("未读到视频尺寸，且无法解码首帧。")
    }
}

/** One pending frame, shared by both Android decoders. The input buffer can be reused. */
internal class GifFrames(out: OutputStream, val size: VideoSize, val timing: GifTiming) {
    private val encoder = PureGif89aEncoder(out, size.w, size.h)
    private val previous = IntArray(size.w * size.h)
    private var delay = 0
    private var index = 0
    init { encoder.start() }
    fun accept(pixels: IntArray) {
        require(index < timing.count && pixels.size == previous.size)
        if (index == 0 || !pixels.contentEquals(previous)) {
            if (delay > 0) encoder.addFrame(previous, delay)
            pixels.copyInto(previous)
            delay = 0
        }
        delay += timing.delay(index++)
        while (delay >= 65535) {
            encoder.addFrame(previous, 65535)
            delay -= 65535
        }
    }
    fun finish() {
        if (index != timing.count) throw IOException("视频解码不完整。")
        if (delay > 0) encoder.addFrame(previous, delay)
        encoder.finish()
    }
}

internal class Plane420(private val bytes: ByteBuffer, private val rowStride: Int, private val pixelStride: Int, private val signed: Boolean = false) {
    private val start = bytes.position()
    fun read(x: Int, y: Int): Int {
        val value = bytes.get(start + y * rowStride + x * pixelStride).toInt()
        // JCodec stores unsigned samples offset by 128, Android supplies raw bytes.
        return if (signed) value + 128 else value and 255
    }
}

// Flexible YUV420 can have row padding and interleaved chroma. Sample directly into
// the bounded destination without allocating a full-resolution ARGB bitmap.
internal fun readYuv420(
    planes: List<Plane420>, left: Int, top: Int, source: VideoSize, rotation: Int,
    target: VideoSize, pixels: IntArray, fullRange: Boolean = false, bt709: Boolean = false
) {
    val (luma, blue, red) = planes
    val display = source.oriented(rotation)
    val cr = if (bt709) 403 else 359
    val cgU = if (bt709) 48 else 88
    val cgV = if (bt709) 120 else 183
    val cb = if (bt709) 475 else 454
    var k = 0
    for (ty in 0 until target.h) {
        val v = ((ty + 0.5) * display.h / target.h).toInt()
        for (tx in 0 until target.w) {
            val u = ((tx + 0.5) * display.w / target.w).toInt()
            val x = left + when (rotation) {
                90 -> v
                180 -> source.w - 1 - u
                270 -> source.w - 1 - v
                else -> u
            }
            val y = top + when (rotation) {
                90 -> source.h - 1 - u
                180 -> source.h - 1 - v
                270 -> u
                else -> v
            }
            val raw = luma.read(x, y)
            val Y = (if (fullRange) raw * 256 else (raw - 16) * 298) + 128
            val U = (blue.read(x / 2, y / 2) - 128) * (if (fullRange) 256 else 291) shr 8
            val V = (red.read(x / 2, y / 2) - 128) * (if (fullRange) 256 else 291) shr 8
            val r = ((Y + cr * V) shr 8).coerceIn(0, 255)
            val g = ((Y - cgU * U - cgV * V) shr 8).coerceIn(0, 255)
            val b = ((Y + cb * U) shr 8).coerceIn(0, 255)
            pixels[k++] = (255 shl 24) or (r shl 16) or (g shl 8) or b
        }
    }
}
