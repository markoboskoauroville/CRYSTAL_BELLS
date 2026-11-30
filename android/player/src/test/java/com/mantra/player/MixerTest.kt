package com.mantra.player

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MixerTest {
    private fun sample(n: Int, v: Float) = Sample(ShortArray(n) { (v * 32768).toInt().toShort() }, ShortArray(n) { (v * 32768).toInt().toShort() }, FloatArray(n / 256 + 1) { 1f }, 256)

    @Test fun strikesOverlapAndRingOut() {
        val m = Mixer(48000)
        m.samples = arrayOf(sample(1000, 0.1f), sample(500, 0.2f))
        m.strike(0, 1f); m.strike(1, 1f); m.strike(0, 0.5f)
        val l = FloatArray(256); val r = FloatArray(256)
        m.render(l, r, 256)
        assertEquals(0.1f + 0.2f + 0.05f, l[0], 1e-3f)
        assertEquals(3, m.active)
        repeat(4) { m.render(l, r, 256) }
        assertEquals(0, m.active)
    }

    @Test fun sameStrikesSameSound() {
        fun run(): FloatArray {
            val m = Mixer(48000, maxVoices = 2)
            m.samples = arrayOf(sample(3000, 0.3f), sample(3000, 0.4f))
            val out = ArrayList<Float>()
            val l = FloatArray(192); val r = FloatArray(192)
            for (b in 0 until 30) {
                if (b % 3 == 0) m.strike(b % 2, 0.9f)
                m.render(l, r, 192); out.addAll(l.toList())
            }
            return out.toFloatArray()
        }
        assertArrayEquals(run(), run(), 0f)
    }

    @Test fun stealingFadesInsteadOfCutting() {
        val m = Mixer(48000, maxVoices = 2)
        m.samples = arrayOf(sample(48000, 0.2f))
        val l = FloatArray(64); val r = FloatArray(64)
        m.strike(0, 1f); m.render(l, r, 64)
        m.strike(0, 1f); m.render(l, r, 64)
        m.strike(0, 1f)                     // the third: the oldest of equals fades over 10 ms (480 frames)
        m.render(l, r, 64)
        assertTrue(l[0] > 0.55f && l[0] < 0.65f)       // all three, the released one still near full
        assertTrue(l[63] < l[0])                       // and going down, not dropped
        repeat(10) { m.render(l, r, 64) }
        assertEquals(2, m.active)
    }
}
