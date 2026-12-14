package com.tiebatoolbox.android.desk.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException

internal class ProtoFields(raw: ByteArray) {
    private val numbers = HashMap<Int, Long>()
    private val bytes = HashMap<Int, MutableList<ByteArray>>()

    init {
        val stream = ByteArrayInputStream(raw)
        while (stream.available() > 0) {
            val tag = readVarint(stream)
            val key = (tag ushr 3).toInt()
            if (key == 0) throw IOException("无效的字段编号")
            when ((tag and 7L).toInt()) {
                0 -> numbers[key] = readVarint(stream)
                2 -> {
                    val size = readVarint(stream).toInt()
                    if (size < 0 || size > stream.available()) throw IOException("原帖数据不完整")
                    val block = ByteArray(size)
                    var offset = 0
                    while (offset < size) {
                        val read = stream.read(block, offset, size - offset)
                        if (read < 0) throw IOException("原帖数据不完整")
                        offset += read
                    }
                    bytes.getOrPut(key) { ArrayList() }.add(block)
                }
                1 -> {
                    if (stream.skip(8L) != 8L) throw IOException("原帖数据不完整")
                }
                5 -> {
                    if (stream.skip(4L) != 4L) throw IOException("原帖数据不完整")
                }
                else -> throw IOException("无法识别原帖数据格式")
            }
        }
    }

    fun number(key: Int): Long = numbers[key] ?: 0L

    private fun first(key: Int): ByteArray = bytes[key]?.firstOrNull() ?: EMPTY_BYTES

    fun child(key: Int): ProtoFields = ProtoFields(first(key))

    fun children(key: Int): List<ProtoFields> = bytes[key]?.map { ProtoFields(it) } ?: emptyList()

    fun text(key: Int): String = String(first(key), Charsets.UTF_8)

    companion object {
        private val EMPTY_BYTES = ByteArray(0)

        private fun readVarint(stream: ByteArrayInputStream): Long {
            var n = 0L
            var shift = 0
            while (shift < 64) {
                val b = stream.read()
                if (b < 0 || (shift == 63 && b > 1)) throw IOException("原帖数据不完整")
                n = n or ((b and 0x7F).toLong() shl shift)
                if (b < 0x80) return n
                shift += 7
            }
            throw IOException("无效的数字字段")
        }

        private fun writeVarint(out: ByteArrayOutputStream, value: Long) {
            var n = value
            while ((n and -128L) != 0L) {
                out.write(((n and 0x7FL) or 0x80L).toInt())
                n = n ushr 7
            }
            out.write((n and 0x7FL).toInt())
        }

        private fun writeInt(out: ByteArrayOutputStream, key: Int, value: Long) {
            writeVarint(out, (key shl 3).toLong())
            writeVarint(out, value)
        }

        private fun writeBytes(out: ByteArrayOutputStream, key: Int, data: ByteArray) {
            writeVarint(out, ((key shl 3) or 2).toLong())
            writeVarint(out, data.size.toLong())
            out.write(data)
        }

        private fun buildMessage(block: (ByteArrayOutputStream) -> Unit): ByteArray {
            val out = ByteArrayOutputStream()
            block(out)
            return out.toByteArray()
        }

        fun threadPageRequest(
            tid: Long, page: Int = 1, reverse: Boolean = false, includeComments: Boolean = false
        ): ByteArray {
            val common = buildMessage {
                writeInt(it, 1, 2L)
                writeBytes(it, 2, "12.64.1.1".toByteArray(Charsets.US_ASCII))
            }
            val data = buildMessage {
                writeInt(it, 4, tid)
                writeInt(it, 6, if (reverse) 1L else 0L) // 0 = ascending, 1 = descending (newest first)
                if (includeComments) {
                    writeInt(it, 8, 1L) // with_floor
                    writeInt(it, 9, 20L) // floor_rn
                }
                writeInt(it, 13, 30L)
                writeInt(it, 18, page.toLong())
                writeBytes(it, 25, common)
            }
            return buildMessage { writeBytes(it, 1, data) }
        }

        fun floorRequest(tid: Long, pid: Long, nested: Boolean, page: Int = 1): ByteArray {
            val common = buildMessage {
                writeInt(it, 1, 2L)
                writeBytes(it, 2, "22.15.1.0".toByteArray(Charsets.US_ASCII))
            }
            val data = buildMessage {
                writeInt(it, 1, tid)
                writeInt(it, if (nested) 3 else 2, pid)
                writeInt(it, 4, page.toLong())
                writeBytes(it, 9, common)
            }
            return buildMessage { writeBytes(it, 1, data) }
        }

        fun profileRequest(portrait: String): ByteArray {
            val common = buildMessage {
                writeInt(it, 1, 2L)
                writeBytes(it, 2, "22.15.1.0".toByteArray(Charsets.US_ASCII))
            }
            val data = buildMessage {
                writeInt(it, 2, 1L)
                writeBytes(it, 9, common)
                writeInt(it, 15, 1L)
                writeBytes(it, 16, portrait.toByteArray(Charsets.UTF_8))
            }
            return buildMessage { writeBytes(it, 1, data) }
        }

        fun tiebaUidRequest(tiebaUid: String): ByteArray {
            val common = buildMessage {
                writeInt(it, 1, 2L)
                writeBytes(it, 2, "22.15.1.0".toByteArray(Charsets.US_ASCII))
            }
            val data = buildMessage {
                writeBytes(it, 1, common)
                writeBytes(it, 2, tiebaUid.toByteArray(Charsets.UTF_8))
            }
            return buildMessage { writeBytes(it, 1, data) }
        }

        fun userPostRequest(uid: Long, page: Int, count: Int, kind: PostKind = PostKind.REPLIES): ByteArray {
            require(kind != PostKind.IN_THREAD)
            val common = buildMessage {
                writeInt(it, 1, 2L)
                val version = if (kind == PostKind.THREADS) "22.15.1.0" else "8"
                writeBytes(it, 2, version.toByteArray(Charsets.US_ASCII))
            }
            val data = buildMessage {
                writeInt(it, 1, uid)
                writeInt(it, 2, count.toLong())
                writeInt(it, 4, if (kind == PostKind.THREADS) 1L else 0L) // is_thread
                writeInt(it, 5, 1L)
                writeInt(it, 26, page.toLong())
                writeBytes(it, 27, common)
                if (kind == PostKind.THREADS) writeInt(it, 33, 1L)
            }
            return buildMessage { writeBytes(it, 1, data) }
        }
    }
}
