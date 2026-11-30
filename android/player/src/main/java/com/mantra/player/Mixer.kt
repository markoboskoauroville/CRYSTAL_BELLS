package com.mantra.player

import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

/**
 * One bell's sound at the engine's rate, kept as 16-bit left and right (a 70 s stereo bell is 13 MB, not 27 MB as
 * floats), and its amplitude envelope (one value per [envBlock] frames, 0…1, the loudest block = 1).
 */
class Sample(val l: ShortArray, val r: ShortArray, val env: FloatArray, val envBlock: Int) {
    val frames get() = l.size
}

/**
 * THE MIXER: every strike is a voice that plays its bell's sample from the start and rings out; voices overlap
 * (polyphonic), and a re-strike of a bell never cuts the ring before it. Above [maxVoices] the quietest voice (the
 * oldest of equals) is released with a 10 ms fade, never a click. A pure sine (the analyzer's piano tone, −18 dBFS,
 * 20 ms fades) can sound with them. Levels are the master [Limiter]'s work, after this.
 *
 * Pure Kotlin and deterministic: the live engine and the offline render of a recorded take run this same code with the
 * same block size and the same strikes at the same frames, so a take is sample-for-sample what was heard.
 */
class Mixer(override val rate: Int, val maxVoices: Int = 12, gapPairs: List<Pair<Int, Int>> = emptyList()) : SoundCore {
    var samples: Array<Sample?> = emptyArray()
    private val gaps = gapPairs
    private val handField = HandField(rate, 8)
    private val ha = DoubleArray(8); private val hb2 = DoubleArray(8)
    private class Voice(val bell: Int, var pos: Double, var gain: Float, val serial: Long) {
        var fade = -1          // frames of release left; -1 = not releasing
    }
    private val voices = ArrayList<Voice>()
    private var serial = 0L
    private val fadeFrames = (rate * 0.010).toInt().coerceAtLeast(16)
    /** frames rendered so far */
    override var frame = 0L
        private set

    // the tone (Pitch.swift Tone)
    private var phase = 0.0
    private var freq = 440.0
    private var gain = 0.0
    private var target = 0.0
    private val toneLevel = 10.0.pow(-18.0 / 20)

    private fun level(v: Voice): Float {
        val s = samples[v.bell]!!
        return s.env.getOrElse(v.pos.toInt() / s.envBlock) { 0f } * v.gain
    }

    override fun strike(bell: Int, velocity: Float, height: Float, angle: Float) = strike(bell, velocity)

    override fun handTap(gap: Int) {
        val (a, b) = gaps.getOrNull(gap) ?: return
        handField.tap(-1, "g$gap", DoubleArray(8) { if (it == a || it == b) 1.0 else 0.25 }, frame.toDouble() / rate)
    }
    private fun w(x: FloatArray) = DoubleArray(8) { x.getOrElse(it) { 0f }.toDouble() }
    override fun handTapAt(id: Int, weights: FloatArray) = handField.tap(id, "t$id", w(weights), frame.toDouble() / rate)
    override fun handDown(id: Int, weights: FloatArray) = handField.down(id, w(weights), frame.toDouble() / rate)
    override fun handMove(id: Int, weights: FloatArray) = handField.move(id, w(weights))
    override fun handUp(id: Int) = handField.up(id, frame.toDouble() / rate)
    override fun handLevels(): Map<Int, Float> = handField.levels(frame.toDouble() / rate)

    // v15: the fallback takes SPACE (its other parameters belong to the model)
    private val reverb = Reverb(rate)
    override fun setParam(p: Int, v: Double) { if (p >= Param.SPACE) reverb.setParam(p, v) }
    override fun goLive() { reverb.live = true }
    override fun close() = reverb.close()
    override val spaceSounding: Boolean get() = reverb.sounding

    // v15, the fallback's finger on a bell: the same contact curve, one damping for the whole bell
    private class Touch(val id: Int, val bell: Int, val t0: Double) { var upAt = -1.0 }
    private val touchList = ArrayList<Touch>()
    override fun touchDown(id: Int, bell: Int, angle: Float) { touchList.add(Touch(id, bell, frame.toDouble() / rate)) }
    override fun touchUp(id: Int) { for (x in touchList) if (x.id == id && x.upAt < 0) x.upAt = frame.toDouble() / rate }

    // v16: STOP SOUND on the recorded bells: the same curve on every voice, until its bell is struck again
    private val stops = HashMap<Int, Double>()
    override fun stopAll() {
        val t0 = frame.toDouble() / rate - Contact.START
        for (v in voices) stops[v.bell] = t0
        reverb.hush(true)
        toneOff()
    }

    override fun hands(out: FloatArray) {
        handField.H(frame.toDouble() / rate, ha)
        for (i in out.indices) out[i] = ha.getOrElse(i) { 0.0 }.toFloat()
    }

