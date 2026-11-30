package com.mantra.player

import kotlin.math.PI
import kotlin.math.exp

/**
 * SPACE (v24): a real place around the bells, by convolution with its measured impulse response ([Spaces], the native
 * FFTConvolver). DRY (0, the default, the measured bells) does not touch the signal at all.
 *
 *  bells (mono) → pre-delay → convolver of the space (one input, its left and right) → colour → × level → added to the
 *  dry bells. Everything changes without a click:
 *  - a new space: the bells go into the new one over 30 ms while they leave the old one, and the old one's tail fades
 *    over 1.5 s (rings out, shortened); a third change meanwhile hurries the oldest away in 50 ms;
 *  - level, colour and pre-delay glide (pre-delay crossfades between the old and the new delay over 30 ms);
 *  - S (stop): the space loses its sound on the stop's own curve (in and out), and a strike after it starts in a fresh,
 *    silent copy of the space (a spare), so the hushed tail never comes back.
 * The live core takes its convolvers ready from [SpaceBank]; any other (a take's render, a test) makes them itself. The
 * convolver's result does not depend on which, so a take is what was heard.
 */
class Reverb(private val rate: Int) {
    /** set by the live core ([SoundCore.goLive]) */
    var live = false

    private class Slot {
        var h = 0L; var key = -1
        var inGain = 0f; var inTarget = 0f; var inStep = 0f
        var outGain = 0f; var outStep = 0f            // outStep > 0: fading out
        var len = 0; var zeroFed = 0
        val l = FloatArray(BLOCK); val r = FloatArray(BLOCK)
    }
    private val slots = Array(3) { Slot() }
    private var cur = -1                               // index of the current space's slot, −1 = none (dry)
    private var space = 0; private var length = 0
    private val xin = FloatArray(BLOCK); private val feed = FloatArray(BLOCK)
    private val wetL = FloatArray(BLOCK); private val wetR = FloatArray(BLOCK)

    // the space's settings, each gliding to its target
    private var level = 0.5f; private var levelTarget = 0.5f
    private var colour = 1f; private var colourTarget = 1f
    // v25: SPACE held = bypassed: the wet sound glides out over 40 ms (the space keeps listening) and back on release
    private var bypass = 1f; private var bypassTarget = 1f
    private var lpL = 0f; private var lpR = 0f
    private val lpA = (1 - exp(-2 * PI * 1200.0 / rate)).toFloat()
    private val delay = FloatArray(DELAY); private var dPos = 0
    private var tapA = 0; private var tapB = 0; private var tapX = 1f   // tapX 1 = only tap B
    private var predelayTarget = 0

    // S: the hush
    private var hushFrames = -1L
    private var hushGain = 1f
    private var dirty = false                          // the current slot holds sound from before the hush

    /** true while it adds anything */
    val active: Boolean get() = cur >= 0 || slots.any { it.h != 0L } || hushFrames >= 0 || hushGain < 1f
    /** true while a tail can still be heard */
    val sounding: Boolean get() = slots.any { it.h != 0L && it.zeroFed < it.len && it.outGain > 0f } && hushGain > 0f

    fun setParam(p: Int, v: Double) {
        when (p) {
            Param.SPACE -> select(v.toInt().coerceIn(0, Spaces.ALL.size), length)
            Param.LENGTH -> select(space, Spaces.lengthIndex(v))
            Param.WET -> levelTarget = v.toFloat().coerceIn(0f, 1f)
            Param.COLOUR -> colourTarget = (1.0 + 0.6 * v.coerceIn(-1.0, 1.0)).toFloat()
            Param.BYPASS -> bypassTarget = if (v >= 0.5) 0f else 1f
            Param.PREDELAY -> predelayTarget = (v * rate / 1000).toInt().coerceIn(0, DELAY - BLOCK - 1)
        }
    }

    private fun obtain(key: Int): Long {
        if (!Spaces.available) return 0
        if (live) { val h = SpaceBank.take(key); if (h != 0L) return h; SpaceBank.misses++ }
        return Spaces.build(key / 4, key % 4)
    }

