package com.tiebatoolbox.android.xgif.core

import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.os.Build
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.coroutines.coroutineContext

private class ReadFailure(cause: Exception) : IOException(cause.message, cause)
private inline fun <T> readVideo(block: () -> T): T = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    throw ReadFailure(e)
}

private inline fun <T> withVideoTrack(file: File, block: (MediaExtractor, MediaFormat) -> T): T {
    val extractor = readVideo { MediaExtractor() }
    try {
        val format = readVideo {
            file.inputStream().use { extractor.setDataSource(it.fd, 0L, file.length()) }
            val index = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
            } ?: throw IOException("MP4 中未找到视频轨道。")
            extractor.selectTrack(index)
            extractor.getTrackFormat(index)
        }
        return block(extractor, format)
    } finally {
        runCatching { extractor.release() }
    }
}

private fun MediaFormat.number(key: String) = runCatching { getInteger(key) }.getOrNull()
private fun MediaFormat.info() = VideoInfo(
    VideoSize.valid(number(MediaFormat.KEY_WIDTH), number(MediaFormat.KEY_HEIGHT)),
    runCatching { getLong(MediaFormat.KEY_DURATION) / 1000L }.getOrNull(),
    number(MediaFormat.KEY_ROTATION)
)

private fun MediaMetadataRetriever.value(key: Int) = runCatching {
    extractMetadata(key)?.trim()?.toLongOrNull()
}.getOrNull()

private fun MediaMetadataRetriever.frame(us: Long, size: VideoSize?): Bitmap? {
    if (size != null && Build.VERSION.SDK_INT >= 27) {
        runCatching { getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST, size.w, size.h) }
            .getOrNull()?.let { return it }
    }
    // Sync-only seeking can silently turn a whole clip into one keyframe.
    return runCatching { getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST) }.getOrNull()
}

private fun MediaMetadataRetriever.copyFrame(us: Long, size: VideoSize, pixels: IntArray) {
    val raw = frame(us, size) ?: throw IOException("系统取帧失败。")
    try {
        val scaled = if (raw.width == size.w && raw.height == size.h) raw
            else Bitmap.createScaledBitmap(raw, size.w, size.h, true)
        try {
            scaled.getPixels(pixels, 0, size.w, 0, 0, size.w, size.h)
        } finally {
            if (scaled !== raw) scaled.recycle()
        }
    } finally { raw.recycle() }
}

