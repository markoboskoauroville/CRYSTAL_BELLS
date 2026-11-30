package com.mantra.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** v20: waves add with their signs, arrive late by their distance, and the pitch sets the wavelength */
class InterferenceTest {
    @Test fun crestOnCrestAddsAndCrestOnTroughCancels() {
        val f = 196.96; val l = Interference.wavelength(f)
        // two bells of one pitch: where the paths are equal they add, where they differ by half a wavelength they cancel
        val r = 0.30
        val same = Interference.wave(1.0, r, f, 0.0) + Interference.wave(1.0, r, f, 0.0)
        val half = Interference.wave(1.0, r, f, 0.0) + Interference.wave(1.0, r + l / 2, f, 0.0)
        println("INTERFERENCE: one pitch, equal paths %+.3f, half a wavelength apart %+.3f (each %.3f)".format(same, half, Interference.wave(1.0, r, f, 0.0)))
        assertEquals(2 * Interference.wave(1.0, r, f, 0.0), same, 1e-12)
        assertTrue(abs(half) < 0.15 * abs(same))
    }

    @Test fun higherPitchShorterWaveOneSpeed() {
        for (f in listOf(196.96, 294.5, 350.2)) assertEquals(Interference.SPEED, Interference.wavelength(f) * f / Interference.SLOW, 1e-12)
        assertTrue(Interference.wavelength(350.0) < Interference.wavelength(196.0))
    }

    @Test fun aStrikeTravelsOutwardAndSoDoesTheStop() {
        val h = Interference.History(); val a = FloatArray(3)
        var t = 0.0
        while (t < 10.0) { a[0] = if (t >= 4.0 && t < 7.0) 1f else 0f; h.push(t, a); t += 1.0 / 60 }
        val now = t - 1.0 / 60
        // at time `now` (about 10 s): 2 s of travel back shows silence (stopped at 7), 4 s back shows the ringing
        assertEquals(0f, h.at(0, 2.0, now, 0f), 0.01f)
        assertEquals(1f, h.at(0, 4.0, now, 0f), 0.01f)
        assertEquals(0f, h.at(0, 7.0, now, 0f), 0.01f)
        assertEquals(0f, h.at(1, 4.0, now, 0f), 0f)
    }
}
