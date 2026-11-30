package com.mantra.analyzer

// Port of Live.swift's Ring: stereo frames, written by a source (the instrument, the microphone, a take), read by the
// analysis at its own position. Pure Kotlin: no Android imports (tested on the runner).

/** A reader's position in a [Ring]. */
class Cursor(var pos: Long = 0)

class Ring(val cap: Int = 1 shl 19) {
    private val l = FloatArray(cap)
    private val r = FloatArray(cap)
    private val lock = Any()
    private var written = 0L

    fun write(pl: FloatArray, pr: FloatArray, n: Int, off: Int = 0) {
        synchronized(lock) {
            var w = (written % cap).toInt()
            for (i in 0 until n) {
                l[w] = pl[off + i]; r[w] = pr[off + i]
                w++; if (w == cap) w = 0
            }
            written += n
        }
    }

    /** Frames from the cursor (advanced); missing frames come back as silence. Returns how many were real. */
    fun read(c: Cursor, ol: FloatArray, or: FloatArray, n: Int): Int {
        var avail: Int
        synchronized(lock) {
            val w = written
            if (w - c.pos > cap / 2) c.pos = w - n                  // far behind: catch up
            avail = maxOf(0L, minOf(n.toLong(), w - c.pos)).toInt()
            var p = (c.pos % cap).toInt()
            for (i in 0 until avail) {
                ol[i] = l[p]; or[i] = r[p]
                p++; if (p == cap) p = 0
            }
        }
        for (i in avail until n) { ol[i] = 0f; or[i] = 0f }
        c.pos += avail
        return avail
    }

    fun fill(): Long = synchronized(lock) { written }
}
