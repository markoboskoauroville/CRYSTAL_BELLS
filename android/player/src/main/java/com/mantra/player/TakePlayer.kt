package com.mantra.player

import java.io.File
import java.io.RandomAccessFile
import kotlin.concurrent.thread

/**
 * Plays a take (a WAV). Since v19 it has no output of its own: a reader thread keeps a ring filled and the engine adds
 * it into the one stream ([mixInto]), before the limiter, so bells and recording together never pass −1 dBFS, and the
 * analyzer hears exactly what the phone is given. Every stop is a taper, never a cut.
 */
class TakePlayer {
    private class Voice(val info: Wav.Info) {
        val l = FloatArray(RING); val r = FloatArray(RING)
        @Volatile var written = 0L
        @Volatile var read = 0L
        @Volatile var eof = false
        @Volatile var quit = false
        /** frames the taper lasts; 0 = no taper asked */
        @Volatile var fadeTotal = 0
        var fadeDone = 0
    }

    @Volatile private var current: Voice? = null
    /** the recording just left (another was started, or STOP): its last 10 ms */
    @Volatile private var leaving: Voice? = null
    @Volatile var playing: File? = null
        private set
    @Volatile var position = 0.0
        private set
    var onEnd: (() -> Unit)? = null

    fun play(file: File) {
        stop()
        val info = Wav.info(file) ?: return
        val v = Voice(info)
        playing = file; position = 0.0
        thread(name = "take") {
            val n = 1024
            val fb = info.channels * info.bits / 8
            val bytes = ByteArray(n * fb)
            val l = FloatArray(n); val r = FloatArray(n)
            runCatching {
                RandomAccessFile(file, "r").use { raf ->
                    raf.seek(info.dataOffset)
                    var left = info.frames
                    while (!v.quit && left > 0) {
                        if (RING - (v.written - v.read) < n) { Thread.sleep(5); continue }
                        val m = minOf(n.toLong(), left).toInt()
                        raf.readFully(bytes, 0, m * fb)
                        Wav.decode(info, bytes, m, l, r)
                        var w = v.written
                        for (i in 0 until m) { val k = (w and (RING - 1L)).toInt(); v.l[k] = l[i]; v.r[k] = r[i]; w++ }
                        v.written = w
                        left -= m
                    }
                }
            }
            v.eof = true
        }
        current = v
    }

    /** the engine's thread: adds the next [n] frames into [outL], [outR] */
    fun mixInto(outL: FloatArray, outR: FloatArray, n: Int) {
        leaving?.let { if (add(it, outL, outR, n)) { it.quit = true; leaving = null } }
        val v = current ?: return
        if (add(v, outL, outR, n)) {
            v.quit = true
            if (current === v) { current = null; playing = null; onEnd?.invoke() }
        } else position = v.read.toDouble() / v.info.rate
    }

    /** true when this voice has nothing more to give */
    private fun add(v: Voice, outL: FloatArray, outR: FloatArray, n: Int): Boolean {
        val eof = v.eof
        val available = v.written - v.read
        // wait for a first cushion, so a recording never starts with a gap
        if (v.read == 0L && !eof && available < START) return false
        val m = minOf(n.toLong(), available).toInt()
        var at = v.read
        val total = v.fadeTotal
        for (i in 0 until m) {
            val g = if (total > 0) fadeGain(v.fadeDone++, total) else 1f
            val k = (at and (RING - 1L)).toInt()
            outL[i] += v.l[k] * g; outR[i] += v.r[k] * g
            at++
        }
        v.read = at
        return (total > 0 && v.fadeDone >= total) || (eof && v.written == at)
    }

    /** STOP SOUND: taper the recording to silence over [FADE_SECONDS], then end it */
    fun fadeOut() { current?.let { if (it.fadeTotal == 0) it.fadeTotal = (FADE_SECONDS * it.info.rate).toInt() } }

    /** the recording's own STOP: a 10 ms taper, and gone */
    fun stop() {
        val v = current ?: return
        current = null; playing = null
        v.fadeTotal = (0.010 * v.info.rate).toInt(); v.fadeDone = 0
        leaving?.quit = true
        leaving = v
    }

    companion object {
        const val FADE_SECONDS = 1.4
        private const val RING = 1 shl 16
        private const val START = 4096L
        /** 1 at the start, 0 at [total], smooth at both ends */
        fun fadeGain(i: Int, total: Int): Float {
            if (i >= total) return 0f
            val c = 0.5 + 0.5 * kotlin.math.cos(Math.PI * i / total)
            return (c * c).toFloat()
        }
    }
}
