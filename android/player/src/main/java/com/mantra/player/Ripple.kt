package com.mantra.player

import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

/**
 * THE STOP RIPPLE (v23): on S a few thin rings leave the key at once, travel out and come back into it, while the hands
 * on the glass take the sound away. One breath: out fast, turning at about 0.4 of the way, home to nothing at the end,
 * which falls where the taper has become silent. Pure numbers; the app draws them.
 */
object Ripple {
    const val MILLIS = 1600
    const val RINGS = 4
    /** each ring leaves a little after the one before it; all arrive home together */
    private const val LAG = 0.055

    /** ring [i]'s radius as a share of the widest, at [p] (0 … 1) of the gesture; below 0: not yet there */
    fun radius(i: Int, p: Double): Double {
        val q = (p - i * LAG) / (1 - i * LAG)
        if (q <= 0.0 || q >= 1.0) return if (p >= 1.0 || q == 0.0) 0.0 else -1.0
        return (1 - 0.13 * i) * sin(PI * q.pow(0.75))
    }

    /** ring [i]'s strength (0 … 1): there at once, fading as it comes home */
    fun strength(i: Int, p: Double): Double {
        if (p <= 0.0 || p >= 1.0) return 0.0
        val home = if (p < 0.6) 1.0 else ((1 - p) / 0.4).let { it * it * (3 - 2 * it) }
        return (1 - 0.2 * i) * minOf(1.0, 0.35 + p / 0.04) * home
    }
}
