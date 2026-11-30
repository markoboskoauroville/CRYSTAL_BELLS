package com.mantra.player

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/** v20: the cymatic picture's numbers come from the model's own modes */
class CymaticsTest {
    private val json = JSONObject(File(javaClass.getResource("/model/model.json")!!.toURI()).readText())
    private fun core() = ModelCore(json, (1..3).map { FloatArray(0) to FloatArray(0) })
    private fun run(m: SoundCore, seconds: Double) { val n = (seconds * 48000).toInt(); val l = FloatArray(192); val r = FloatArray(192); var i = 0; while (i < n) { m.render(l, r, 192); i += 192 } }

    @Test fun besselIsBessel() {
        // known first zeros and values (Abramowitz and Stegun)
        for ((n, zero) in listOf(0 to 2.4048256, 2 to 5.1356223, 3 to 6.3801619, 4 to 7.5883424, 7 to 11.0863700)) assertEquals(0.0, Cymatics.bessel(n, zero), 1e-6)
        assertEquals(0.7651976866, Cymatics.bessel(0, 1.0), 1e-8)
        assertEquals(0.4860912606, Cymatics.bessel(2, 3.0), 1e-8)
        assertEquals(-0.1603413519, Cymatics.bessel(2, 20.0), 1e-8)
        assertEquals(0.0, Cymatics.bessel(3, 0.0), 1e-12)
    }

    @Test fun theRingingBellsModesAreDrawn() {
        val m = core(); val info = m.visualInfo
        assertEquals(Cymatics.SLOTS * Cymatics.INFO, info.size)
        val state = FloatArray(Cymatics.SLOTS * 2)
        m.visual(state); assertTrue(state.all { it == 0f })
        m.strike(1, 1f); run(m, 0.5); m.visual(state)
        val modes = FloatArray(Cymatics.SLOTS * 4); val mags = FloatArray(Cymatics.SLOTS); val strength = FloatArray(3)
        Cymatics.uniforms(info, state, 0.5, modes, mags, strength)
        assertTrue(strength[1] > 0.7f); assertEquals(0f, strength[0], 0.05f)
        val k = (6 until 12).maxByOrNull { mags[it] }!!
        println("CYMATIC bell 2: " + (6 until 12).joinToString("  ") { "n=%.0f %.1f Hz θ=%.2f size %.2f κR %.1f".format(info[it * 4], info[it * 4 + 1], info[it * 4 + 2], mags[it], modes[4 * it + 2]) })
        assertEquals(2f, info[k * 4], 0f)
        for (i in 0 until Cymatics.SLOTS) { assertTrue(modes[4 * i].isFinite()); assertTrue(abs(modes[4 * i]) <= mags[i] + 1e-6f)
            if (info[i * 4 + 2] != 0f) assertEquals((PI / (2 * info[i * 4])).toFloat(), info[i * 4 + 2], 1e-5f) }
        // a higher mode stands in shorter ripples
        assertTrue(Cymatics.kappaR(700.0) > Cymatics.kappaR(350.0))
    }

    @Test fun theDoubletTurnsAtItsTrueBeat() {
        val m = core(); val info = m.visualInfo
        m.strikeAt(0, 0, 1.0, 0.5, 0.4)
        // bell 1's fundamental doublet: the two lowest drawn slots of one mean pitch
        val slots = (0 until 6).sortedBy { info[it * 4 + 3] }.take(2)
        assertEquals(info[slots[0] * 4 + 3], info[slots[1] * 4 + 3], 1e-4f)
        val a = slots[0]; val b = slots[1]; val state = FloatArray(Cymatics.SLOTS * 2)
        fun apart(): Double { m.visual(state); return atan2(state[2 * a + 1].toDouble(), state[2 * a].toDouble()) - atan2(state[2 * b + 1].toDouble(), state[2 * b].toDouble()) }
        run(m, 0.2); val p0 = apart(); run(m, 0.1); val p1 = apart()
        var d = p1 - p0; while (d > PI) d -= 2 * PI; while (d < -PI) d += 2 * PI
        val beat = (info[a * 4 + 1] - info[b * 4 + 1]).toDouble()
        println("CYMATIC doublet: %.2f Hz against %.2f Hz, the figure turns %.3f Hz (true beat %.3f)".format(info[a * 4 + 1], info[b * 4 + 1], d / (2 * PI * 0.1), beat))
        assertEquals(beat, d / (2 * PI * 0.1), 0.05)
    }

    @Test fun stopAndARestingFingerTakeTheFigureAway() {
        val m = core(); val state = FloatArray(Cymatics.SLOTS * 2)
        m.strike(0, 1f); m.strike(2, 1f); run(m, 0.5)
        fun size(b: Int): Double { m.visual(state); return (b * 6 until b * 6 + 6).sumOf { hypot(state[2 * it].toDouble(), state[2 * it + 1].toDouble()) } }
        val one = size(0); val three = size(2)
        m.touchDown(1, 0, 0f); run(m, 2.2)
        assertTrue(size(0) < one * 0.02); assertTrue(size(2) > three * 0.7)
        m.stopAll(); run(m, 2.5); assertTrue(size(2) < three * 0.01)
    }
}
