package com.mantra.player

import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** WAV, 24-bit PCM stereo, written and read here (no Android), so a take is exactly what the mixer rendered. */
object Wav {
    class Info(val rate: Int, val channels: Int, val bits: Int, val float: Boolean, val dataOffset: Long, val dataBytes: Long) {
        val frames: Long get() = dataBytes / (channels * bits / 8)
        val seconds: Double get() = frames.toDouble() / rate
    }

    class Writer(val file: File, val rate: Int) : AutoCloseable {
        private val raf = RandomAccessFile(file, "rw")
        private var frames = 0L
        private var buf = ByteArray(0)
        init { raf.setLength(0); raf.write(ByteArray(44)) }

        fun write(l: FloatArray, r: FloatArray, n: Int) {
            if (buf.size < n * 6) buf = ByteArray(n * 6)
            var o = 0
            for (i in 0 until n) {
                for (x in floatArrayOf(l[i], r[i])) {
                    val v = (x.coerceIn(-1f, 1f) * 8388607f).toInt()
                    buf[o++] = v.toByte(); buf[o++] = (v shr 8).toByte(); buf[o++] = (v shr 16).toByte()
                }
            }
            raf.write(buf, 0, o); frames += n
        }

        override fun close() {
            val data = frames * 6
            val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            h.put("RIFF".toByteArray()).putInt((36 + data).toInt()).put("WAVE".toByteArray())
            h.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(2).putInt(rate).putInt(rate * 6).putShort(6).putShort(24)
            h.put("data".toByteArray()).putInt(data.toInt())
            raf.seek(0); raf.write(h.array()); raf.close()
        }
    }

    fun info(file: File): Info? = runCatching {
        DataInputStream(FileInputStream(file).buffered()).use { s ->
            fun le32(): Long { val b = ByteArray(4); s.readFully(b); return ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL }
            fun le16(): Int { val b = ByteArray(2); s.readFully(b); return ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xFFFF }
            fun tag(): String { val b = ByteArray(4); s.readFully(b); return String(b) }
            if (tag() != "RIFF") return null
            le32(); if (tag() != "WAVE") return null
            var pos = 12L
            var rate = 0; var ch = 0; var bits = 0; var fmt = 1
            while (true) {
                val id = tag(); val size = le32(); pos += 8
                if (id == "fmt ") {
                    fmt = le16(); ch = le16(); rate = le32().toInt(); le32(); le16(); bits = le16()
                    s.skipBytes((size - 16).toInt()); pos += size
                } else if (id == "data") {
                    return Info(rate, ch, bits, fmt == 3, pos, size)
                } else { s.skipBytes(size.toInt()); pos += size }
                if (size % 2 == 1L) { s.skipBytes(1); pos++ }
            }
            @Suppress("UNREACHABLE_CODE") null
        }
    }.getOrNull()

    /** Decodes [n] frames of interleaved bytes into left and right floats. */
    fun decode(info: Info, bytes: ByteArray, n: Int, l: FloatArray, r: FloatArray) {
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val bps = info.bits / 8
        for (i in 0 until n) {
            for (c in 0 until info.channels) {
                val o = (i * info.channels + c) * bps
                val v = when {
                    info.float && bps == 4 -> bb.getFloat(o)
                    bps == 2 -> bb.getShort(o) / 32768f
                    bps == 3 -> ((bytes[o].toInt() and 0xFF) or ((bytes[o + 1].toInt() and 0xFF) shl 8) or (bytes[o + 2].toInt() shl 16)) / 8388608f
                    bps == 4 -> bb.getInt(o) / 2147483648f
                    else -> 0f
                }
                if (c == 0) { l[i] = v; if (info.channels == 1) r[i] = v } else if (c == 1) r[i] = v
            }
        }
    }
}
