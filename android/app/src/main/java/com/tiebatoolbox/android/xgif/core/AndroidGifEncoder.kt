package com.tiebatoolbox.android.xgif.core

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal data class SavedMedia(val uri: Uri, val size: Long)

internal object AndroidGifMediaStore {
    private const val SUB_FOLDER = "X-GIF"
    val location: String get() = if (Build.VERSION.SDK_INT >= 29) "相册 Pictures/X-GIF" else "应用目录 Pictures/X-GIF"

    private fun folder(video: Boolean) = if (video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
    private fun collection(video: Boolean) = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    private fun legacyFile(context: Context, name: String, video: Boolean): File {
        val base = context.getExternalFilesDir(folder(video)) ?: throw IOException("外部存储暂不可用。")
        return File(File(base, SUB_FOLDER), name)
    }

    fun find(context: Context, name: String, video: Boolean = false): SavedMedia? {
        if (Build.VERSION.SDK_INT < 29) {
            val file = legacyFile(context, name, video)
            return if (file.isFile && file.length() > 32) SavedMedia(
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file), file.length()
            ) else null
        }
        val uri = collection(video)
        val path = "${folder(video)}/$SUB_FOLDER"
        val cols = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.SIZE)
        val where = "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} IN (?, ?) " +
            "AND ${MediaStore.MediaColumns.IS_PENDING} = 0 AND ${MediaStore.MediaColumns.SIZE} > 32"
        val cursor = context.contentResolver.query(uri, cols, where, arrayOf(name, path, "$path/"), null)
            ?: throw IOException("无法查询相册，已暂停写入以免重复。")
        return cursor.use {
            if (!it.moveToFirst()) null else SavedMedia(Uri.withAppendedPath(uri, it.getLong(0).toString()), it.getLong(1))
        }
    }

    suspend fun save(context: Context, file: File, name: String, video: Boolean = false): SavedMedia {
        coroutineContext.ensureActive()
        val size = file.length()
        if (size <= 32L) throw IOException("媒体文件为空或不完整。")
        suspend fun copy(out: OutputStream) {
            file.inputStream().use { input ->
                val buffer = ByteArray(65536)
                var total = 0L
                while (true) {
                    coroutineContext.ensureActive()
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    total += n
                }
                if (total != size) throw IOException("媒体写入不完整。")
            }
        }
        if (Build.VERSION.SDK_INT < 29) {
            val target = legacyFile(context, name, video)
            val dir = target.parentFile ?: throw IOException("无法获得保存目录。")
            if (!dir.isDirectory && !dir.mkdirs()) throw IOException("无法创建保存目录。")
            val part = File.createTempFile("saving", ".part", dir)
            try {
                part.outputStream().use { copy(it) }
                coroutineContext.ensureActive()
                if (target.exists() || !part.renameTo(target)) throw IOException("文件已存在或无法保存。")
                return SavedMedia(FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", target), size)
            } finally { part.delete() }
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, if (video) "video/mp4" else "image/gif")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${folder(video)}/$SUB_FOLDER/")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(collection(video), values) ?: throw IOException("无法创建相册文件。")
        try {
            val out = resolver.openOutputStream(uri) ?: throw IOException("无法打开相册输出流。")
            out.use { copy(it) }
            coroutineContext.ensureActive()
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            if (resolver.update(uri, values, null, null) != 1) throw IOException("相册未确认保存。")
            return SavedMedia(uri, size)
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
    }
}

internal class GifTiming(val durationMs: Long, fps: Int) {
    init { require(durationMs in 100..144000000 && fps in 1..50) { "无效的动图时长或帧率" } }
    val count = (durationMs * fps / 1000L).coerceIn(1, 220).toInt()
    fun sampleUs(i: Int) = durationMs * 1000L * i / count
    // GIF delays are centiseconds. Round cumulative timestamps to avoid accumulated drift.
    private fun ticks(i: Int) = ((durationMs * i + count * 5L) / (count * 10L)).toInt()
    fun delay(i: Int) = ticks(i + 1) - ticks(i)
}

/**
 * Pure Android-native MP4 -> infinite-looping GIF89a converter (MediaMetadataRetriever + NeuQuant + LZW).
 * Zero external FFmpeg binary required.
 */
object AndroidGifConverter {

    suspend fun convertMp4ToGif(
        mp4File: File,
        gifFile: File,
        quality: XGifQuality,
        onFrameProgress: (current: Int, total: Int) -> Unit = { _, _ -> }
    ) = withContext(Dispatchers.Default) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(mp4File.absolutePath)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.coerceAtLeast(100L)
                ?: throw IOException("无法读取 MP4 时长。")
            val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rawW <= 0 || rawH <= 0) throw IOException("无法读取 MP4 分辨率。")

            val orientedW = if (rotation == 90 || rotation == 270) rawH else rawW
            val orientedH = if (rotation == 90 || rotation == 270) rawW else rawH
            val scale = minOf(1.0, quality.maxWidth.toDouble() / orientedW, 1920.0 / orientedH)
            val targetW = (orientedW * scale).roundToInt().coerceAtLeast(1)
            val targetH = (orientedH * scale).roundToInt().coerceAtLeast(1)
            val timing = GifTiming(durationMs, quality.targetFps)
            val frameCount = timing.count

            BufferedOutputStream(FileOutputStream(gifFile), 65536).use { out ->
                val encoder = PureGif89aEncoder(out, targetW, targetH)
                encoder.start()
                var pixels = IntArray(targetW * targetH)
                var previous = IntArray(pixels.size)
                var delay = 0
                var decoded = false
                for (i in 0 until frameCount) {
                    coroutineContext.ensureActive()
                    val bmp = extractScaledFrame(retriever, timing.sampleUs(i), targetW, targetH)
                    if (bmp != null) {
                        try { bmp.getPixels(pixels, 0, targetW, 0, 0, targetW, targetH) }
                        finally { bmp.recycle() }
                        if (!decoded || !previous.contentEquals(pixels)) {
                            if (decoded) {
                                encoder.addFrame(previous, delay)
                                delay = 0
                            }
                            val swap = previous
                            previous = pixels
                            pixels = swap
                            decoded = true
                        }
                    }
                    delay += timing.delay(i)
                    while (decoded && delay >= 65535) {
                        encoder.addFrame(previous, 65535)
                        delay -= 65535
                    }
                    onFrameProgress(i + 1, frameCount)
                }
                if (!decoded) throw IOException("未能从 MP4 解码出有效视频帧。")
                coroutineContext.ensureActive()
                if (delay > 0) encoder.addFrame(previous, delay)
                encoder.finish()
            }
            if (!gifFile.exists() || gifFile.length() < 32L) {
                throw IOException("生成的 GIF 文件无效。")
            }
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun extractScaledFrame(
        retriever: MediaMetadataRetriever,
        timeUs: Long,
        targetW: Int,
        targetH: Int
    ): Bitmap? {
        val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST, targetW, targetH)
                ?: retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, targetW, targetH)
        } else {
            retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } ?: return null

        if (raw.width == targetW && raw.height == targetH) return raw
        val scaled = Bitmap.createScaledBitmap(raw, targetW, targetH, true)
        if (scaled !== raw) raw.recycle()
        return scaled
    }
}

