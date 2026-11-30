package com.mantra.player

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.log10

/** v16: STOP SOUND (stopAll in ModelCore.kt, Mixer.kt, Reverb.kt) and the take's taper */
class StopSoundTest {
    init { TestSpaces.init() }
    private val json = JSONObject(File(javaClass.getResource("/model/model.json")!!.toURI()).readText())
    private fun core() = ModelCore(json, (1..3).map { FloatArray(0) to FloatArray(0) }, 3.0, 0.5f)
    /** in blocks of 192, as the engine renders (the fallback's and the room's damping step once per block) */
    private fun run(m: SoundCore, seconds: Double): FloatArray {
        val n = (seconds * 48000).toInt(); val out = FloatArray(n); val l = FloatArray(192); val r = FloatArray(192)
        var i = 0
        while (i < n) { val k = minOf(192, n - i); m.render(l, r, k); System.arraycopy(l, 0, out, i, k); i += k }
        return out
    }
    private fun peak(x: FloatArray, from: Double = 0.0, to: Double = x.size / 48000.0): Double {
        var p = 0f
        for (i in (from * 48000).toInt() until minOf(x.size, (to * 48000).toInt())) p = maxOf(p, abs(x[i]))
        return 20 * log10(p.toDouble().coerceAtLeast(1e-30))
    }
    private fun jump(x: FloatArray): Float { var j = 0f; for (i in 1 until x.size) j = maxOf(j, abs(x[i] - x[i - 1])); return j }

    private fun taper(space: Double) {
        val m = core(); m.setParam(Param.SPACE, space); m.setParam(Param.WET, 1.0)
        for (b in 0..2) m.strike(b, 1f)
        val before = run(m, 1.5)
        m.stopAll()
        val after = run(m, 3.0)
        val start = peak(after, 0.0, 0.2); val mid = peak(after, 1.0, 1.2); val end = peak(after, 2.0, 3.0)
        println("STOP space=$space: before %.1f dB; after the press 0-0.2 s %.1f, 1.0-1.2 s %.1f, 2-3 s %.1f dB; largest step %.4f (before %.4f)"
            .format(peak(before, 1.0), start, mid, end, jump(after), jump(before)))
        assertTrue("not cut at once", start > peak(before, 1.0) - 10)
        assertTrue("tapering", mid < start - 14)
        assertTrue("silent", end < -66)
        assertTrue("no click", jump(after) <= jump(before) * 1.05f)
        m.close()
    }

    @Test fun dryTapersToSilence() = taper(0.0)
    /** v24: every measured space's tail goes with the bells, as the old sanctuary's did */
    @Test fun everySpacesTailGoesToo() { for (k in 1..Spaces.ALL.size) taper(k.toDouble()) }

    @Test fun playingAgainIsAsAlways() {
        val a = core(); val b = core()
        for (k in 0..2) b.strike(k, 1f)
        run(b, 1.0); b.stopAll(); run(b, 4.0); run(a, 5.0)
        a.strike(1, 1f); b.strike(1, 1f)
        run(a, 1.0); run(b, 1.0)
        val x = a.modeLevels(1); val y = b.modeLevels(1)
        for (k in x.indices) if (x[k] > 1e-4) assertEquals(x[k], y[k], x[k] * 0.01)
    }

    @Test fun aStrikeRightAfterStopRingsFreely() {
        val m = core(); m.strike(0, 1f); run(m, 1.0); m.stopAll(); run(m, 0.1)
        m.strike(0, 1f); run(m, 0.5); val z1 = m.modeLevels(0)[0]; run(m, 1.0); val z2 = m.modeLevels(0)[0]
        val natural = ModelCore.LN1000 / json.getJSONObject("bells").getJSONObject("1").getJSONArray("modes").getJSONObject(0).getDouble("t60")
        assertEquals(natural, ln(z1 / z2), natural * 0.02)
    }

    @Test fun theRecordedBellsStopAndPlayAgain() {
        val m = Mixer(48000)
        m.samples = arrayOf(Sample(ShortArray(48000 * 10) { 8000 }, ShortArray(48000 * 10) { 8000 }, FloatArray(2000) { 1f }, 256))
        m.strike(0, 1f); run(m, 0.5); m.stopAll()
        val x = run(m, 3.5)
        assertTrue(peak(x, 0.0, 0.1) > -15); assertTrue(peak(x, 2.0) < -66); assertEquals(0, m.active)
        m.strike(0, 1f); assertTrue(peak(run(m, 0.5)) > -15)
    }

    @Test fun theTakesTaperRunsFromOneToNothing() {
        val n = 1000
        assertEquals(1f, TakePlayer.fadeGain(0, n), 0f); assertEquals(0f, TakePlayer.fadeGain(n, n), 0f)
        for (i in 1..n) assertTrue(TakePlayer.fadeGain(i, n) <= TakePlayer.fadeGain(i - 1, n))
    }
}
