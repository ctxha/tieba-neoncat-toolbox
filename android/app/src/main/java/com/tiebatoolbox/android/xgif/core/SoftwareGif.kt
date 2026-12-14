package com.tiebatoolbox.android.xgif.core

import kotlinx.coroutines.ensureActive
import org.jcodec.api.specific.AVCMP4Adaptor
import org.jcodec.common.Codec
import org.jcodec.common.DemuxerTrackMeta.Orientation
import org.jcodec.common.SeekableDemuxerTrack
import org.jcodec.common.io.NIOUtils
import org.jcodec.common.model.ColorSpace
import org.jcodec.containers.mp4.demuxer.MP4Demuxer
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToLong

/** Input packets are in decoding order. B pictures can precede their reference in display order. */
internal fun presentationPlan(ptsUs: LongArray, timing: GifTiming): IntArray {
    require(ptsUs.isNotEmpty())
    val order = ptsUs.indices.sortedBy { ptsUs[it] }
    val zero = ptsUs[order.first()]
    var cursor = 0
    return IntArray(timing.count) { i ->
        val t = timing.sampleUs(i)
        while (cursor < order.lastIndex && ptsUs[order[cursor + 1]] - zero <= t) cursor++
        order[cursor]
    }
}

/** Local H.264/MP4 path independent of the phone's media extractor, codec and Bitmap implementation. */
internal object SoftwareGif {
    const val MAX_BYTES = 16L * 1024 * 1024

    suspend fun convert(
        input: File, output: File, quality: XGifQuality,
        notice: (String) -> Unit, progress: (Int, Int) -> Unit, clip: VideoClip? = null
    ) {
        require(input.length() in 12..MAX_BYTES)
        NIOUtils.readableChannel(input).use { channel ->
            val track = MP4Demuxer.createMP4Demuxer(channel).videoTrack as? SeekableDemuxerTrack
                ?: throw IOException("无视频轨道")
            val meta = track.meta
            require(meta.codec == Codec.H264 && meta.totalFrames in 1..1800)
            val ms = (meta.totalDuration * 1000).roundToLong()
            require(ms in 1..60000)
            val grid = clipTiming(ms.coerceAtLeast(100), quality.targetFps, clip)
            val rotation = when (meta.orientation) {
                Orientation.D_90 -> 90
                Orientation.D_180 -> 180
                Orientation.D_270 -> 270
                else -> 0
            }
            val decoder = AVCMP4Adaptor(meta)
            val dim = decoder.mediaInfo.dim
            require(dim.width in 1..2048 && dim.height in 1..2048 && dim.width * dim.height <= 2_200_000)
            // First read packet timestamps only. Keep a bounded reorder queue, never the whole movie.
            val pts = LongArray(meta.totalFrames) {
                coroutineContext.ensureActive()
                val packet = track.nextFrame() ?: throw IOException("视频样本缺失")
                (packet.ptsD * 1_000_000).roundToLong()
            }
            // Leave low-rate animations at their original cadence instead of alternating
            // 50 ms and 100 ms frame delays to approximate a 15 fps source on a 20 fps grid.
            val timing = if (clip == null && pts.size <= grid.count) {
                val times = pts.sortedArray()
                val base = times.first()
                for (i in times.indices) times[i] -= base
                if ((1 until times.size).all { times[it] - times[it - 1] >= 20000L } &&
                    times.last() <= grid.durationMs * 1000 - 20000L) {
                    GifTiming(grid.durationMs, quality.targetFps, times)
                } else grid
            } else grid
            val plan = presentationPlan(pts, timing)
            val uses = IntArray(pts.size)
            for (index in plan) uses[index]++
            check(track.gotoFrame(0))
            val buffer = decoder.allocatePicture()
            val pending = mutableMapOf<Int, IntArray>()
            val free = ArrayDeque<IntArray>()
            var next = 0
            var writer: GifFrames? = null
            output.outputStream().buffered(65536).use { out ->
                for (index in pts.indices) {
                    coroutineContext.ensureActive()
                    val packet = track.nextFrame() ?: throw IOException("视频数据不完整")
                    val picture = decoder.decodeFrame(packet, buffer) ?: throw IOException("H.264 解码失败")
                    if (uses[index] == 0) continue
                    require(picture.color == ColorSpace.YUV420 || picture.color == ColorSpace.YUV420J)
                    val crop = picture.crop
                    val raw = VideoSize.valid(picture.croppedWidth, picture.croppedHeight)
                        ?: throw IOException("无效的视频尺寸")
                    val target = raw.oriented(rotation).fit(quality.maxWidth)
                    val frames = writer ?: GifFrames(out, target, timing).also {
                        writer = it
                        notice("内置解码 · " + target.w + "×" + target.h + " · " + timing.durationMs + " ms")
                    }
                    require(target == frames.size)
                    val area = target.w * target.h
                    require((pending.size + 1L) * area * 4 <= 24L * 1024 * 1024)
                    val pixels = free.removeFirstOrNull() ?: IntArray(area)
                    val planes = (0..2).map { plane ->
                        Plane420(ByteBuffer.wrap(picture.getPlaneData(plane)), picture.getPlaneWidth(plane), 1, signed = true)
                    }
                    readYuv420(planes, crop?.x ?: 0, crop?.y ?: 0, raw, rotation, target, pixels,
                        fullRange = picture.color == ColorSpace.YUV420J)
                    pending[index] = pixels
                    while (next < plan.size) {
                        val needed = plan[next]
                        val ready = pending[needed] ?: break
                        coroutineContext.ensureActive()
                        frames.accept(ready)
                        if (--uses[needed] == 0) {
                            pending.remove(needed)
                            free.addLast(ready)
                        }
                        progress(++next, timing.count)
                    }
                    if (next == plan.size) break
                }
                requireNotNull(writer).finish()
            }
        }
    }
}
