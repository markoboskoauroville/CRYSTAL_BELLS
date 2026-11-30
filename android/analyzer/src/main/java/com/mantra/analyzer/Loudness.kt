package com.mantra.analyzer

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan

/**
 * EBU R128 / ITU BS.1770-4 loudness, ported from libebur128 (Jan Kokemüller, MIT), the library Analyzer.swift links:
 *  - the K-weighting filter: libebur128's coefficients for any sample rate (pre-filter × RLB high-pass, 4th order)
 *  - momentary (400 ms), short-term (3 s)
 *  - integrated: 400 ms blocks every 100 ms, absolute gate −70 LUFS, relative gate −10 LU
 *  - loudness range: 3 s blocks every 1 s, absolute gate −70, relative gate −20 LU, 10th to 95th percentile
 *  - true peak: libebur128's interpolator (49 taps, Hann-windowed sinc, 4× under 96 kHz), max with the sample peak
 * Two channels, both weight 1. Pure Kotlin.
 */
class Loudness(private val rate: Int, private val channels: Int = 2) {
    private val b = DoubleArray(5)
    private val a = DoubleArray(5)
    private val v = Array(channels) { DoubleArray(5) }
    private val samples100 = rate / 10
    private var subSum = 0.0            // weighted energy summed over channels in the current 100 ms
    private var subCount = 0
    private val subs = ArrayDeque<Double>()          // the last 30 sub-blocks' energy sums
    private val blocks = ArrayList<Double>()          // integrated gating blocks (mean square)
    private val stBlocks = ArrayList<Double>()        // loudness-range short-term blocks
    private var subsSinceSt = 0
    private var stStarted = false

    // true peak
    private val factor = if (rate < 96000) 4 else 2
    private val taps = 49
    private val delay = (taps + factor - 1) / factor
    private val coeff: Array<DoubleArray>
    private val index: Array<IntArray>
    private val z = Array(channels) { FloatArray(delay) }
    private var zi = 0
    val truePeakMax = DoubleArray(channels)
    val prevTruePeak = DoubleArray(channels)

    init {
        var f0 = 1681.974450955533
        val g = 3.999843853973347
        var q = 0.7071752369554196
        var k = tan(PI * f0 / rate)
        val vh = 10.0.pow(g / 20.0)
        val vb = vh.pow(0.4996667741545416)
        val pb = doubleArrayOf(0.0, 0.0, 0.0); val pa = doubleArrayOf(1.0, 0.0, 0.0)
        val rb = doubleArrayOf(1.0, -2.0, 1.0); val ra = doubleArrayOf(1.0, 0.0, 0.0)
        val a0 = 1.0 + k / q + k * k
        pb[0] = (vh + vb * k / q + k * k) / a0
        pb[1] = 2.0 * (k * k - vh) / a0
        pb[2] = (vh - vb * k / q + k * k) / a0
        pa[1] = 2.0 * (k * k - 1.0) / a0
        pa[2] = (1.0 - k / q + k * k) / a0
        f0 = 38.13547087602444
        q = 0.5003270373238773
        k = tan(PI * f0 / rate)
        ra[1] = 2.0 * (k * k - 1.0) / (1.0 + k / q + k * k)
        ra[2] = (1.0 - k / q + k * k) / (1.0 + k / q + k * k)
        b[0] = pb[0] * rb[0]
        b[1] = pb[0] * rb[1] + pb[1] * rb[0]
        b[2] = pb[0] * rb[2] + pb[1] * rb[1] + pb[2] * rb[0]
        b[3] = pb[1] * rb[2] + pb[2] * rb[1]
        b[4] = pb[2] * rb[2]
        a[0] = pa[0] * ra[0]
        a[1] = pa[0] * ra[1] + pa[1] * ra[0]
        a[2] = pa[0] * ra[2] + pa[1] * ra[1] + pa[2] * ra[0]
        a[3] = pa[1] * ra[2] + pa[2] * ra[1]
        a[4] = pa[2] * ra[2]
        // the interpolator's sub-filters
        val cl = Array(factor) { ArrayList<Double>() }
        val il = Array(factor) { ArrayList<Int>() }
        for (j in 0 until taps) {
            val m = j - (taps - 1) / 2.0
            var c = 1.0
            if (abs(m) > 1e-6) c = sin(m * PI / factor) / (m * PI / factor)
            c *= 0.5 * (1 - cos(2 * PI * j / (taps - 1)))
            if (abs(c) > 1e-6) { cl[j % factor].add(c); il[j % factor].add(j / factor) }
        }
        coeff = Array(factor) { cl[it].toDoubleArray() }
        index = Array(factor) { il[it].toIntArray() }
    }

