package com.tiebatoolbox.android.xgif.core

import java.io.IOException

/** Absolute source offsets. The output GIF's timeline always starts at zero. */
data class VideoClip(val startMs: Long, val lengthMs: Long) {
    init {
        require(startMs in 0 until 144_000_000L && lengthMs in 100..30_000L)
    }

    val suffix get() = "_${startMs}ms_${lengthMs}ms"

    companion object {
        private val seconds = Regex("""[0-9]{1,6}(?:[.,][0-9]{1,2})?""")
        fun parse(start: String, length: String): VideoClip? {
            fun millis(value: String) = value.replace(',', '.').toBigDecimal().movePointRight(3).longValueExact()
            if (!seconds.matches(start) || !seconds.matches(length)) return null
            val from = millis(start)
            val span = millis(length)
            return if (from < 144_000_000 && span in 100..30_000) VideoClip(from, span) else null
        }
    }
}

internal fun clipTiming(sourceMs: Long, fps: Int, clip: VideoClip?): GifTiming {
    if (clip == null) return GifTiming(sourceMs, fps)
    val available = sourceMs - clip.startMs
    if (available < 100) throw ClipRangeException(sourceMs)
    return GifTiming(minOf(available, clip.lengthMs), fps, startMs = clip.startMs)
}

internal class ClipRangeException(ms: Long) :
    IOException("视频约 ${ms / 1000.0} 秒，请将起点调早，至少留出 0.1 秒。")
