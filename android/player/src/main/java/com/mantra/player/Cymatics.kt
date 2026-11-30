package com.mantra.player

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * CYMATIC SHAPES (v20): the surface of water in each bell, seen from above, calculated from the bell's own sounding
 * modes. Sources and formulas: docs/CYMATICS.md in the private repository.
 *
 *   height(r, θ) = Σ over the modes  A_k(t) · J_n(κ_k r) · cos(n (θ − θ_k))
 *
 * Where the figures of neighbouring bells overlap their heights ADD, with their signs (superposition): the lines of
 * the sum are new figures, made by interference.
 *
 * PHYSICS: n, the number of the mode round the rim (2n points that move, 2n still); θ_k = 0 for one partner of a
 * doublet and π/2n for the other; J_n, the Bessel function every free round surface (water, drum skin) stands in;
 * κ_k growing as f^(2/3), the short-wave water dispersion (Faraday's ripple length ∝ f^(−2/3)); A_k from the engine's
 * own mode state, so strike place, beating of a doublet at its true rate, ringing out, STOP and a resting finger all
 * show. ART: the ripple length is magnified some tens of times, the motion between modes of different pitch is slowed
 * to a few seconds, faint modes are lifted (power 0.6), and the lines are drawn as light where the surface stands still.
 */
object Cymatics {
    const val BELLS = 3
    /** the strongest modes of each bell that are drawn */
    const val MODES = 6
    const val SLOTS = BELLS * MODES
    /** per slot in [SoundCore.visualInfo]: n, frequency, orientation, the doublet's mean frequency */
    const val INFO = 4
    /** κR of a 196.96 Hz mode (bell 1's fundamental): a rosette with one ring */
    const val KAPPA_REF = 6.5
    const val F_REF = 196.96
    const val KAPPA_MAX = 34.0
    /** the slow visual turn between modes: cycles per second at [F_REF], growing with the square root of the pitch */
    const val TURN = 0.08
    /** the Bessel table: x 0 … [X_MAX] over [TABLE] columns, one row per order n 0 … [ORDERS] − 1 */
    const val TABLE = 1024
    const val ORDERS = 8
    const val X_MAX = 72.0
    /** a bell's figure is drawn out to this many of its radii, so neighbouring figures overlap and interfere */
    const val REACH = 2.1

    /** J_n(x) = 1/π ∫0..π cos(nτ − x sin τ) dτ (trapezium; for these x exact to better than 1e-9) */
    fun bessel(n: Int, x: Double): Double {
        val steps = 200
        var s = 0.5 * (1.0 + cos(n * PI))
        for (i in 1 until steps) { val t = PI * i / steps; s += cos(n * t - x * sin(t)) }
        return s / steps
    }

    fun kappaR(f: Double): Double = minOf(KAPPA_MAX, KAPPA_REF * (f / F_REF).pow(2.0 / 3.0))

    /**
     * The shader's numbers for time [t] from the engine's snapshot [state] (re, im per slot): into [modes] four per slot
     * (signed amplitude, n, κR, orientation), into [mags] its size without sign, into [strength] each bell's presence.
     */
    fun uniforms(info: FloatArray, state: FloatArray, t: Double, modes: FloatArray, mags: FloatArray, strength: FloatArray) {
        for (b in 0 until BELLS) {
            var sum = 0.0
            // the bell's first-listed fundamental (its strongest mode in the model) is the clock the others turn against
            var lead = b * MODES; var low = Float.MAX_VALUE
            for (k in 0 until MODES) { val i = b * MODES + k; val fc = info[i * INFO + 3]; if (fc > 0 && fc < low) { low = fc; lead = i } }
            val leadPhase = phase(info, state, lead, t)
            for (k in 0 until MODES) {
                val i = b * MODES + k
                val re = state[2 * i].toDouble(); val im = state[2 * i + 1].toDouble()
                val m = sqrt(re * re + im * im)
                sum += m * m
                val shown = if (m < 2e-4) 0.0 else minOf(1.2, m.pow(0.6))
                val turn = if (shown == 0.0) 0.0 else phase(info, state, i, t) - leadPhase
                modes[4 * i] = (shown * cos(turn)).toFloat()
                modes[4 * i + 1] = info[i * INFO]
                modes[4 * i + 2] = kappaR(info[i * INFO + 1].toDouble()).toFloat()
                modes[4 * i + 3] = info[i * INFO + 2]
                mags[i] = shown.toFloat()
            }
            val s = sqrt(sum)
            strength[b] = if (s < 2e-3) 0f else minOf(1.0, s.pow(0.45)).toFloat()
        }
    }

    private fun phase(info: FloatArray, state: FloatArray, i: Int, t: Double): Double =
        atan2(state[2 * i + 1].toDouble(), state[2 * i].toDouble()) + 2 * PI * TURN * sqrt(info[i * INFO + 3] / F_REF) * t
}