/**
 * Spec-compliant GIF89a encoder with NETSCAPE2.0 infinite looping, NeuQuant 256-color quantization,
 * and standard GIF LZW compression.
 */
internal class PureGif89aEncoder(
    private val out: OutputStream,
    private val width: Int,
    private val height: Int
) {
    private var firstFrame = true
    private val rgb = ByteArray(width * height * 3)
    private val indexed = ByteArray(width * height)

    fun start() {
        out.write("GIF89a".toByteArray(Charsets.US_ASCII))
    }

    fun addFrame(pixels: IntArray, delayTicks: Int) {
        require(pixels.size == width * height && delayTicks in 1..65535)
        var j = 0
        for (p in pixels) {
            rgb[j++] = (p and 0xFF).toByte()          // B
            rgb[j++] = ((p ushr 8) and 0xFF).toByte() // G
            rgb[j++] = ((p ushr 16) and 0xFF).toByte()// R
        }

        val nq = NeuQuant(rgb, sampleFac = 10)
        val colorTab = nq.process() // 256 * 3 RGB bytes
        for (i in pixels.indices) {
            val base = i * 3
            val b = rgb[base].toInt() and 0xFF
            val g = rgb[base + 1].toInt() and 0xFF
            val r = rgb[base + 2].toInt() and 0xFF
            indexed[i] = nq.map(b, g, r).toByte()
        }

        if (firstFrame) {
            writeLogicalScreenDescriptor()
            writePalette(colorTab)
            writeNetscapeLoopExtension()
        }
        writeGraphicControlExtension(delayTicks)
        writeImageDescriptor(!firstFrame)
        if (!firstFrame) {
            writePalette(colorTab)
        }
        LzwEncoder(width, height, indexed, 8).encode(out)
        firstFrame = false
    }

    fun finish() {
        out.write(0x3B) // GIF Trailer
        out.flush()
    }

    private fun writeShort(v: Int) {
        out.write(v and 0xFF)
        out.write((v ushr 8) and 0xFF)
    }

    private fun writeLogicalScreenDescriptor() {
        writeShort(width)
        writeShort(height)
        out.write(0xF7) // Global Color Table flag=1, color res=7, sort=0, size=7 (256 colors)
        out.write(0)    // Background color index
        out.write(0)    // Pixel aspect ratio
    }

    private fun writePalette(colorTab: ByteArray) {
        out.write(colorTab, 0, 768)
    }

    private fun writeNetscapeLoopExtension() {
        out.write(0x21)
        out.write(0xFF)
        out.write(11)
        out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
        out.write(3)
        out.write(1)
        writeShort(0) // 0 = loop forever
        out.write(0)
    }

    private fun writeGraphicControlExtension(delayTicks: Int) {
        out.write(0x21)
        out.write(0xF9)
        out.write(4)
        out.write(0x04) // disposal=1 (do not dispose), no transparency
        writeShort(delayTicks)
        out.write(0)
        out.write(0)
    }

    private fun writeImageDescriptor(localPalette: Boolean) {
        out.write(0x2C)
        writeShort(0)
        writeShort(0)
        writeShort(width)
        writeShort(height)
        out.write(if (localPalette) 0x87 else 0x00)
    }
}

