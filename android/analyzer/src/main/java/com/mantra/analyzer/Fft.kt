package com.mantra.analyzer

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sin

/**
 * A radix-2 complex FFT (iterative, in place), standing in for Apple's vDSP_fft_zrip. Its output is the textbook
 * transform, which is vDSP's divided by 2: Analyzer.swift and Spek.swift divide vDSP's by 2 before taking power,
 * so the dB below are the Mac app's dB.
 */
class Fft(val nbits: Int) {
    val n = 1 shl nbits
    private val cs = FloatArray(n / 2) { cos(2.0 * PI * it / n).toFloat() }
    private val sn = FloatArray(n / 2) { sin(2.0 * PI * it / n).toFloat() }
    private val rev = IntArray(n).also { r ->
        for (i in 0 until n) {
            var x = i; var y = 0
            for (b in 0 until nbits) { y = (y shl 1) or (x and 1); x = x shr 1 }
            r[i] = y
        }
    }
    private val re = FloatArray(n)
    private val im = FloatArray(n)

    fun transform(re: FloatArray, im: FloatArray) {
        for (i in 0 until n) {
            val j = rev[i]
            if (j > i) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var size = 2
        while (size <= n) {
            val half = size / 2
            val step = n / size
            var start = 0
            while (start < n) {
                var k = 0
                for (j in start until start + half) {
                    val wr = cs[k]; val wi = -sn[k]
                    val xr = re[j + half]; val xi = im[j + half]
                    val tr = wr * xr - wi * xi
                    val ti = wr * xi + wi * xr
                    re[j + half] = re[j] - tr; im[j + half] = im[j] - ti
                    re[j] += tr; im[j] += ti
                    k += step
                }
                start += size
            }
            size *= 2
        }
    }

    /**
     * Analyzer.swift fft(): power dB per bin (n/2) of x · window, with the window's coherent gain taken off so a
     * full-scale sine reads 0 dB: 10·log10(|X|² / (k²/4)), k = n · 0.35875 (Blackman–Harris).
     */
    fun powerDb(x: FloatArray, window: FloatArray, coherent: Float = 0.35875f): FloatArray {
        for (i in 0 until n) { re[i] = x[i] * window[i]; im[i] = 0f }
        transform(re, im)
        val k = n * coherent
        val den = k * k / 4f
        val half = n / 2
        return FloatArray(half) { b ->
            val r = re[b]; val i = if (b == 0) 0f else im[b]
            (10.0 * log10(max(((r * r + i * i) / den).toDouble(), 1e-14))).toFloat()
        }
    }

    companion object {
        /** Spek's 4-term Blackman–Harris, as Analyzer.swift reset(). */
        fun blackmanHarris(n: Int) = FloatArray(n) { i ->
            val c = 2.0 * PI * i / n
            (0.35875 - 0.48829 * cos(c) + 0.14128 * cos(2 * c) - 0.01168 * cos(3 * c)).toFloat()
        }
    }
}
