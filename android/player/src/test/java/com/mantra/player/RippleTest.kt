package com.mantra.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v23: the rings leave at once, turn once, and come home to nothing */
class RippleTest {
    @Test fun outAndHomeAgain() {
        assertTrue("moving within the first 30 ms", Ripple.radius(0, 30.0 / Ripple.MILLIS) > 0.1)
        assertTrue(Ripple.strength(0, 0.001) > 0.3)
        for (i in 0 until Ripple.RINGS) {
            var turned = false; var last = 0.0; var widest = 0.0; var turnAt = 0.0
            var p = 0.0
            while (p <= 1.0) {
                val r = Ripple.radius(i, p)
                if (r >= 0) {
                    if (r < last - 1e-9 && !turned) { turned = true; turnAt = p }
                    if (turned) assertTrue("ring $i goes out once only, at $p", r <= last + 1e-9)
                    last = r; widest = maxOf(widest, r)
                }
                p += 0.002
            }
            assertTrue(turned && widest > 0.5 && turnAt in 0.3..0.6)
            assertEquals(0.0, Ripple.radius(i, 1.0), 1e-9); assertEquals(0.0, Ripple.strength(i, 1.0), 0.0)
        }
        println("RIPPLE: ${Ripple.MILLIS} ms; at 25 ms radius %.2f, widest at about %.2f s".format(Ripple.radius(0, 25.0 / Ripple.MILLIS),
            (0..1000).maxByOrNull { Ripple.radius(0, it / 1000.0) }!! * Ripple.MILLIS / 1e6))
    }
}