/**
 * Anthony Dekker's NeuQuant Neural-Net Quantization Algorithm (256 colors, BGR input -> RGB palette).
 */
private class NeuQuant(private val thePicture: ByteArray, private val sampleFac: Int) {
    private val netsize = 256
    private val prime1 = 499
    private val prime2 = 491
    private val prime3 = 487
    private val prime4 = 503
    private val maxnetpos = netsize - 1
    private val netbiasshift = 4
    private val ncycles = 100
    private val intbiasshift = 16
    private val intbias = 1 shl intbiasshift
    private val gammashift = 10
    private val betashift = 10
    private val beta = intbias shr betashift
    private val betagamma = intbias shl (gammashift - betashift)
    private val initrad = netsize shr 3
    private val radiusbiasshift = 6
    private val radiusbias = 1 shl radiusbiasshift
    private val initradius = initrad * radiusbias
    private val radiusdec = 30
    private val alphabiasshift = 10
    private val initalpha = 1 shl alphabiasshift
    private val radbiasshift = 8
    private val radbias = 1 shl radbiasshift
    private val alpharadbshift = alphabiasshift + radbiasshift
    private val alpharadbias = 1 shl alpharadbshift

    private val network = Array(netsize) { IntArray(4) }
    private val netindex = IntArray(256)
    private val bias = IntArray(netsize)
    private val freq = IntArray(netsize)
    private val radpower = IntArray(initrad)

