package com.mantra.analyzer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin

/** Test 1 of the analyzer port: each piece against a number the Mac app (or the standard) gives. Runs on the runner. */
class DspTest {
    private val rate = 48000

    private fun sine(f: Double, amp: Double, n: Int) = FloatArray(n) { (amp * sin(2 * PI * f * it / rate)).toFloat() }

    @Test fun fullScaleSineReadsZeroDb() {
        val fft = Fft(13)
        val bin = 171
        val f = bin.toDouble() * rate / fft.n
        val db = fft.powerDb(sine(f, 1.0, fft.n), Fft.blackmanHarris(fft.n))
        assertEquals(0.0, db[bin].toDouble(), 0.05)
        assertTrue(db[bin + 40] < -90)
    }

    @Test fun ebuStereoSineMinus23() {
        // EBU Tech 3341 test 1: a stereo 1 kHz sine at −23 dBFS reads −23 LUFS (momentary, short-term, integrated)
        val amp = 10.0.pow(-23.0 / 20)
        val l = Loudness(rate)
        val x = sine(1000.0, amp, rate * 20)
        val block = 4800
        var i = 0
        while (i < x.size) {
            val n = minOf(block, x.size - i)
            val c = x.copyOfRange(i, i + n)
            l.add(arrayOf(c, c), n); i += n
        }
        assertEquals(-23.0, l.momentary, 0.1)
        assertEquals(-23.0, l.shortTerm, 0.1)
        assertEquals(-23.0, l.integrated, 0.1)
        assertEquals(0.0, l.range, 0.1)
        assertEquals(-23.0, 20 * log10(l.truePeakMax[0]), 0.1)
    }

    @Test fun kmeterSineRmsReadsAsPeak() {
        val k = KMeter(rate.toFloat())
        val x = sine(1000.0, 0.5, 1024)
        repeat(200) { k.process(x, x.size) }
        val (rms, peak) = k.read()
        assertEquals(20 * log10(0.5), 20 * log10(rms.toDouble()), 0.3)
        assertEquals(0.5, peak.toDouble(), 0.01)
    }

    @Test fun notes() {
        assertEquals(69, midi(440.0))
        assertEquals("A4", note(440.0))
        assertEquals("C4", noteName(60))
        assertEquals(0.0, cents(440.0), 1e-9)
        assertEquals("1.0 kHz (B5)", hz(1000.0).replace(',', '.'))
    }

    @Test fun ringWrapsAndCatchesUp() {
        val r = Ring(1024)
        val c = Cursor()
        val a = FloatArray(600) { it.toFloat() }
        r.write(a, a, 600); r.write(a, a, 600)
        val ol = FloatArray(1200); val or = FloatArray(1200)
        val got = r.read(c, ol, or, 1200)
        assertTrue(got > 0)
        assertEquals(r.fill(), c.pos)
    }

    @Test fun analyzerTicksOnASine() {
        val ring = Ring()
        val an = Analyzer(ring)
        an.reset(rate)
        val blk = rate / 30
        val x = sine(440.0, 0.5, blk * 60)          // one continuous sine, written a block at a time
        var s = Snap()
        repeat(60) { ring.write(x, x, blk, it * blk); s = an.tick() }
        assertTrue(s.signal)
        assertEquals(440.0, s.pitch, 2.0)
        val col = s.spectrum.indices.maxByOrNull { s.spectrum[it] }!!
        val f = 20 * (20000.0 / 20).pow((col + 0.5) / an.columns)
        assertEquals(440.0, f, 15.0)
        assertEquals(20 * kotlin.math.log10(0.5), s.spectrum[col].toDouble(), 1.5)     // amplitude 0.5 reads −6 dB
    }

    @Test fun spectralReadsAnInharmonicBell() {
        // bell 3 of the model, simplified: 350.22 Hz with its doublet 348.60 (−6 dB) and the strong partials 652 and 700
        val n = 1 shl 14; val sr = 48000.0
        val x = FloatArray(n * 2) { i -> val t = i / sr
            (sin(2 * PI * 350.22 * t) + 0.5 * sin(2 * PI * 348.60 * t + 1.0) + 0.6 * sin(2 * PI * 652.19 * t) + 0.7 * sin(2 * PI * 699.8 * t)).toFloat() * 0.2f }
        val f = Pitch.spectral(x, sr, Fft(14), Pitch.hann(n))
        assertEquals("F4", note(f))
        assertTrue("cents ${cents(f)}", kotlin.math.abs(cents(f) - 4.9) < 8)    // one window, inside the beat
    }
}
