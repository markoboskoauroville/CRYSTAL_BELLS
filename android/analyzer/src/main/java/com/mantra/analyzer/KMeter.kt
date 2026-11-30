package com.mantra.analyzer

import kotlin.math.pow
import kotlin.math.sqrt

/**
 * x42 jmeters Kmeterdsp (Fons Adriaensen, Robin Gareus; GPL-2.0+), as Analyzer.swift uses it: RMS by two ballistic
 * filters (ω = 9.72 / fs, the second updated every 4th sample), digital peak held 0.5 s then falling 15 dB/s.
 * read() returns the highest RMS since the last read, as the original.
 */
class KMeter(private val fsamp: Float) {
    private val omega = 9.72f / fsamp
    private val hold = (0.5f * fsamp + 0.5f).toInt()
    private var z1 = 0f; private var z2 = 0f
    private var rms = 0f; private var peak = 0f
    private var cnt = 0; private var fpp = 0; private var fall = 0f
    private var flag = false
    private var phase = 0

    fun process(p: FloatArray, n: Int) {
        if (n <= 0) return
        if (fpp != n) {
            fall = 10f.pow(-0.05f * 15f * (n / fsamp))
            fpp = n
        }
        var t = 0f
        var a = z1.coerceIn(0f, 50f)
        var b = z2.coerceIn(0f, 50f)
        for (i in 0 until n) {
            val s = p[i] * p[i]
            if (t < s) t = s
            a += omega * (s - a)
            phase++
            if (phase == 4) { phase = 0; b += 4 * omega * (a - b) }
        }
        if (a.isNaN()) a = 0f
        if (b.isNaN()) b = 0f
        if (!t.isFinite()) t = 0f
        z1 = a + 1e-20f; z2 = b + 1e-20f
        val s = sqrt(2f * b)
        t = sqrt(t)
        if (flag) { rms = s; flag = false } else if (s > rms) rms = s
        if (t >= peak) { peak = t; cnt = hold }
        else if (cnt > 0) cnt -= fpp
        else { peak *= fall; peak += 1e-10f }
    }

    /** (rms, peak), linear; resets the RMS maximum */
    fun read(): Pair<Float, Float> { flag = true; return rms to peak }
}
