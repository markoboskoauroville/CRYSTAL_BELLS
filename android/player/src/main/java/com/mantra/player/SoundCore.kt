package com.mantra.player


/**
 * THE SOUND CORE, one interface for every engine of the series: the sample player ([Mixer], v1's sound) and the
 * modal model ([ModalCore]). The live engine, the recorder's offline render and the LIVE analysis all go through it,
 * and every implementation is deterministic: the same events at the same frames give the same samples.
 */
interface SoundCore {
    val rate: Int
    val frame: Long
    val active: Int
    /** a mallet strike: [velocity] 0…1, [height] 0 (low) … 1 (high on the bell), [angle] ±0.785 rad across it */
    fun strike(bell: Int, velocity: Float, height: Float = 0.5f, angle: Float = 0f)
    /** the model's named gap (LT, TR, LR by index): its tap gesture with the model's gap weights */
    fun handTap(gap: Int)
    /** v10, THE HAND BY POSITION: [weights] per bell (0…1) from where the finger is. A tap is the model's gesture … */
    fun handTapAt(id: Int, weights: FloatArray)
    /** … a touch held down: the hand eases in (0.4 s) and stays while the finger is down, follows it, eases out */
    fun handDown(id: Int, weights: FloatArray)
    fun handMove(id: Int, weights: FloatArray)
    fun handUp(id: Int)
    /** v15, A FINGER ON A BELL: after the strike its touch-down made, a touch that stays past 0.35 s damps the bell
     *  (contact grows over the hold; by ~2 s it is silent); release leaves whatever still rings, decaying normally */
    fun touchDown(id: Int, bell: Int, angle: Float)
    fun touchUp(id: Int)
    /** v15, the SOUND strip: a real parameter of the engine ([Param]) */
    fun setParam(p: Int, v: Double)
    /** v16, STOP SOUND: a whole hand laid on every bell at once (the [Contact] curve, from where its damping begins),
     *  held until all is silent; the room's tail is damped with it and the pure tone goes off. A strike lifts that
     *  bell's hand, so playing again sounds as always */
    fun stopAll()
    /** v19, for the live core only: compute all the time, also in silence, so the work never jumps at a strike */
    fun keepWarm() {}
    /** v24, for the live core only: its spaces come ready from [SpaceBank], never built on the audio thread */
    fun goLive() {}
    /** v24: frees what the core holds outside the Java heap (the spaces' convolvers and their threads) */
    fun close() {}
    /** v24: the space's tail can still be heard (a take keeps it to its end) */
    val spaceSounding: Boolean get() = false
    /** v20, for the cymatic picture: what each drawn mode is (see [Cymatics.INFO]); empty when the core has no modes */
    val visualInfo: FloatArray get() = FloatArray(0)
    /** … and its state now, re and im per slot, turned down by the doublet's mean pitch so only the slow beating remains */
    fun visual(out: FloatArray) {}
    fun toneOn(hz: Double)
    fun toneOff()
    fun render(outL: FloatArray, outR: FloatArray, n: Int)
    /** each bell's level now, 0…1, for the picture */
    fun levels(out: FloatArray)
    /** each bell's hand amount H now, 0…1 (how much the hands are changing it), for the picture */
    fun hands(out: FloatArray)
    /** each live hand's h now (0…1), by id, for drawing it; empty when there is none */
    fun handLevels(): Map<Int, Float>
}

/**
 * THE HANDS (v10), shared by both engines: every hand has per-bell weights and a movement h(t).
 *  - a TAP: the model's tap gesture (cycles at rate_hz, depth, raised-cosine ease at both ends: reference.py gesture_h);
 *  - a HOLD: h eases in over [ease] s from touch-down, stays 1 while held, eases out over [ease] s after release.
 * Hands with the same key are summed and clipped at 1 first (reference.py hand_H does this per gap), then each key adds
 * weight × h to every bell, and each bell's H is clipped at 1. Named gaps (the model's LT/TR/LR) are keys with the
 * model's gap weights, so the conformance test renders exactly as reference.py.
 */