    /** Adds frames of each channel (ch[c][0 until n]). */
    fun add(ch: Array<FloatArray>, n: Int) {
        for (c in 0 until channels) prevTruePeak[c] = 0.0
        for (i in 0 until n) {
            var e = 0.0
            for (c in 0 until channels) {
                val x = ch[c][i].toDouble()
                val s = v[c]
                s[0] = x - a[1] * s[1] - a[2] * s[2] - a[3] * s[3] - a[4] * s[4]
                val y = b[0] * s[0] + b[1] * s[1] + b[2] * s[2] + b[3] * s[3] + b[4] * s[4]
                s[4] = s[3]; s[3] = s[2]; s[2] = s[1]; s[1] = s[0]
                e += y * y
                // true peak: the sample itself and the interpolated points
                val ax = abs(x)
                if (ax > prevTruePeak[c]) prevTruePeak[c] = ax
                z[c][zi] = ch[c][i]
                for (f in 0 until factor) {
                    var acc = 0.0
                    val cf = coeff[f]; val ix = index[f]
                    for (t in cf.indices) {
                        var k = zi - ix[t]; if (k < 0) k += delay
                        acc += z[c][k] * cf[t]
                    }
                    val aa = abs(acc)
                    if (aa > prevTruePeak[c]) prevTruePeak[c] = aa
                }
            }
            zi++; if (zi == delay) zi = 0
            subSum += e; subCount++
            if (subCount == samples100) closeSub()
        }
        for (c in 0 until channels) if (prevTruePeak[c] > truePeakMax[c]) truePeakMax[c] = prevTruePeak[c]
    }

    private fun closeSub() {
        subs.addLast(subSum); if (subs.size > 30) subs.removeFirst()
        subSum = 0.0; subCount = 0
        if (subs.size >= 4) blocks.add(meanOf(4))
        subsSinceSt++
        if (!stStarted && subs.size == 30) { stStarted = true; stBlocks.add(meanOf(30)); subsSinceSt = 0 }
        else if (stStarted && subsSinceSt == 10) { stBlocks.add(meanOf(30)); subsSinceSt = 0 }
    }

    private fun meanOf(last: Int): Double {
        var s = 0.0; var k = 0
        val from = subs.size - last
        for (i in from until subs.size) { s += subs[i]; k++ }
        return s / (k * samples100)
    }

    private fun lufs(e: Double) = if (e <= 0) -70.0 else max(-70.0, -0.691 + 10 * log10(e))

    val momentary: Double get() = if (subs.size < 4) -70.0 else lufs(meanOf(4))
    val shortTerm: Double get() = if (subs.isEmpty()) -70.0 else lufs(meanOf(minOf(30, subs.size)) * minOf(30, subs.size) / 30.0)

    val integrated: Double get() {
        val absGate = 10.0.pow((-70.0 + 0.691) / 10.0)
        var sum = 0.0; var n = 0
        for (e in blocks) if (e >= absGate) { sum += e; n++ }
        if (n == 0) return -70.0
        val rel = sum / n * 10.0.pow(-10.0 / 10.0)
        var s2 = 0.0; var n2 = 0
        for (e in blocks) if (e >= absGate && e >= rel) { s2 += e; n2++ }
        return if (n2 == 0) -70.0 else lufs(s2 / n2)
    }

    val range: Double get() {
        val absGate = 10.0.pow((-70.0 + 0.691) / 10.0)
        val v = stBlocks.filter { it >= absGate }.sorted()
        if (v.isEmpty()) return 0.0
        val rel = v.average() * 10.0.pow(-20.0 / 10.0)
        val g = v.filter { it >= rel }
        if (g.isEmpty()) return 0.0
        val h = g[((g.size - 1) * 0.95 + 0.5).toInt()]
        val l = g[((g.size - 1) * 0.1 + 0.5).toInt()]
        return lufs(h) - lufs(l)
    }
}
