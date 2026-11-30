package com.mantra.player

import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * THE PHYSICAL MODEL of the Crystal Bells (the sound worker's model.json + reference.py, ported line for line).
 * Each bell is one bank of complex one-pole resonators, z[n+1] = p·z[n] + x[n], p = e^(−α/fs)·e^(iω/fs),
 * α = ln(1000)/T60; output = Im(z) projected to L/R with pan gains and a ± stereo phase offset. A strike ADDS its
 * drive (a raised-cosine onset over rise_s, with the mode's fixed phase) to the bell's state, never resets it, so
 * re-strikes reinforce or cancel and every doublet beats. Plus the recorded mallet burst. The hand at a gap moves
 * h(t); per bell H = min(1, Σ weight·h); per mode a shadowing and reflection-comb gain per channel and a detune of the
 * role-B modes. Evaluated once per 64-sample control block, gains interpolated across it, as reference.py.
 *
 * [masterGain] is the app's (0.5 again since v22: one strike, and the three together at the centre, stay under the
 * master [Limiter]'s −1 dBFS, so they pass untouched); the
 * conformance test renders with 1.0. The model itself never clips or bends the signal: levels are the limiter's work.
 * Pure Kotlin (org.json only): the same code runs in the app, in the recorder's offline render and in the CI test.
 */
class ModelCore(json: JSONObject, mallets: List<Pair<FloatArray, FloatArray>>, @Volatile var intensity: Double = 3.0,
                private val masterGain: Float = MASTER,
                gapOrder: List<String>? = null, @Volatile var malletGain: Double = 1.0) : SoundCore {
    override val rate: Int = json.getInt("sample_rate")
    private val B = json.getInt("control_block")
    private val strikeJ = json.getJSONObject("strike")
    private val handJ = json.getJSONObject("hand")
    private val tapJ = json.getJSONObject("gestures").getJSONObject("tap")

    private inner class Bell(d: JSONObject, burst: Pair<FloatArray, FloatArray>) {
        val modes = d.getJSONArray("modes")
        val n = modes.length()
        val f = DoubleArray(n) { modes.getJSONObject(it).getDouble("f") }
        val amp = DoubleArray(n) { modes.getJSONObject(it).getDouble("amp") }
        val alpha = DoubleArray(n) { LN1000 / modes.getJSONObject(it).getDouble("t60") }
        val phase = DoubleArray(n) { modes.getJSONObject(it).getDouble("phase") }
        val pan = DoubleArray(n) { modes.getJSONObject(it).getDouble("pan") }
        val gl = DoubleArray(n) { sqrt(0.5 - pan[it] / 2) * sqrt(2.0) }
        val gr = DoubleArray(n) { sqrt(0.5 + pan[it] / 2) * sqrt(2.0) }
        val dphi = DoubleArray(n) { modes.getJSONObject(it).getDouble("stereo_dphi") }
        val nn = DoubleArray(n) { modes.getJSONObject(it).getDouble("n") }
        val ratio = DoubleArray(n) { f[it] / f[0] }
        val role = Array(n) { modes.getJSONObject(it).getString("role") }
        val psi0 = DoubleArray(n) { modes.getJSONObject(it).optDouble("psi0", 0.0) }
        val isB = BooleanArray(n) { role[it] == "B" }
        // v20: the order drawn, the doublet's mean pitch, and which modes are drawn
        val order = IntArray(n) { modes.getJSONObject(it).let { m -> m.optInt("n_visual", m.getDouble("n").toInt()) } }
        val group = IntArray(n) { modes.getJSONObject(it).optInt("group", it) }
        val mean = DoubleArray(n) { k -> var s = 0.0; var c = 0; for (j in 0 until n) if (group[j] == group[k]) { s += f[j]; c++ }; s / c }
        val drawn: IntArray = (0 until n).sortedByDescending { amp[it] }.take(Cymatics.MODES).toIntArray()
        val loudest = amp.maxOrNull() ?: 1.0
        val riseK = IntArray(n) { maxOf(1, (modes.getJSONObject(it).getDouble("rise_s") * rate).toInt()) }
        val kMax = riseK.max()
        val gain = if (d.isNull("output_gain")) 1.0 else d.getDouble("output_gain")
        val burstL = burst.first; val burstR = burst.second
        // projections e^(∓i·dφ/2)
        val cl = DoubleArray(n) { cos(-0.5 * dphi[it]) }; val sl = DoubleArray(n) { sin(-0.5 * dphi[it]) }
        val cr = DoubleArray(n) { cos(0.5 * dphi[it]) }; val sr = DoubleArray(n) { sin(0.5 * dphi[it]) }
        // state
        val zr = DoubleArray(n); val zi = DoubleArray(n)
        // per block
        val gL0 = DoubleArray(n); val gR0 = DoubleArray(n); val gL1 = DoubleArray(n); val gR1 = DoubleArray(n)
        val cents = DoubleArray(n); val pr = DoubleArray(n); val pim = DoubleArray(n); val w = DoubleArray(n)
        val Zr = Array(n) { DoubleArray(B) }; val Zi = Array(n) { DoubleArray(B) }   // states over the block (coupling)
        var quiet = true
    }

    private val bells: List<Bell>
    // v19: the strikes under way live in fixed pools (nothing is made on the audio thread, and their number is bounded)
    private class Drive { var bell = 0; var ns = 0L; val a = DoubleArray(MODES) }
    private class Burst { var bell = 0; var ns = 0L; var scale = 0.0; var fadeFrom = -1L }
    private val drives = Array(DRIVES) { Drive() }
    private var driveCount = 0
    private val bursts = Array(BURSTS) { Burst() }
    private var burstCount = 0
    private val amplitudes = DoubleArray(MODES)
    private var warm = false
    override fun keepWarm() { warm = true }
    private val gapNames: List<String>
    private val gapWeights: List<DoubleArray>
    private class Coupling(val sb: Int, val sm: Int, val db: Int, val dm: Int, val kappa: Double)
    private val couplings: List<Coupling>

    /** samples produced by the model (whole blocks) and given out by [render] */
    private var produced = 0L
    override var frame = 0L
        private set
    private val blkL = DoubleArray(B); private val blkR = DoubleArray(B)
    private var blkPos = B
    private var tPhase = 0.0; private var tFreq = 440.0; private var tGain = 0.0; private var tTarget = 0.0
    private val toneLevel = 10.0.pow(-18.0 / 20)

    init {
        val bj = json.getJSONObject("bells")
        bells = (1..bj.length()).map { k -> Bell(bj.getJSONObject("$k"), mallets.getOrElse(k - 1) { FloatArray(0) to FloatArray(0) }) }
        val gj = handJ.getJSONObject("gaps")
        // the gaps in the instrument's order (its gap indices), by the model's names; JSON key order is not kept
        gapNames = gapOrder?.filter { gj.has(it) } ?: gj.keys().asSequence().toList().sorted()
        gapWeights = gapNames.map { g -> val ws = gj.getJSONObject(g).getJSONObject("weights"); DoubleArray(bells.size) { ws.optDouble("${it + 1}", 0.0) } }
        val cj = json.optJSONArray("coupling")
        couplings = if (cj == null) emptyList() else (0 until cj.length()).map { val c = cj.getJSONObject(it)
            Coupling(c.getInt("src_bell") - 1, c.getInt("src_mode"), c.getInt("dst_bell") - 1, c.getInt("dst_mode"), c.getDouble("kappa")) }
    }

    /** gap names of the model, in the order of [hands] */
    val gaps: List<String> get() = gapNames
    /** the default tap gesture's length, s */
    val gestureSeconds: Double get() = handField.tapSeconds
    /** the hands (named gaps and hands by position), reference.py hand_H */
    private val handField = HandField(json.getInt("sample_rate"), json.getJSONObject("bells").length(),
        tapJ.getDouble("cycles"), tapJ.getDouble("rate_hz"), tapJ.getDouble("depth"), tapJ.getDouble("ease_s"))

    // ---------- strike weights (MODEL.md 4.2) ----------
    private fun strikeAmplitudes(b: Int, velocity: Double, height: Double, angle: Double, w: DoubleArray) {
        val bl = bells[b]
        val h0 = if (toneShift != 0.0) (height + toneShift).coerceIn(0.0, 1.0) else height
        for (k in 0 until bl.n) w[k] = bl.amp[k] * velocity
        for (k in 0 until bl.n) {
            w[k] *= bl.ratio[k].pow(brightness * (velocity - 1.0))
            w[k] *= bl.ratio[k].pow(heightEta * (h0 - 0.5))
            if (beatScale != 1.0 && bl.role[k] == "B") w[k] *= beatScale
        }
        if (angle != 0.0) for (k in 0 until bl.n) {
            if (bl.role[k] == "A") w[k] *= cos(bl.psi0[k] + bl.nn[k] * angle) / cos(bl.psi0[k])
            else if (bl.role[k] == "B") w[k] *= sin(bl.psi0[k] + bl.nn[k] * angle) / sin(bl.psi0[k])
        }
    }

    /** a strike at sample [at] (the model's own clock); the live engine uses [strike] */
    fun strikeAt(bell: Int, at: Long, velocity: Double, height: Double, angle: Double) {
        if (bell !in bells.indices) return
        val n = bells[bell].n
        strikeAmplitudes(bell, velocity, height, angle, amplitudes)
        // fingers landing in the same instant on the same bell are one onset (the model is linear: their sum)
        var d: Drive? = null
        for (i in 0 until driveCount) if (drives[i].bell == bell && drives[i].ns == at) d = drives[i]
        // a full pool (more strikes within 12 ms than any hand makes): the new one joins the youngest of its bell
        if (d == null && driveCount == DRIVES) for (i in 0 until driveCount) if (drives[i].bell == bell) d = drives[i]
        if (d != null) { for (k in 0 until n) d.a[k] += amplitudes[k] }
        else if (driveCount < DRIVES) {
            val x = drives[driveCount++]; x.bell = bell; x.ns = at
            System.arraycopy(amplitudes, 0, x.a, 0, n)
        }
        // v10: the mallet burst × [malletGain] (MALLET: off 0, soft −10 dB = default, medium −5 dB, original 1)
        if (malletGain > 0) addBurst(bell, at, velocity.pow(burstExponent) * bells[bell].gain * malletGain)
        bells[bell].quiet = false
    }

    /** at most [KNOCKS] mallet knocks sound together; the oldest is faded over 5 ms to make room, never cut */
    private fun addBurst(bell: Int, at: Long, scale: Double) {
        var sounding = 0; var oldest = -1
        for (i in 0 until burstCount) if (bursts[i].fadeFrom < 0) { sounding++; if (oldest < 0) oldest = i }
        if (sounding >= KNOCKS) bursts[oldest].fadeFrom = at
        if (burstCount == BURSTS) {                      // no slot left: the one longest in its fade gives its place
            var gone = 0
            for (i in 1 until burstCount) if (bursts[i].fadeFrom >= 0 && (bursts[gone].fadeFrom < 0 || bursts[i].fadeFrom < bursts[gone].fadeFrom)) gone = i
            removeBurst(gone)
        }
        val u = bursts[burstCount++]; u.bell = bell; u.ns = at; u.scale = scale; u.fadeFrom = -1L
    }

    /** takes burst [i] out, keeping the order of the others (its object goes to the free end) */
    private fun removeBurst(i: Int) {
        val u = bursts[i]
        for (k in i until burstCount - 1) bursts[k] = bursts[k + 1]
        bursts[--burstCount] = u
    }

    fun handAt(gap: String, t: Double, cycles: Double? = null, rateHz: Double? = null, depth: Double? = null, ease: Double? = null) {
        val g = gapNames.indexOf(gap); if (g < 0) return
        handField.tap(-1, gap, gapWeights[g], t, cycles, rateHz, depth, ease)
    }

    /** the next sample the model has not made yet: a live event lands there (never in a block already made) */
    private fun nextSample(): Long = maxOf(frame, produced)

    override fun strike(bell: Int, velocity: Float, height: Float, angle: Float) {
        // v16: the mallet comes, that bell's stopping hand and the room's damping lift
        stops.removeAll { it.bell == bell }
        reverb.hush(false)
        strikeAt(bell, nextSample(), velocity.toDouble(), height.toDouble(), angle.toDouble())
    }

    // v16: STOP SOUND, a whole hand on every bell
    private class Stop(val bell: Int, val t0: Double)
    private val stops = ArrayList<Stop>(8)
    override fun stopAll() {
        // the hand is there already: its damping starts at once and grows on the finger's own curve
        val t0 = nextSample().toDouble() / rate - Contact.START
        stops.clear()
        for (b in bells.indices) stops.add(Stop(b, t0))
        reverb.hush(true)
        toneOff()
    }
    private fun stopContact(b: Int, t: Double): Double {
        for (s in stops) if (s.bell == b) return Contact.c(t - s.t0)
        return 0.0
    }

    override fun handTap(gap: Int) { gapNames.getOrNull(gap)?.let { handAt(it, nextSample().toDouble() / rate) } }
    private fun w(x: FloatArray) = DoubleArray(bells.size) { x.getOrElse(it) { 0f }.toDouble() }
    override fun handTapAt(id: Int, weights: FloatArray) = handField.tap(id, "t$id", w(weights), nextSample().toDouble() / rate)
    override fun handDown(id: Int, weights: FloatArray) = handField.down(id, w(weights), nextSample().toDouble() / rate)
    override fun handMove(id: Int, weights: FloatArray) = handField.move(id, w(weights))
    override fun handUp(id: Int) = handField.up(id, nextSample().toDouble() / rate)

    // v15: the SOUND strip
    private var ringTarget = 1.0; private var ringCur = 1.0
    @Volatile private var toneShift = 0.0
    @Volatile private var beatScale = 1.0
    private val reverb = Reverb(rate)
    override fun setParam(p: Int, v: Double) {
        when (p) {
            Param.HAND -> intensity = v
            Param.MALLET -> malletGain = v
            Param.RING -> { ringTarget = v; if (produced == 0L) ringCur = v }
            Param.TONE -> toneShift = v
            Param.BEAT -> beatScale = v
            Param.SPACE, Param.WET, Param.PREDELAY, Param.LENGTH, Param.COLOUR, Param.BYPASS -> reverb.setParam(p, v)
        }
    }
    override fun goLive() { reverb.live = true }
    override fun close() = reverb.close()
    override val spaceSounding: Boolean get() = reverb.sounding

    // v15: fingers resting on bells
    private class Touch(val id: Int, val bell: Int, val angle: Double, val t0: Double) { var upAt = -1.0 }
    private val touches = ArrayList<Touch>(32)
    private var touchC = 0.0; private var touchAngle = 0.0
    override fun touchDown(id: Int, bell: Int, angle: Float) {
        if (bell in bells.indices) touches.add(Touch(id, bell, angle.toDouble(), nextSample().toDouble() / rate))
    }
    override fun touchUp(id: Int) { val t = nextSample().toDouble() / rate; for (x in touches) if (x.id == id && x.upAt < 0) x.upAt = t }
    /** the contact on bell [b] at time [t] (the strongest finger on it) and that finger's angle, into two fields */
    private fun contact(b: Int, t: Double) {
        touchC = 0.0; touchAngle = 0.0
        for (i in 0 until touches.size) {
            val x = touches[i]
            if (x.bell == b && (x.upAt < 0 || t < x.upAt)) { val v = Contact.c(t - x.t0); if (v > touchC) { touchC = v; touchAngle = x.angle } }
        }
    }
    /** the extra damping (1/s) of mode k of bell [bl] under contact c at angle a */
    private fun extraDamping(bl: Bell, k: Int, c: Double, a: Double): Double {
        if (c <= 0.0) return 0.0
        val ph = bl.nn[k] * a + bl.psi0[k]
        val w = when (bl.role[k]) {
            "A" -> Contact.NODE_FLOOR + (1 - Contact.NODE_FLOOR) * cos(ph) * cos(ph)
            "B" -> Contact.NODE_FLOOR + (1 - Contact.NODE_FLOOR) * sin(ph) * sin(ph)
            else -> 1.0
        }
        return c * Contact.D0 * (bl.f[k] / bl.f[0]).pow(Contact.SLOPE) * w + c * c * c * c * Contact.BROAD
    }
    /** a whole hand (v16) reaches every mode alike, nodes and antinodes */
    private fun handDamping(bl: Bell, k: Int, c: Double): Double =
        if (c <= 0.0) 0.0 else c * Contact.D0 * (bl.f[k] / bl.f[0]).pow(Contact.SLOPE) + c * c * c * c * Contact.BROAD
    /** for the tests: each mode's amplitude |z| of bell [b] now */
    internal fun modeLevels(b: Int): DoubleArray = DoubleArray(bells[b].n) { sqrt(bells[b].zr[it] * bells[b].zr[it] + bells[b].zi[it] * bells[b].zi[it]) }
    internal fun modeInfo(b: Int): List<Triple<Double, String, Double>> = (0 until bells[b].n).map { Triple(bells[b].f[it], bells[b].role[it], bells[b].amp[it]) }
    override fun handLevels(): Map<Int, Float> = handField.levels(frame.toDouble() / rate)

    override val visualInfo: FloatArray by lazy {
        val out = FloatArray(Cymatics.SLOTS * Cymatics.INFO)
        for (b in 0 until minOf(bells.size, Cymatics.BELLS)) { val bl = bells[b]
            for ((k, m) in bl.drawn.withIndex()) {
                val i = (b * Cymatics.MODES + k) * Cymatics.INFO
                out[i] = minOf(bl.order[m], Cymatics.ORDERS - 1).toFloat(); out[i + 1] = bl.f[m].toFloat()
                // the doublet's partner stands turned by a quarter of the pattern: π / 2n
                out[i + 2] = if (bl.isB[m]) (PI / (2 * maxOf(1, bl.order[m]))).toFloat() else 0f
                out[i + 3] = bl.mean[m].toFloat()
            }
        }
        out
    }

    override fun visual(out: FloatArray) {
        for (b in 0 until minOf(bells.size, Cymatics.BELLS)) { val bl = bells[b]
            for (k in 0 until minOf(Cymatics.MODES, bl.drawn.size)) {
                val m = bl.drawn[k]; val i = 2 * (b * Cymatics.MODES + k)
                if (bl.quiet) { out[i] = 0f; out[i + 1] = 0f; continue }
                val turns = bl.mean[m] * produced / rate
                val a = -2 * PI * (turns - kotlin.math.floor(turns))
                val c = cos(a); val s = sin(a)
                out[i] = ((bl.zr[m] * c - bl.zi[m] * s) / bl.loudest).toFloat()
                out[i + 1] = ((bl.zr[m] * s + bl.zi[m] * c) / bl.loudest).toFloat()
            }
        }
    }

    override fun toneOn(hz: Double) { tFreq = hz; tTarget = toneLevel }
    override fun toneOff() { tTarget = 0.0 }

    // ---------- hand (MODEL.md 5): HandField (SoundCore.kt) ----------
    private fun handH(t: Double, out: DoubleArray) = handField.H(t, out)

    // the hand's constants, read once (the audio thread never touches the JSON)
    private val reflR = handJ.getDouble("reflection_r"); private val shadowS0 = handJ.getDouble("shadow_s0")
    private val far = handJ.getDouble("distance_far_m"); private val near = handJ.getDouble("distance_near_m")
    private val sound = handJ.getDouble("speed_of_sound")
    private val ch0 = handJ.getJSONArray("channel_phase_offsets_rad").getDouble(0)
    private val ch1 = handJ.getJSONArray("channel_phase_offsets_rad").getDouble(1)
    private val st = handJ.getDouble("stereo_tau_offset_s"); private val ref = handJ.getDouble("shadow_ref_hz")
    private val det = handJ.getDouble("detune_B_cents")
    private val burstExponent = strikeJ.getDouble("burst_velocity_exponent")
    private val brightness = strikeJ.getDouble("brightness_gamma"); private val heightEta = strikeJ.getDouble("height_eta")

    private fun handGains(bl: Bell, H: Double, I: Double, gL: DoubleArray, gR: DoubleArray, cents: DoubleArray?) {
        val r = min(0.9, reflR * I); val s0 = shadowS0 * I
        val d = far - (far - near) * H
        val tau = 2 * d / sound
        for (k in 0 until bl.n) {
            val shadow = 1 - min(0.95, s0 * min(1.0, sqrt(bl.f[k] / ref)) * H)
            gL[k] = shadow * (1 + r * H * cos(2 * PI * bl.f[k] * tau + ch0))
            gR[k] = shadow * (1 + r * H * cos(2 * PI * bl.f[k] * (tau + st) + ch1))
            if (cents != null) cents[k] = if (bl.isB[k]) det * I * H else 0.0
        }
    }

    private val Hb = DoubleArray(8); private val Hb1 = DoubleArray(8)

    /** one control block of B samples into blkL/blkR (reference.py render(), the body of `for k in range(nblk)`) */
    private fun block() {
        val n0 = produced
        val t0 = n0.toDouble() / rate
        val I = intensity
        handH(t0, Hb); handH((n0 + B).toDouble() / rate, Hb1)
        java.util.Arrays.fill(blkL, 0.0); java.util.Arrays.fill(blkR, 0.0)
        // mallet bursts that overlap this block
        var u0 = 0
        while (u0 < burstCount) {
            val u = bursts[u0]; val bl = bells[u.bell]
            val len = bl.burstL.size
            for (m in 0 until B) {
                val j = n0 + m - u.ns
                if (j < 0 || j >= len) continue
                var s = u.scale
                if (u.fadeFrom >= 0) { val into = n0 + m - u.fadeFrom; if (into >= KNOCK_FADE) continue; if (into > 0) s *= 1.0 - into.toDouble() / KNOCK_FADE }
                blkL[m] += bl.burstL[j.toInt()] * s; blkR[m] += bl.burstR[j.toInt()] * s
            }
            if (n0 + B - u.ns >= len || (u.fadeFrom >= 0 && n0 + B - u.fadeFrom >= KNOCK_FADE)) removeBurst(u0) else u0++
        }
        for (b in 0 until bells.size) {
            val bl = bells[b]
            var active = false
            for (i in 0 until driveCount) if (drives[i].bell == b) active = true
            var cb = 0.0; var ab = 0.0
            if (touches.isNotEmpty()) { contact(b, t0); cb = touchC; ab = touchAngle }
            val cs = if (stops.isEmpty()) 0.0 else stopContact(b, t0)
            if (!warm && bl.quiet && !active && Hb[b] == 0.0 && Hb1[b] == 0.0) { clearZ(bl); continue }
            handGains(bl, Hb[b], I, bl.gL0, bl.gR0, bl.cents)
            handGains(bl, Hb1[b], I, bl.gL1, bl.gR1, null)
            for (k in 0 until bl.n) {
                bl.w[k] = 2 * PI * bl.f[k] * 2.0.pow(bl.cents[k] / 1200) / rate
                val mag = exp(-(bl.alpha[k] / ringCur + extraDamping(bl, k, cb, ab) + handDamping(bl, k, cs)) / rate)
                bl.pr[k] = mag * cos(bl.w[k]); bl.pim[k] = mag * sin(bl.w[k])
            }
            var energy = 0.0
            for (k in 0 until bl.n) {
                var zr = bl.zr[k]; var zi = bl.zi[k]
                val pr = bl.pr[k]; val pi = bl.pim[k]
                val Zr = bl.Zr[k]; val Zi = bl.Zi[k]
                for (m in 0 until B) {
                    Zr[m] = zr; Zi[m] = zi
                    // the drive x[k, m] of every strike ramp on this bell that covers this sample
                    var dxr = 0.0; var dxi = 0.0
                    if (active) for (d in 0 until driveCount) {
                        val dv = drives[d]
                        if (dv.bell != b) continue
                        val mm = n0 + m - dv.ns
                        val K = bl.riseK[k]
                        if (mm < 0 || mm >= K) continue
                        val r0 = 0.5 - 0.5 * cos(PI * mm / K)
                        val r1 = if (mm + 1 >= K) 1.0 else 0.5 - 0.5 * cos(PI * min(mm + 1, K.toLong()) / K)
                        val amp = dv.a[k] * (r1 - r0)
                        val ang = bl.phase[k] + bl.w[k] * (mm + 1)
                        dxr += amp * cos(ang); dxi += amp * sin(ang)
                    }
                    val nr = zr * pr - zi * pi + dxr
                    val ni = zr * pi + zi * pr + dxi
                    zr = nr; zi = ni
                }
                bl.zr[k] = zr; bl.zi[k] = zi
                energy += zr * zr + zi * zi
                // output: Im(Z·e^(∓iφ/2)) × pan × hand gain (interpolated over the block) × output gain
                val gl = bl.gl[k]; val gr = bl.gr[k]
                for (m in 0 until B) {
                    val lam = (m + 0.5) / B
                    val gL = bl.gL0[k] * (1 - lam) + bl.gL1[k] * lam
                    val gR = bl.gR0[k] * (1 - lam) + bl.gR1[k] * lam
                    val yl = Zr[m] * bl.sl[k] + Zi[m] * bl.cl[k]
                    val yr = Zr[m] * bl.sr[k] + Zi[m] * bl.cr[k]
                    blkL[m] += bl.gain * yl * (gl * gL)
                    blkR[m] += bl.gain * yr * (gr * gR)
                }
            }
            // a bell whose every mode is under −120 dB and that nothing drives is not computed again until struck
            bl.quiet = !active && energy < 1e-12 && Hb1[b] == 0.0
            // kept warm: what has died away altogether becomes exactly nothing
            if (warm && bl.quiet && energy < 1e-24) { java.util.Arrays.fill(bl.zr, 0.0); java.util.Arrays.fill(bl.zi, 0.0) }
        }
        // sympathetic coupling, applied once per block (MODEL.md 4.6)
        for (ci in 0 until couplings.size) {
            val c = couplings[ci]
            if (c.sb >= bells.size || c.db >= bells.size) continue
            val s = bells[c.sb]; val d = bells[c.db]
            if (s.quiet) continue
            val wd = 2 * PI * d.f[c.dm] / rate
            val mag = exp(-d.alpha[c.dm] / rate)
            val pdr = mag * cos(wd); val pdi = mag * sin(wd)
            var ar = 0.0; var ai = 0.0                          // Σ zs[m]·pd^(B−1−m), by Horner
            for (m in 0 until B) {
                val nr = ar * pdr - ai * pdi + s.Zr[c.sm][m]; val ni = ar * pdi + ai * pdr + s.Zi[c.sm][m]
                ar = nr; ai = ni
            }
            // += κ · i · wd · acc
            d.zr[c.dm] += c.kappa * (-wd * ai); d.zi[c.dm] += c.kappa * (wd * ar)
            d.quiet = false
        }
        var kept = 0
        for (i in 0 until driveCount) {
            val d = drives[i]
            if (n0 + B - d.ns < bells[d.bell].kMax) { drives[i] = drives[kept]; drives[kept] = d; kept++ }
        }
        driveCount = kept
        handField.prune((n0 + B).toDouble() / rate)
        if (ringCur != ringTarget) { ringCur += (ringTarget - ringCur) * 0.03; if (kotlin.math.abs(ringCur - ringTarget) < 1e-4) ringCur = ringTarget }
        if (touches.isNotEmpty()) touches.removeAll { it.upAt >= 0 && t0 > it.upAt }
        if (stops.isNotEmpty()) stops.removeAll { t0 - it.t0 > Contact.STOP_SECONDS }
        produced += B
    }

    private fun clearZ(bl: Bell) { for (k in 0 until bl.n) { java.util.Arrays.fill(bl.Zr[k], 0.0); java.util.Arrays.fill(bl.Zi[k], 0.0) } }

    override fun render(outL: FloatArray, outR: FloatArray, n: Int) {
        for (i in 0 until n) {
            if (blkPos == B) { block(); blkPos = 0 }
            var l = blkL[blkPos] * masterGain; var r = blkR[blkPos] * masterGain
            blkPos++
            if (tGain > 0 || tTarget > 0) {
                val step = toneLevel / (0.020 * rate)
                if (tGain < tTarget) tGain = minOf(tTarget, tGain + step) else if (tGain > tTarget) tGain = maxOf(tTarget, tGain - step)
                val x = sin(tPhase) * tGain
                tPhase += 2 * PI * tFreq / rate; if (tPhase > 2 * PI) tPhase -= 2 * PI
                l += x; r += x
            }
            outL[i] = l.toFloat(); outR[i] = r.toFloat()
        }
        // SPACE after the model (dry: untouched)
        if (reverb.active) reverb.process(outL, outR, n)
        frame += n
    }

    override val active: Int get() = bells.count { !it.quiet }

    override fun levels(out: FloatArray) {
        for (b in 0 until bells.size) {
            val bl = bells[b]
            if (b >= out.size) break
            if (bl.quiet) { out[b] = 0f; continue }
            // the strongest mode's amplitude relative to a full strike of it (amp·1)
            var e = 0.0; var ref = 0.0
            for (k in 0 until bl.n) { e += (bl.zr[k] * bl.zr[k] + bl.zi[k] * bl.zi[k]) * bl.amp[k] * bl.amp[k]; ref += bl.amp[k] * bl.amp[k] * bl.amp[k] * bl.amp[k] }
            out[b] = (sqrt(e / ref.coerceAtLeast(1e-12))).toFloat().coerceIn(0f, 1f)
        }
    }

    private val hNow = DoubleArray(8)
    override fun hands(out: FloatArray) {
        handField.H(frame.toDouble() / rate, hNow)
        for (b in out.indices) out[b] = if (b < bells.size) hNow[b].toFloat() else 0f
    }

    companion object {
        const val LN1000 = 6.907755278982137
        const val MASTER = 0.5f
        private const val MODES = 64
        private const val DRIVES = 24
        private const val KNOCKS = 12
        private const val BURSTS = 20
        private const val KNOCK_FADE = 240
    }
}