    private fun free(s: Slot) {
        if (s.h != 0L) { if (live) SpaceBank.release(s.h) else ConvolverNative.destroy(s.h) }
        s.h = 0L; s.key = -1; s.outGain = 0f; s.outStep = 0f; s.inGain = 0f; s.inTarget = 0f
    }

    /** the current space leaves (its input over 30 ms, its tail over [fadeSeconds]) */
    private fun retire(fadeSeconds: Double) {
        if (cur < 0) return
        val s = slots[cur]
        s.inTarget = 0f; s.inStep = 1f / (0.030f * rate)
        s.outStep = (s.outGain / (fadeSeconds * rate)).toFloat().coerceAtLeast(1e-9f)
        cur = -1
    }

    private fun select(newSpace: Int, newLength: Int) {
        if (newSpace == space && newLength == length && (cur >= 0 || newSpace == 0)) return
        space = newSpace; length = newLength
        // an older one still fading goes quickly
        for (i in slots.indices) if (i != cur && slots[i].h != 0L) slots[i].outStep = maxOf(slots[i].outStep, slots[i].outGain / (0.050f * rate))
        retire(1.5)
        if (space == 0) return
        val key = Spaces.key(space, length)
        val h = obtain(key)
        if (h == 0L) return
        var i = slots.indexOfFirst { it.h == 0L }
        if (i < 0) { i = slots.indices.minBy { slots[it].outGain }; free(slots[i]) }
        val s = slots[i]
        s.h = h; s.key = key; s.len = (Spaces.ALL[space - 1].seconds * Spaces.LENGTHS[length] * rate).toInt() + Spaces.TAIL * 2
        s.zeroFed = 0; s.inGain = 0f; s.inTarget = 1f; s.inStep = 1f / (0.030f * rate); s.outGain = 1f; s.outStep = 0f
        cur = i
        // a new space holds nothing from before a stop
        dirty = false; if (hushFrames < 0) hushGain = 1f
    }

    /** v16/v24: S hushes the space on the stop's curve; a strike ends the hush ([on] false) */
    fun hush(on: Boolean) {
        if (on) {
            hushFrames = 0L
            if (cur >= 0) { dirty = true; if (live) SpaceBank.ask(slots[cur].key) }
            return
        }
        if (hushFrames < 0 && !dirty && hushGain >= 1f) return
        hushFrames = -1L
        // what still sounds keeps the level the hush has brought it to (the current space too, if it is replaced)
        for (k in slots.indices) if (slots[k].h != 0L && (k != cur || dirty)) slots[k].outGain *= hushGain
        if (cur >= 0 && dirty) {
            // the space still holds the hushed sound: a fresh, silent one takes over, the hushed one goes on fading
            val old = cur
            val h = obtain(slots[old].key)
            val o = slots[old]
            if (h == 0L) o.outGain = 1f
            else {
                o.inGain = 0f; o.inTarget = 0f
                o.outStep = maxOf(o.outGain / (0.3f * rate), 1e-9f)
                var i = slots.indexOfFirst { it.h == 0L }
                if (i < 0) { i = slots.indices.filter { it != old }.minBy { slots[it].outGain }; free(slots[i]) }
                val s = slots[i]
                s.h = h; s.key = o.key; s.len = o.len; s.zeroFed = 0
                s.inGain = 0f; s.inTarget = 1f; s.inStep = 1f / (0.002f * rate); s.outGain = 1f; s.outStep = 0f
                cur = i
            }
        }
        dirty = false
        hushGain = 1f
    }

    fun close() { for (s in slots) free(s); cur = -1 }

    fun process(l: FloatArray, r: FloatArray, n: Int) {
        var off = 0
        while (off < n) { val m = minOf(BLOCK, n - off); block(l, r, off, m); off += m }
    }

