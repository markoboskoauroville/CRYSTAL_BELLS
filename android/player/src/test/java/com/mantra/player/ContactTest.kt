package com.mantra.player

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10

/** v15: a finger resting on a ringing bell (Contact in SoundCore.kt, extraDamping in ModelCore.kt) */
class ContactTest {
    private val json = JSONObject(File(javaClass.getResource("/model/model.json")!!.toURI()).readText())
    private fun core() = ModelCore(json, (1..3).map { FloatArray(0) to FloatArray(0) }, 3.0, 0.5f)
    private fun run(m: ModelCore, seconds: Double, out: FloatArray? = null, at: Int = 0) {
        val n = (seconds * 48000).toInt(); val l = FloatArray(n); val r = FloatArray(n); m.render(l, r, n)
        if (out != null) System.arraycopy(l, 0, out, at, n)
    }
    private fun db(x: Double) = 20 * log10(x.coerceAtLeast(1e-30))

    @Test fun tapIsUnchanged() {
        val a = core(); val b = core()
        a.strikeAt(0, 0, 1.0, 0.5, 0.0); b.strikeAt(0, 0, 1.0, 0.5, 0.0); b.touchDown(1, 0, 0.2f)
        val xa = FloatArray(48000 * 3); val xb = FloatArray(48000 * 3)
        run(a, 3.0, xa); run(b, 0.25, xb, 0); b.touchUp(1); run(b, 2.75, xb, 12000)
        assertArrayEquals(xa, xb, 0f)
    }

    @Test fun twoSecondHoldSilencesTheBellOnly() {
        val a = core(); val b = core()
        for (m in listOf(a, b)) { m.strikeAt(0, 0, 1.0, 0.5, 0.0); m.strikeAt(1, 0, 1.0, 0.5, 0.0) }
        b.touchDown(1, 0, 0.0f)
        run(a, 2.3); run(b, 2.3)
        val la = a.modeLevels(0); val lb = b.modeLevels(0)
        val worst = la.indices.filter { la[it] > 1e-4 }.maxOf { db(lb[it] / la[it]) }
        val other = a.modeLevels(1).indices.maxOf { abs(db(b.modeLevels(1)[it] / a.modeLevels(1)[it])) }
        // and when does the last mode pass −60 dB
        val c = core(); c.strikeAt(0, 0, 1.0, 0.5, 0.0); c.touchDown(1, 0, 0.0f); val d = core(); d.strikeAt(0, 0, 1.0, 0.5, 0.0)
        var t60 = -1.0; var t = 0.0
        while (t < 2.6 && t60 < 0) { run(c, 0.05); run(d, 0.05); t += 0.05
            val lc = c.modeLevels(0); val ld = d.modeLevels(0)
            if (ld.indices.filter { ld[it] > 1e-4 }.all { db(lc[it] / ld[it]) < -60 }) t60 = t }
        val info = a.modeInfo(0); val last = la.indices.filter { la[it] > 1e-4 }.maxByOrNull { db(lb[it] / la[it]) }!!
        println("CONTACT: 2.3 s hold, worst mode %+.1f dB (the last to go: %.1f Hz, role %s); every mode under −60 dB at %.2f s; the other bell changed by at most %.3f dB".format(
            worst, info[last].first, info[last].second, t60, other))
        assertTrue(worst < -60); assertTrue(other < 0.1); assertTrue(t60 in 1.9..2.35)
    }

    @Test fun releaseLeavesARemainderThatDecaysNaturally() {
        val m = core(); m.strikeAt(0, 0, 1.0, 0.5, 0.0); m.touchDown(1, 0, 0.0f)
        run(m, 1.0); m.touchUp(1); run(m, 0.5)
        val z1 = m.modeLevels(0)[0]; run(m, 1.0); val z2 = m.modeLevels(0)[0]
        val alpha = ln(z1 / z2); val natural = ModelCore.LN1000 / json.getJSONObject("bells").getJSONObject("1").getJSONArray("modes").getJSONObject(0).getDouble("t60")
        val n = core(); n.strikeAt(0, 0, 1.0, 0.5, 0.0); run(n, 1.5)
        println("CONTACT: release at 1.0 s: fundamental %+.1f dB against no touch, then decays at %.4f /s (natural %.4f /s)".format(db(z1 / n.modeLevels(0)[0]), alpha, natural))
        assertTrue(z1 > 1e-3 * n.modeLevels(0)[0]); assertTrue(abs(alpha - natural) / natural < 0.02)
    }

    @Test fun theAngleDampsOneMemberOfTheDoublet() {
        val info = core().modeInfo(0)
        val a = info.indexOfFirst { it.second == "A" }; val bIdx = info.indexOfFirst { it.second == "B" }
        val modes = json.getJSONObject("bells").getJSONObject("1").getJSONArray("modes")
        val n = modes.getJSONObject(a).getDouble("n"); val psi0 = modes.getJSONObject(a).optDouble("psi0", 0.0)
        val phi = (-psi0 / n).toFloat()                                     // an antinode of the A member
        val ref = core(); ref.strikeAt(0, 0, 1.0, 0.5, 0.0)
        val m = core(); m.strikeAt(0, 0, 1.0, 0.5, 0.0); m.touchDown(1, 0, phi)
        run(ref, 1.0); run(m, 1.0)
        val dA = db(m.modeLevels(0)[a] / ref.modeLevels(0)[a]); val dB = db(m.modeLevels(0)[bIdx] / ref.modeLevels(0)[bIdx])
        println("CONTACT: light touch (1 s) at %.3f rad: fundamental A member %+.2f dB, B member %+.2f dB (cos² %.2f)".format(phi, dA, dB, cos(n * phi + psi0).let { it * it }))
        assertTrue(dA < dB - 1.0)
    }

    @Test fun soundDefaultsChangeNothing() {
        val a = core(); val b = core()
        for ((p, v) in listOf(Param.RING to 1.0, Param.TONE to 0.0, Param.BEAT to 1.0, Param.SPACE to 0.0)) b.setParam(p, v)
        a.strikeAt(2, 0, 1.0, 0.7, 0.3); b.strikeAt(2, 0, 1.0, 0.7, 0.3)
        val xa = FloatArray(96000); val xb = FloatArray(96000); run(a, 2.0, xa); run(b, 2.0, xb)
        assertArrayEquals(xa, xb, 0f)
        val c = core(); c.setParam(Param.SPACE, 2.0); c.setParam(Param.RING, 0.4); c.strikeAt(2, 0, 1.0, 0.5, 0.0)
        val xc = FloatArray(96000); run(c, 2.0, xc)
        assertTrue(xc.any { it.isNaN() }.not())
    }
}