    init {
        for (i in 0 until netsize) {
            val p = network[i]
            val v = (i shl (netbiasshift + 8)) / netsize
            p[0] = v
            p[1] = v
            p[2] = v
            freq[i] = intbias / netsize
            bias[i] = 0
        }
    }

    fun process(): ByteArray {
        learn()
        unbiasnet()
        inxbuild()
        return colorMap()
    }

    private fun colorMap(): ByteArray {
        val map = ByteArray(3 * netsize)
        val index = IntArray(netsize)
        for (i in 0 until netsize) index[network[i][3]] = i
        var k = 0
        for (i in 0 until netsize) {
            val j = index[i]
            // Output RGB order for GIF palette
            map[k++] = network[j][2].toByte()
            map[k++] = network[j][1].toByte()
            map[k++] = network[j][0].toByte()
        }
        return map
    }

    private fun inxbuild() {
        var previouscol = 0
        var startpos = 0
        for (i in 0 until netsize) {
            val p = network[i]
            var smallpos = i
            var smallval = p[1]
            for (j in i + 1 until netsize) {
                val q = network[j]
                if (q[1] < smallval) {
                    smallpos = j
                    smallval = q[1]
                }
            }
            val q = network[smallpos]
            if (i != smallpos) {
                for (c in 0..3) {
                    val t = q[c]
                    q[c] = p[c]
                    p[c] = t
                }
            }
            if (smallval != previouscol) {
                netindex[previouscol] = (startpos + i) shr 1
                for (j in previouscol + 1 until smallval) netindex[j] = i
                previouscol = smallval
                startpos = i
            }
        }
        netindex[previouscol] = (startpos + maxnetpos) shr 1
        for (j in previouscol + 1 until 256) netindex[j] = maxnetpos
    }

    private fun learn() {
        val lengthcount = thePicture.size
        val sample = if (lengthcount < 3 * prime4) 1 else sampleFac.coerceIn(1, 30)
        val alphadec = 30 + ((sample - 1) / 3)
        val samplepixels = lengthcount / (3 * sample)
        val delta = max(1, samplepixels / ncycles)
        var alpha = initalpha
        var radius = initradius
        var rad = radius shr radiusbiasshift
        if (rad <= 1) rad = 0
        for (i in 0 until rad) {
            radpower[i] = alpha * (((rad * rad - i * i) * radbias) / (rad * rad))
        }
        val step = when {
            lengthcount < 3 * prime4 -> 3
            lengthcount % prime1 != 0 -> 3 * prime1
            lengthcount % prime2 != 0 -> 3 * prime2
            lengthcount % prime3 != 0 -> 3 * prime3
            else -> 3 * prime4
        }
        var pix = 0
        var i = 0
        while (i < samplepixels) {
            val b = (thePicture[pix].toInt() and 0xFF) shl netbiasshift
            val g = (thePicture[pix + 1].toInt() and 0xFF) shl netbiasshift
            val r = (thePicture[pix + 2].toInt() and 0xFF) shl netbiasshift
            val j = contest(b, g, r)
            altersingle(alpha, j, b, g, r)
            if (rad != 0) alterneigh(rad, j, b, g, r)
            pix += step
            if (pix >= lengthcount) pix -= lengthcount
            i++
            if (i % delta == 0) {
                alpha -= alpha / alphadec
                radius -= radius / radiusdec
                rad = radius shr radiusbiasshift
                if (rad <= 1) rad = 0
                for (k in 0 until rad) {
                    radpower[k] = alpha * (((rad * rad - k * k) * radbias) / (rad * rad))
                }
            }
        }
    }