    private fun block(l: FloatArray, r: FloatArray, off: Int, n: Int) {
        if (!active) return
        // the hush: the stop's contact curve, from where its damping begins; silent at the end of the ramp
        var hEnd = hushGain
        if (hushFrames >= 0) {
            val tau = (hushFrames + n).toDouble() / rate
            val c = Contact.c(Contact.START + tau)
            // (1 − c)⁶: the space falls as fast as the bells under the hands (−30 dB by 1.1 s), silent at 1.65 s
            val q = (1 - c) * (1 - c) * (1 - c); hEnd = (q * q).toFloat()
            hushFrames += n
            if (Contact.START + tau > Contact.STOP_SECONDS) hushFrames = -1L     // stays silent until clean or struck
        } else if (hushGain < 1f) {
            // the hush is over: once the space holds nothing of the old sound, it listens again (over 50 ms)
            if (cur < 0 || slots[cur].zeroFed >= slots[cur].len) { dirty = false; hEnd = minOf(1f, hushGain + n / (0.050f * rate)) }
        }
        val hStep = (hEnd - hushGain) / n
        // the bells, mono, through the pre-delay (two taps crossfading when it changes)
        if (predelayTarget != tapB && tapX >= 1f) { tapA = tapB; tapB = predelayTarget; tapX = 0f }
        val xStep = 1f / (0.030f * rate)
        var h = hushGain
        for (i in 0 until n) {
            delay[dPos] = (l[off + i] + r[off + i]) * 0.5f
            val a = delay[(dPos - tapA + DELAY) % DELAY]; val b = delay[(dPos - tapB + DELAY) % DELAY]
            if (tapX < 1f) tapX = minOf(1f, tapX + xStep)
            h += hStep
            xin[i] = (a + (b - a) * tapX) * h
            dPos++; if (dPos == DELAY) dPos = 0
        }
        java.util.Arrays.fill(wetL, 0, n, 0f); java.util.Arrays.fill(wetR, 0, n, 0f)
        for (k in slots.indices) {
            val s = slots[k]
            if (s.h == 0L) continue
            var g = s.inGain; var any = false
            for (i in 0 until n) {
                if (g < s.inTarget) g = minOf(s.inTarget, g + s.inStep) else if (g > s.inTarget) g = maxOf(s.inTarget, g - s.inStep)
                val v = xin[i] * g; feed[i] = v; if (v != 0f) any = true
            }
            s.inGain = g
            if (any) s.zeroFed = 0 else s.zeroFed += n
            ConvolverNative.process(s.h, feed, s.l, s.r, n)
            var o = s.outGain
            for (i in 0 until n) {
                if (s.outStep > 0f) o = maxOf(0f, o - s.outStep)
                wetL[i] += s.l[i] * o; wetR[i] += s.r[i] * o
            }
            s.outGain = o
            // gone: faded out, or a retired one that has heard nothing for longer than it can ring
            if (k != cur && (o <= 0f || (s.inTarget == 0f && s.zeroFed >= s.len))) free(s)
        }
        // colour (a tilt about 1.2 kHz: below 1 warmer, above 1 airier, exactly 1 untouched) and level, then the hush
        val cStep = (colourTarget - colour) / n; val lStep = (levelTarget - level) / n
        var cc = colour; var lv = level; h = hushGain
        val bStep = 1f / (0.040f * rate); var by = bypass
        for (i in 0 until n) {
            cc += cStep; lv += lStep; h += hStep
            if (by < bypassTarget) by = minOf(bypassTarget, by + bStep) else if (by > bypassTarget) by = maxOf(bypassTarget, by - bStep)
            lpL += lpA * (wetL[i] - lpL); lpR += lpA * (wetR[i] - lpR)
            val yl = lpL + cc * (wetL[i] - lpL); val yr = lpR + cc * (wetR[i] - lpR)
            val g = lv * h * by
            l[off + i] += yl * g; r[off + i] += yr * g
        }
        bypass = by
        colour = colourTarget; level = levelTarget
        hushGain = hEnd
    }

    private companion object {
        const val BLOCK = 1024
        const val DELAY = 8192                         // up to 150 ms of pre-delay
    }
}
