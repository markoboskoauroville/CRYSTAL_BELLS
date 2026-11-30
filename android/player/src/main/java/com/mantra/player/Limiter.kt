package com.mantra.player

import kotlin.math.abs
import kotlin.math.exp

/**
 * THE MASTER LIMITER (v19), the last thing before the phone: whatever is struck, nothing leaves above [CEILING]
 * (−1 dBFS since v22; −6 before), neither a sample nor the wave between two samples (the true peak: it also looks at
 * three points between each pair of samples). It looks [LOOK] samples ahead (4 ms), so it turns the level down smoothly BEFORE a peak arrives instead of
 * cutting the peak's top off (which is what distortion is), and lets it come back slowly (0.35 s), so it does not pump.
 * While the signal is under the ceiling the gain is exactly 1: a single strike passes untouched, only 4 ms later.
 *
 * How the guarantee holds: for every sample the gain it needs is taken; the smallest of the last [LOOK] + 1 needs is
 * held (instant down, slow up), and the applied gain is the average of the last [LOOK] held values. Every one of those
 * values has seen the sample now leaving, so their average is never above what that sample needs. No allocation here.
 */
class Limiter(rate: Int) {
    private val delayL = FloatArray(LOOK)
    private val delayR = FloatArray(LOOK)
    private val held = DoubleArray(LOOK) { 1.0 }
    private var sum = LOOK.toDouble()
    private var env = 1.0
    private var pos = 0
    private var index = 0L
    // the sliding minimum: a queue of (index, need) with needs rising from front to back
    private val qAt = LongArray(LOOK + 2)
    private val qNeed = DoubleArray(LOOK + 2)
    private var qFront = 0
    private var qSize = 0
    private val release = 1.0 - exp(-1.0 / (RELEASE_SECONDS * rate))
    // the last [TAPS] input samples and the windowed-sinc weights for the points 1/4, 1/2 and 3/4 between two of them
    private val pastL = FloatArray(TAPS)
    private val pastR = FloatArray(TAPS)
    private var pastAt = 0
    private val between: Array<FloatArray> = Array(3) { p ->
        val frac = (p + 1) / 4.0
        val w = DoubleArray(TAPS) { j ->
            val t = j - (TAPS / 2 - 1) - frac
            kotlin.math.sin(Math.PI * t) / (Math.PI * t) * (0.5 + 0.5 * kotlin.math.cos(Math.PI * t / (TAPS / 2)))
        }
        val sum = w.sum()
        FloatArray(TAPS) { (w[it] / sum).toFloat() }
    }

    /** the smallest gain applied since [resetStats] (1 = never touched), and how often the last guard had to act (0) */
    @Volatile var minGain = 1f
        private set
    var guarded = 0L
        private set
    /** the gain applied to the last sample, for the tests */
    var gain = 1.0
        private set

    fun resetStats() { minGain = 1f }

    fun process(l: FloatArray, r: FloatArray, n: Int) {
        var low = minGain
        val size = qAt.size
        for (i in 0 until n) {
            var xl = l[i]; var xr = r[i]
            if (!(abs(xl) < 1e6f)) xl = 0f                       // never let a broken number through
            if (!(abs(xr) < 1e6f)) xr = 0f
            var a = maxOf(abs(xl), abs(xr))
            pastL[pastAt] = xl; pastR[pastAt] = xr
            pastAt = (pastAt + 1) and (TAPS - 1)                 // now the oldest
            for (p in 0 until 3) {
                val w = between[p]; var sl = 0f; var sr = 0f
                for (j in 0 until TAPS) { val k = (pastAt + j) and (TAPS - 1); sl += w[j] * pastL[k]; sr += w[j] * pastR[k] }
                // these points lie a few samples back, well inside the look-ahead, so their need still arrives in time
                a = maxOf(a, abs(sl), abs(sr))
            }
            val need = if (a > TARGET) (TARGET / a).toDouble() else 1.0
            while (qSize > 0 && qNeed[(qFront + qSize - 1) % size] >= need) qSize--
            qAt[(qFront + qSize) % size] = index; qNeed[(qFront + qSize) % size] = need; qSize++
            while (qAt[qFront] < index - LOOK) { qFront = (qFront + 1) % size; qSize-- }
            val floor = qNeed[qFront]
            env = if (floor < env) floor else env + (floor - env) * release
            sum += env - held[pos]; held[pos] = env
            val g = if (sum > LOOK - 1e-9) 1.0 else sum / LOOK
            var yl = (delayL[pos] * g).toFloat(); var yr = (delayR[pos] * g).toFloat()
            delayL[pos] = xl; delayR[pos] = xr
            if (abs(yl) > CEILING || abs(yr) > CEILING) {           // arithmetic guard; the tests require it never acts
                guarded++; yl = yl.coerceIn(-CEILING, CEILING); yr = yr.coerceIn(-CEILING, CEILING)
            }
            l[i] = yl; r[i] = yr
            gain = g
            if (g < low) low = g.toFloat()
            index++
            pos++
            if (pos == LOOK) {
                pos = 0
                var s = 0.0; for (k in 0 until LOOK) s += held[k]        // no drift in the running sum
                sum = s
            }
        }
        minGain = low
    }

    companion object {
        /** −1 dBFS, the loudest the app ever gives the phone */
        const val CEILING = 0.89125094f
        /** −1.1 dBFS, where the gain aims (samples and the points between them) */
        const val TARGET = 0.8810489f
        private const val TAPS = 16
        const val LOOK = 192
        const val RELEASE_SECONDS = 0.35
    }
}