class HandField(private val rate: Int, private val bells: Int,
                private val cycles: Double = 5.0, private val rateHz: Double = 0.8,
                private val depth: Double = 1.0, private val ease: Double = 0.4) {
    private class Hand(val id: Int, val key: String, var w: DoubleArray, val tap: Boolean, val t0: Double,
                       val cycles: Double, val rateHz: Double, val depth: Double, val ease: Double) {
        var upAt = -1.0; var hAtUp = 0.0
    }
    private val hands = ArrayList<Hand>(64)
    val tapSeconds: Double get() = cycles / rateHz
    private companion object { const val KEYS = 32 }
    val isEmpty: Boolean get() = hands.isEmpty()

    fun tap(id: Int, key: String, w: DoubleArray, t: Double, cycles: Double? = null, rateHz: Double? = null, depth: Double? = null, ease: Double? = null) {
        hands.add(Hand(id, key, w, true, t, cycles ?: this.cycles, rateHz ?: this.rateHz, depth ?: this.depth, ease ?: this.ease))
    }
    fun down(id: Int, w: DoubleArray, t: Double) { hands.add(Hand(id, "h$id", w, false, t, 0.0, 0.0, 1.0, ease)) }
    fun move(id: Int, w: DoubleArray) { for (h in hands) if (h.id == id && !h.tap && h.upAt < 0) h.w = w }
    fun up(id: Int, t: Double) { for (h in hands) if (h.id == id && !h.tap && h.upAt < 0) { h.hAtUp = h(h, t); h.upAt = t } }

    private fun h(e: Hand, t: Double): Double {
        val tt = t - e.t0
        if (tt < 0) return 0.0
        if (e.tap) {                                    // reference.py gesture_h
            val T = e.cycles / e.rateHz
            if (tt > T) return 0.0
            var E = 1.0
            if (tt < e.ease) E = 0.5 - 0.5 * kotlin.math.cos(Math.PI * tt / e.ease)
            else if (tt > T - e.ease) E = 0.5 - 0.5 * kotlin.math.cos(Math.PI * (T - tt) / e.ease)
            return E * e.depth * 0.5 * (1 - kotlin.math.cos(2 * Math.PI * e.rateHz * tt))
        }
        if (e.upAt >= 0) {
            val r = t - e.upAt
            return if (r >= e.ease) 0.0 else e.hAtUp * (0.5 + 0.5 * kotlin.math.cos(Math.PI * r / e.ease))
        }
        return if (tt < e.ease) 0.5 - 0.5 * kotlin.math.cos(Math.PI * tt / e.ease) else 1.0
    }

    // v19: fixed room for the gaps being summed, so the audio thread makes nothing new
    private val keys = arrayOfNulls<String>(KEYS); private val keyH = DoubleArray(KEYS); private val keyW = arrayOfNulls<DoubleArray>(KEYS)

    /** H per bell at time t */
    fun H(t: Double, out: DoubleArray) {
        java.util.Arrays.fill(out, 0.0)
        if (hands.isEmpty()) return
        var n = 0
        for (j in 0 until hands.size) {
            val e = hands[j]
            var i = 0
            while (i < n && keys[i] != e.key) i++
            if (i == n) {
                if (n == KEYS) continue
                keys[n] = e.key; keyH[n] = minOf(1.0, h(e, t)); keyW[n] = e.w; n++
            } else { keyH[i] = minOf(1.0, keyH[i] + h(e, t)); keyW[i] = e.w }
        }
        for (k in 0 until n) { val w = keyW[k]!!; for (b in 0 until minOf(bells, out.size)) if (b < w.size) out[b] += w[b] * keyH[k] }
        for (b in out.indices) out[b] = minOf(1.0, out[b])
    }

    fun levels(t: Double): Map<Int, Float> {
        if (hands.isEmpty()) return emptyMap()
        val m = HashMap<Int, Float>()
        for (e in hands) m[e.id] = maxOf(m[e.id] ?: 0f, h(e, t).toFloat())
        return m
    }

    /** a hand ends when its gesture is over or it has eased out after release */
    fun prune(t: Double) {
        if (hands.isEmpty()) return
        hands.removeAll { e ->
            if (e.tap) t - e.t0 > e.cycles / e.rateHz + 0.05 else e.upAt >= 0 && t - e.upAt > e.ease + 0.05
        }
    }
}

/** A gap between two bells, where the hand modulates the sound of both. */
/**
 * v15, THE CONTACT of a finger resting on a ringing bell. c(τ), τ = time since touch-down: 0 for the first [START] s
 * (a tap stays a tap), then ((τ − START) / RAMP)² up to 1 at START + RAMP = 2.0 s, then 1 while held; 0 after release.
 */
/** the SOUND strip's parameters (v15); each default reproduces the approved sound exactly */
object Param {
    const val HAND = 0      // the model's hand intensity I (1 = as measured; 3 default)
    const val MALLET = 1    // the mallet burst's gain (0.3162 = SOFT, default)
    const val RING = 2      // × every mode's T60 (1 natural)
    const val TONE = 3      // added to the strike height (0 natural; − darker, + brighter)
    const val BEAT = 4      // × the amplitude of each doublet's weaker partner, the B modes (1 natural)
    const val SPACE = 5     // v24: 0 dry, 1… the measured spaces of [Spaces.ALL] (v15–v23: 0 dry, 1 room, 2 sanctuary)
    // v24, the space's own settings (a long press on SPACE)
    const val WET = 6       // the space's level, 0…1 (amplitude of the wet sound beside the dry bells)
    const val PREDELAY = 7  // ms before the space answers
    const val LENGTH = 8    // the share of the space's own decay kept: 1, 0.75, 0.5, 0.25
    const val COLOUR = 9    // the space's colour: −1 warm, 0 natural, +1 airy
    const val BYPASS = 10   // v25: 1 while SPACE is held: the space is muted (smoothly) and comes back on release
    const val COUNT = 11
    val NAMES = arrayOf("HAND", "MALLET", "RING", "TONE", "BEAT", "SPACE", "LEVEL", "PRE-DELAY", "LENGTH", "COLOUR", "BYPASS")
}

object Contact {
    const val START = 0.35
    const val RAMP = 1.65
    /** per-mode extra damping (1/s) at full contact on a frequency band and an antinode: D0 · (f / f1)^SLOPE */
    const val D0 = 20.0
    const val SLOPE = 0.8
    /** the node member of a doublet still feels this much of it */
    const val NODE_FLOOR = 0.15
    /** the whole hand: broadband damping, × c⁴ (only near full contact) */
    const val BROAD = 12.0
    /** v16, STOP SOUND: how long the hands stay on the glass, counted on the curve above (they start at [START]) */
    const val STOP_SECONDS = 3.0
    fun c(tau: Double): Double = if (tau < START) 0.0 else minOf(1.0, (tau - START) / RAMP).let { it * it }
}

class GapSpec(val a: Int, val b: Int, val area: Area, val key: String = "")