object AndroidGifConverter {
    suspend fun convertMp4ToGif(
        mp4File: File, gifFile: File, quality: XGifQuality,
        clip: VideoClip? = null,
        onNotice: (String) -> Unit = {},
        onFrameProgress: (current: Int, total: Int) -> Unit = { _, _ -> }
    ) = withContext(Dispatchers.Default) {
        coroutineContext.ensureActive()
        // Keep small clips independent of Android's media stack. Native retries truncate any partial GIF.
        if (mp4File.length() in 12..SoftwareGif.MAX_BYTES) {
            try {
                SoftwareGif.convert(mp4File, gifFile, quality, onNotice, onFrameProgress, clip)
                coroutineContext.ensureActive()
                if (gifFile.length() > 32L) return@withContext
                onNotice("内置解码输出不完整，切换系统解码…")
            } catch (range: ClipRangeException) {
                throw range
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                onNotice("内置解码未完成（" + e.javaClass.simpleName + "），切换系统解码…")
            } catch (_: LinkageError) {
                onNotice("内置解码组件不可用，切换系统解码…")
            }
        }
        val unknown = VideoInfo(null, null)
        var meta = unknown
        try {
            val reader = readVideo { MediaMetadataRetriever() }
            try {
                readVideo { mp4File.inputStream().use { reader.setDataSource(it.fd, 0L, mp4File.length()) } }
                meta = VideoInfo(
                    VideoSize.valid(reader.value(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toInt(),
                        reader.value(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toInt()),
                    reader.value(MediaMetadataRetriever.METADATA_KEY_DURATION),
                    reader.value(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toInt()
                )
                val track = if (meta.size == null || (meta.durationMs ?: 0) <= 0 || meta.rotation == null) {
                    try { withVideoTrack(mp4File) { _, format -> format.info() } }
                    catch (_: ReadFailure) { unknown }
                } else unknown
                val display = readVideo {
                    meta.displaySize(track) {
                        val first = reader.frame(0, null) ?: reader.frame(100000L, null)
                        first?.let { try { VideoSize.valid(it.width, it.height) } finally { it.recycle() } }
                    }
                }
                if (meta.size == null) {
                    val source = if (track.size != null) "视频轨道" else "实际画帧"
                    onNotice("已从" + source + "读取尺寸 " + display.w + "×" + display.h)
                }
                val size = display.fit(quality.maxWidth)
                val timing = clipTiming(readVideo { meta.durationOr(track) }, quality.targetFps, clip)
                gifFile.outputStream().buffered(65536).use { out ->
                    val frames = GifFrames(out, size, timing)
                    val pixels = IntArray(size.w * size.h)
                    for (i in 0 until timing.count) {
                        coroutineContext.ensureActive()
                        readVideo { reader.copyFrame(timing.sampleUs(i), size, pixels) }
                        frames.accept(pixels)
                        onFrameProgress(i + 1, timing.count)
                    }
                    frames.finish()
                }
            } finally { runCatching { reader.release() } }
        } catch (failure: ReadFailure) {
            coroutineContext.ensureActive()
            onNotice("系统取帧不可用，正在切换兼容解码…")
            try {
                withVideoTrack(mp4File) { extractor, format ->
                    val track = format.info()
                    val rotation = track.rotation ?: meta.rotation ?: 0
                    val size = readVideo { track.displaySize(meta) { null } }.fit(quality.maxWidth)
                    val timing = clipTiming(readVideo { track.durationOr(meta) }, quality.targetFps, clip)
                    // Truncate any incomplete output before retrying the selected segment.
                    gifFile.outputStream().buffered(65536).use { out ->
                        val frames = GifFrames(out, size, timing)
                        decodeTrack(extractor, format, rotation, frames, onFrameProgress)
                        frames.finish()
                    }
                }
            } catch (fallback: ReadFailure) {
                val first = failure.cause?.javaClass?.simpleName
                val second = fallback.cause?.javaClass?.simpleName
                throw IOException("MP4 解码失败（$first / $second，" + mp4File.length() +
                    " 字节）。请尝试 H.264 编码的 MP4 文件。", fallback)
                    .apply { addSuppressed(failure) }
            }
        }
        coroutineContext.ensureActive()
        if (gifFile.length() < 32L) throw IOException("生成的 GIF 文件无效。")
    }

    private suspend fun decodeTrack(
        extractor: MediaExtractor, format: MediaFormat, rotation: Int,
        frames: GifFrames, progress: (Int, Int) -> Unit
    ) {
        val codec = readVideo { MediaCodec.createDecoderByType(requireNotNull(format.getString(MediaFormat.KEY_MIME))) }
        try {
            readVideo {
                format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                format.setInteger(MediaFormat.KEY_ROTATION, 0)
                codec.configure(format, null, null, 0)
                codec.start()
            }
            val timing = frames.timing
            val size = frames.size
            val pixels = IntArray(size.w * size.h)
            val info = MediaCodec.BufferInfo()
            var index = 0
            var inputEnd = false
            var idle = 0
            var startUs: Long? = null
            if (timing.startMs > 0) {
                // Keep timestamps relative to the source, not the keyframe we seek to.
                val origin = extractor.sampleTime.coerceAtLeast(0L)
                readVideo { extractor.seekTo(origin + timing.startMs * 1000L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC) }
                startUs = origin
            }
            while (index < timing.count) {
                coroutineContext.ensureActive()
                if (++idle > 500) throw ReadFailure(IOException("解码等待超时。"))
                val id = readVideo {
                    if (!inputEnd) {
                        val slot = codec.dequeueInputBuffer(5000)
                        if (slot >= 0) {
                            idle = 0
                            val buffer = requireNotNull(codec.getInputBuffer(slot))
                            val length = extractor.readSampleData(buffer, 0)
                            if (length < 0) {
                                codec.queueInputBuffer(slot, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputEnd = true
                            } else {
                                codec.queueInputBuffer(slot, 0, length, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                    codec.dequeueOutputBuffer(info, 10000)
                }
                if (id < 0) continue
                idle = 0
                val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                try {
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        if (startUs == null) startUs = info.presentationTimeUs
                        val timestamp = info.presentationTimeUs - startUs
                        if (timestamp >= timing.sampleUs(index)) {
                            readVideo {
                                val output = codec.getOutputFormat(id)
                                requireNotNull(codec.getOutputImage(id)).use { image ->
                                    val crop = image.cropRect
                                    readYuv420(image.planes.map { Plane420(it.buffer, it.rowStride, it.pixelStride) },
                                        crop.left, crop.top, VideoSize(crop.width(), crop.height()), rotation, size, pixels,
                                        output.number(MediaFormat.KEY_COLOR_RANGE) == MediaFormat.COLOR_RANGE_FULL,
                                        output.number(MediaFormat.KEY_COLOR_STANDARD) == MediaFormat.COLOR_STANDARD_BT709)
                                }
                            }
                            while (index < timing.count && timing.sampleUs(index) <= timestamp) {
                                coroutineContext.ensureActive()
                                frames.accept(pixels)
                                progress(++index, timing.count)
                            }
                        }
                    }
                } finally { runCatching { codec.releaseOutputBuffer(id, false) } }
                if (eos) break
            }
            if (index == 0 || timing.count - index > 2) throw ReadFailure(IOException("视频帧缺失。"))
            while (index < timing.count) {
                coroutineContext.ensureActive()
                frames.accept(pixels)
                progress(++index, timing.count)
            }
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
        }
    }
}
