package com.mantra.player

import com.mantra.analyzer.Fft
import com.mantra.analyzer.Pitch
import com.mantra.analyzer.cents
import com.mantra.analyzer.note
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * THE ANALYZER ON THE INSTRUMENT ITSELF: each bell of the physical model struck once and rendered; the analyzer's bell
 * pitch (spectral, median over 1.25 s as the app shows it) must name the model's strong fundamental's note and be
 * within ±3 cents of it.
 */
class BellPitchTest {
    private fun res(name: String) = File(javaClass.getResource("/model/$name")!!.toURI())

    @Test fun eachBellReadsItsNote() {
        val json = JSONObject(res("model.json").readText())
        val core = { ModelCore(json, (1..3).map { FloatArray(0) to FloatArray(0) }, 1.0, 1f) }
        val fft = Fft(14); val win = Pitch.hann(1 shl 14)
        for (b in 0 until 3) {
            val f0 = json.getJSONObject("bells").getJSONObject("${b + 1}").getJSONArray("modes").getJSONObject(0).getDouble("f")
            val m = core(); m.strikeAt(b, 0, 1.0, 0.5, 0.0)
            val n = 48000 * 4; val l = FloatArray(n); val r = FloatArray(n)
            m.render(l, r, n)
            val mono = FloatArray(n) { (l[it] + r[it]) / 2 }
            // readings 30 a second over the 1.25 s from 2.5 s on (the app's median window)
            val reads = (0 until 37).map { k -> val end = 48000 * 5 / 2 + k * 1600
                Pitch.spectral(mono.copyOfRange(0, end), 48000.0, fft, win) }.filter { it > 0 }.sorted()
            val med = reads[reads.size / 2]
            println("BELL ${b + 1}: model %.2f Hz %s %+.1f¢, analyzer %.2f Hz %s %+.1f¢ (%d readings %.1f…%.1f¢)".format(
                f0, note(f0), cents(f0), med, note(med), cents(med), reads.size, cents(reads.first()), cents(reads.last())))
            assertEquals(note(f0), note(med))
            assertTrue(kotlin.math.abs(cents(med) - cents(f0)) <= 3.0)
        }
    }
}