    fun strike(bell: Int, g: Float) {
        val s = samples.getOrNull(bell) ?: return
        if (s.frames == 0) return
        // v16: a strike lifts the stopping hand; what it had been holding is let go of for good
        if (stops.remove(bell) != null) voices.filter { it.bell == bell && it.fade < 0 }.forEach { it.fade = fadeFrames }
        reverb.hush(false)
        val sounding = voices.filter { it.fade < 0 }
        if (sounding.size >= maxVoices) {
            val victim = sounding.minWith(compareBy<Voice> { level(it) }.thenBy { it.serial })
            victim.fade = fadeFrames
        }
        // a hard ceiling for voices still fading (only reached by strikes faster than 10 ms apart)
        while (voices.size >= maxVoices + 4) voices.removeAt(0)
        voices.add(Voice(bell, 0.0, g.coerceIn(0f, 1f), serial++))
    }

    override fun toneOn(hz: Double) { freq = hz; target = toneLevel }
    override fun toneOff() { target = 0.0 }

    override fun render(outL: FloatArray, outR: FloatArray, n: Int) {
        java.util.Arrays.fill(outL, 0, n, 0f); java.util.Arrays.fill(outR, 0, n, 0f)
        // the hand: per bell, h at the start and the end of this block (the larger of its two gaps), interpolated
        handField.H(frame.toDouble() / rate, ha); handField.H((frame + n).toDouble() / rate, hb2)
        val h0 = FloatArray(samples.size) { ha[it].toFloat() }; val h1 = FloatArray(samples.size) { hb2[it].toFloat() }
        if (touchList.isNotEmpty()) {
            val t = frame.toDouble() / rate
            for (v in voices) {
                var c = 0.0
                for (x in touchList) if (x.bell == v.bell && x.upAt < 0) c = maxOf(c, Contact.c(t - x.t0))
                if (c > 0) v.gain *= kotlin.math.exp(-(c * 10.0 + c * c * c * c * Contact.BROAD) * n / rate).toFloat()
            }
            touchList.removeAll { it.upAt >= 0 }
        }
        if (stops.isNotEmpty()) {
            val t = frame.toDouble() / rate
            for (v in voices) {
                val c = stops[v.bell]?.let { Contact.c(t - it) } ?: continue
                v.gain *= kotlin.math.exp(-(c * 10.0 + c * c * c * c * Contact.BROAD) * n / rate).toFloat()
            }
            // when the hands have been on long enough, those voices are silent: they end
            val done = stops.filter { t - it.value > Contact.STOP_SECONDS }.keys
            for (b in done.toList()) { voices.removeAll { it.bell == b }; stops.remove(b) }
        }
        val it = voices.iterator()
        while (it.hasNext()) {
            val v = it.next()
            val s = samples[v.bell]!!
            val g = v.gain / 32768f
            val ha = h0[v.bell]; val hb = h1[v.bell]
            var i = 0
            while (i < n) {
                val p = v.pos.toInt()
                if (p + 1 >= s.frames) { v.pos = s.frames.toDouble(); break }
                val fr = (v.pos - p).toFloat()
                var k = g
                if (ha > 0f || hb > 0f) {
                    // PLACEHOLDER hand effect on the samples (until model.json): the hand in the gap damps the bell
                    // (up to −8 dB) and flattens it slightly (up to −12 cents), in step with the movement
                    val h = ha + (hb - ha) * i / n
                    k *= 1f - 0.6f * h
                    v.pos += 1.0 - 0.0069 * h
                } else v.pos += 1.0
                if (v.fade >= 0) { k *= v.fade.toFloat() / fadeFrames; v.fade--; if (v.fade == 0) { i++; break } }
                val l = s.l[p] + (s.l[p + 1] - s.l[p]) * fr
                val r = s.r[p] + (s.r[p + 1] - s.r[p]) * fr
                outL[i] += l * k; outR[i] += r * k
                i++
            }
            if (v.pos >= s.frames - 1 || v.fade == 0) it.remove()
        }
        if (gain > 0 || target > 0) {
            val step = toneLevel / (0.020 * rate)
            for (i in 0 until n) {
                if (gain < target) gain = minOf(target, gain + step) else if (gain > target) gain = maxOf(target, gain - step)
                val x = (sin(phase) * gain).toFloat()
                phase += 2 * PI * freq / rate
                if (phase > 2 * PI) phase -= 2 * PI
                outL[i] += x; outR[i] += x
            }
        }
        if (reverb.active) reverb.process(outL, outR, n)
        frame += n
        handField.prune(frame.toDouble() / rate)
    }

    /** the level of each bell now, from its envelope (0…1), for the picture */
    override fun levels(out: FloatArray) {
        java.util.Arrays.fill(out, 0f)
        for (v in voices) {
            if (v.bell >= out.size || v.fade >= 0) continue
            val e = level(v)
            if (e > out[v.bell]) out[v.bell] = e
        }
    }

    override val active: Int get() = voices.size

    companion object {
        fun toShorts(x: FloatArray) = ShortArray(x.size) { (x[it].coerceIn(-1f, 1f) * 32767f).toInt().toShort() }
    }
}