    fun map(b: Int, g: Int, r: Int): Int {
        var bestd = 1000
        var best = -1
        var i = netindex[g]
        var j = i - 1
        while (i < netsize || j >= 0) {
            if (i < netsize) {
                val p = network[i]
                var dist = p[1] - g
                if (dist >= bestd) {
                    i = netsize
                } else {
                    i++
                    if (dist < 0) dist = -dist
                    dist += abs(p[0] - b)
                    if (dist < bestd) {
                        dist += abs(p[2] - r)
                        if (dist < bestd) {
                            bestd = dist
                            best = p[3]
                        }
                    }
                }
            }
            if (j >= 0) {
                val p = network[j]
                var dist = g - p[1]
                if (dist >= bestd) {
                    j = -1
                } else {
                    j--
                    if (dist < 0) dist = -dist
                    dist += abs(p[0] - b)
                    if (dist < bestd) {
                        dist += abs(p[2] - r)
                        if (dist < bestd) {
                            bestd = dist
                            best = p[3]
                        }
                    }
                }
            }
        }
        return best.coerceIn(0, 255)
    }

    private fun unbiasnet() {
        for (i in 0 until netsize) {
            network[i][0] = network[i][0] shr netbiasshift
            network[i][1] = network[i][1] shr netbiasshift
            network[i][2] = network[i][2] shr netbiasshift
            network[i][3] = i
        }
    }

    private fun alterneigh(rad: Int, i: Int, b: Int, g: Int, r: Int) {
        val lo = max(i - rad, -1)
        val hi = min(i + rad, netsize)
        var j = i + 1
        var k = i - 1
        var m = 1
        while (j < hi || k > lo) {
            val a = radpower[m++]
            if (j < hi) {
                val p = network[j++]
                p[0] -= (a * (p[0] - b)) / alpharadbias
                p[1] -= (a * (p[1] - g)) / alpharadbias
                p[2] -= (a * (p[2] - r)) / alpharadbias
            }
            if (k > lo) {
                val p = network[k--]
                p[0] -= (a * (p[0] - b)) / alpharadbias
                p[1] -= (a * (p[1] - g)) / alpharadbias
                p[2] -= (a * (p[2] - r)) / alpharadbias
            }
        }
    }

    private fun altersingle(alpha: Int, i: Int, b: Int, g: Int, r: Int) {
        val n = network[i]
        n[0] -= (alpha * (n[0] - b)) / initalpha
        n[1] -= (alpha * (n[1] - g)) / initalpha
        n[2] -= (alpha * (n[2] - r)) / initalpha
    }

    private fun contest(b: Int, g: Int, r: Int): Int {
        var bestd = Int.MAX_VALUE
        var bestbiasd = bestd
        var bestpos = -1
        var bestbiaspos = bestpos
        for (i in 0 until netsize) {
            val n = network[i]
            val dist = abs(n[0] - b) + abs(n[1] - g) + abs(n[2] - r)
            if (dist < bestd) {
                bestd = dist
                bestpos = i
            }
            val biasdist = dist - (bias[i] shr (intbiasshift - netbiasshift))
            if (biasdist < bestbiasd) {
                bestbiasd = biasdist
                bestbiaspos = i
            }
            val betafreq = freq[i] shr betashift
            freq[i] -= betafreq
            bias[i] += betafreq shl gammashift
        }
        freq[bestpos] += beta
        bias[bestpos] -= betagamma
        return bestbiaspos
    }
}

/**
 * Standard GIF LZW variable-length code encoder (up to 12 bits).
 */
