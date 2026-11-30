package com.mantra.player

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * INTERFERENCE (v20), WAVES NORMAL: each bell sends circular waves into one shared field and the fields ADD, with their
 * signs (the principle of superposition): crest on crest is brighter, crest on trough is dark, and bells of different
 * pitch make fringes that wander.
 *
 *   u(p, t) = Σ over the bells  a_b(t − r_b / c) · cos(2π r_b / λ_b − 2π f'_b t) / √(1 + r_b / r0)
 *
 * PHYSICS: λ ∝ 1 / f with one speed c for all (sound in air); each wave arrives late by its distance (a strike, STOP
 * or a resting finger travel outward as a front); the spreading loss 1/√r of waves on a surface; a_b is the size of the
 * bell's fundamental pair taken from the engine's own state, so their beating at its true rate shows as bright and
 * faint rings. ART: wavelengths and speed are chosen for the eye (c is about 0.13 of the screen's width a second, the
 * waves turn 240 times slower than the sound); no reflections from walls or from the glass.
 */
object Interference {
    const val BELLS = 3
    /** the sound is slowed this many times for the waves' own turning */
    const val SLOW = 240.0
    /** the wavelength at 196.96 Hz, in picture widths */
    const val LAMBDA_REF = 0.17
    const val F_REF = 196.96
    /** one speed for every pitch, picture widths per second */
    const val SPEED = LAMBDA_REF * F_REF / SLOW
    /** the loudness remembered: [STEPS] samples [STEP] seconds apart */
    const val STEPS = 64
    const val STEP = 0.125
    const val R0 = 0.12

    fun wavelength(f: Double): Double = LAMBDA_REF * F_REF / f

    /** the last 8 s of each bell's size, so a point far away still shows what the bell did earlier */
    class History {
        private val ring = Array(BELLS) { FloatArray(STEPS * 2) }
        private var head = 0
        private var last = Double.NaN

        fun push(t: Double, a: FloatArray) {
            if (last.isNaN() || t - last > STEPS * STEP || t < last) { for (r in ring) r.fill(0f); last = t - STEP }
            var guard = 0
            while (t - last >= STEP && guard++ < ring[0].size) {
                head = (head + 1) % ring[0].size; last += STEP
                for (b in 0 until BELLS) ring[b][head] = a[b]
            }
        }

        /** bell [b]'s size [delay] seconds before [t] (the newest push), between the remembered samples */
        fun at(b: Int, delay: Double, t: Double, now: Float): Float {
            val since = t - last
            if (delay <= since) return if (since <= 0) now else (now + (ring[b][head] - now) * (delay / since)).toFloat()
            val back = (delay - since) / STEP
            val i = back.toInt(); if (i >= ring[0].size - 1) return 0f
            val n = ring[0].size
            val x = ring[b][((head - i) % n + n) % n]; val y = ring[b][((head - i - 1) % n + n) % n]
            return (x + (y - x) * (back - i)).toFloat()
        }
    }

    /** bell [b]'s size now: its fundamental pair, the two partners added as they are (their beat), lifted for the eye */
    fun sources(info: FloatArray, state: FloatArray, size: FloatArray, pitch: DoubleArray) {
        for (b in 0 until BELLS) {
            var low = Float.MAX_VALUE
            for (k in 0 until Cymatics.MODES) { val f = info[(b * Cymatics.MODES + k) * Cymatics.INFO + 3]; if (f > 0 && f < low) low = f }
            var re = 0.0; var im = 0.0
            for (k in 0 until Cymatics.MODES) { val i = b * Cymatics.MODES + k; if (info[i * Cymatics.INFO + 3] == low) { re += state[2 * i]; im += state[2 * i + 1] } }
            val m = hypot(re, im)
            size[b] = if (m < 2e-4) 0f else minOf(1.2, m.pow(0.6)).toFloat()
            pitch[b] = if (low == Float.MAX_VALUE) F_REF else low.toDouble()
        }
    }

    /** one source's wave at distance [r] (picture widths) from it: the same line the shader computes */
    fun wave(size: Double, r: Double, f: Double, t: Double): Double =
        size * cos(2 * PI * (r / wavelength(f) - (f / SLOW) * t)) / sqrt(1 + r / R0)
}