private class LzwEncoder(
    private val imgW: Int,
    private val imgH: Int,
    private val pixAry: ByteArray,
    colorDepth: Int
) {
    private val initCodeSize = max(2, colorDepth)
    private var remaining = 0
    private var curPixel = 0

    private val bits = 12
    private val hsize = 5003
    private var nBits = 0
    private var maxcode = 0
    private val maxmaxcode = 1 shl bits
    private val htab = IntArray(hsize)
    private val codetab = IntArray(hsize)
    private var freeEnt = 0
    private var clearFlg = false
    private var gInitBits = 0
    private var clearCode = 0
    private var eofCode = 0

    private var curAccum = 0
    private var curBits = 0
    private val masks = intArrayOf(
        0x0000, 0x0001, 0x0003, 0x0007, 0x000F, 0x001F, 0x003F, 0x007F, 0x00FF,
        0x01FF, 0x03FF, 0x07FF, 0x0FFF, 0x1FFF, 0x3FFF, 0x7FFF, 0xFFFF
    )
    private var aCount = 0
    private val accum = ByteArray(256)

    fun encode(os: OutputStream) {
        os.write(initCodeSize)
        remaining = imgW * imgH
        curPixel = 0
        compress(initCodeSize + 1, os)
        os.write(0)
    }

    private fun charOut(c: Byte, outs: OutputStream) {
        accum[aCount++] = c
        if (aCount >= 254) flushChar(outs)
    }

    private fun clBlock(outs: OutputStream) {
        clHash(hsize)
        freeEnt = clearCode + 2
        clearFlg = true
        output(clearCode, outs)
    }

    private fun clHash(hsize: Int) {
        for (i in 0 until hsize) htab[i] = -1
    }

    private fun compress(initBits: Int, outs: OutputStream) {
        gInitBits = initBits
        clearFlg = false
        nBits = gInitBits
        maxcode = (1 shl nBits) - 1
        clearCode = 1 shl (initBits - 1)
        eofCode = clearCode + 1
        freeEnt = clearCode + 2
        aCount = 0

        var ent = nextPixel()
        var hshift = 0
        var fcode = hsize
        while (fcode < 65536) {
            hshift++
            fcode *= 2
        }
        hshift = 8 - hshift
        clHash(hsize)
        output(clearCode, outs)

        outer@ while (true) {
            val c = nextPixel()
            if (c == -1) break
            fcode = (c shl bits) + ent
            var i = (c shl hshift) xor ent
            if (htab[i] == fcode) {
                ent = codetab[i]
                continue
            } else if (htab[i] >= 0) {
                var disp = hsize - i
                if (i == 0) disp = 1
                do {
                    i -= disp
                    if (i < 0) i += hsize
                    if (htab[i] == fcode) {
                        ent = codetab[i]
                        continue@outer
                    }
                } while (htab[i] >= 0)
            }
            output(ent, outs)
            ent = c
            if (freeEnt < maxmaxcode) {
                codetab[i] = freeEnt++
                htab[i] = fcode
            } else {
                clBlock(outs)
            }
        }
        output(ent, outs)
        output(eofCode, outs)
    }

    private fun flushChar(outs: OutputStream) {
        if (aCount > 0) {
            outs.write(aCount)
            outs.write(accum, 0, aCount)
            aCount = 0
        }
    }

    private fun nextPixel(): Int {
        if (remaining == 0) return -1
        remaining--
        return pixAry[curPixel++].toInt() and 0xFF
    }

    private fun output(code: Int, outs: OutputStream) {
        curAccum = curAccum and masks[curBits]
        curAccum = if (curBits > 0) curAccum or (code shl curBits) else code
        curBits += nBits
        while (curBits >= 8) {
            charOut((curAccum and 0xFF).toByte(), outs)
            curAccum = curAccum shr 8
            curBits -= 8
        }
        if (freeEnt > maxcode || clearFlg) {
            if (clearFlg) {
                nBits = gInitBits
                maxcode = (1 shl nBits) - 1
                clearFlg = false
            } else {
                nBits++
                maxcode = if (nBits == bits) maxmaxcode else (1 shl nBits) - 1
            }
        }
        if (code == eofCode) {
            while (curBits > 0) {
                charOut((curAccum and 0xFF).toByte(), outs)
                curAccum = curAccum shr 8
                curBits -= 8
            }
            flushChar(outs)
        }
    }
}
