package com.mantra.player

import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import kotlin.math.log10
import kotlin.math.round
import kotlin.math.sqrt

/**
 * CONFORMANCE: render the sound worker's events.json through ModelCore exactly as reference.py does (48 kHz, 64-sample
 * control blocks, master gain 1, intensity from the file) and compare with reference_output.wav.
 * The relative RMS difference must be below −60 dB.
 */
class ModelConformanceTest {
    private fun res(name: String): File? = javaClass.getResource("/model/$name")?.let { File(it.toURI()) }

    private fun wav(f: File): Pair<FloatArray, FloatArray> {
        val info = Wav.info(f)!!
        val n = info.frames.toInt()
        val bytes = f.readBytes().copyOfRange(info.dataOffset.toInt(), (info.dataOffset + info.dataBytes).toInt())
        val l = FloatArray(n); val r = FloatArray(n)
        Wav.decode(info, bytes, n, l, r)
        return l to r
    }

    @Test fun matchesReferencePy() {
        val events = res("events.json"); val ref = res("reference_output.wav")
        assumeTrue("test vector not present", events != null && ref != null)
        val json = JSONObject(res("model.json")!!.readText())
        val mallets = (1..3).map { wav(res("mallet_bell_$it.wav")!!) }
        val ev = JSONObject(events!!.readText())
        val core = ModelCore(json, mallets, ev.optDouble("intensity", 1.0), masterGain = 1f)
        val sr = core.rate
        val list = ev.getJSONArray("events")
        for (i in 0 until list.length()) {
            val e = list.getJSONObject(i)
            if (e.getString("type") == "strike") core.strikeAt(e.getInt("bell") - 1, round(e.getDouble("time") * sr).toLong(),
                e.optDouble("velocity", 1.0), e.optDouble("height", 0.5), e.optDouble("angle", 0.0))
            else core.handAt(e.getString("gap"), e.getDouble("time"),
                if (e.has("cycles")) e.getDouble("cycles") else null, if (e.has("rate_hz")) e.getDouble("rate_hz") else null,
                if (e.has("depth")) e.getDouble("depth") else null, if (e.has("ease_s")) e.getDouble("ease_s") else null)
        }
        val (rl, rr) = wav(ref!!)
        val n = rl.size
        val l = FloatArray(n); val r = FloatArray(n)
        val bl = FloatArray(4096); val br = FloatArray(4096)
        var i = 0
        val t0 = System.nanoTime()
        while (i < n) { val k = minOf(4096, n - i); core.render(bl, br, k); System.arraycopy(bl, 0, l, i, k); System.arraycopy(br, 0, r, i, k); i += k }
        val ms = (System.nanoTime() - t0) / 1e6
        var e2 = 0.0; var r2 = 0.0; var peak = 0f
        for (j in 0 until n) {
            val dl = (l[j] - rl[j]).toDouble(); val dr = (r[j] - rr[j]).toDouble()
            e2 += dl * dl + dr * dr; r2 += rl[j].toDouble() * rl[j] + rr[j].toDouble() * rr[j]
            peak = maxOf(peak, kotlin.math.abs(l[j]), kotlin.math.abs(r[j]))
        }
        val db = 20 * log10(sqrt(e2 / r2))
        println("CONFORMANCE: relative RMS difference %.1f dB over %d frames (peak %.2f dBFS), rendered in %.0f ms".format(db, n, 20 * log10(peak.toDouble()), ms))
        assertTrue("relative RMS difference %.1f dB".format(db), db < -60.0)
    }

    @Test fun restrikeAddsNeverResets() {
        val json = JSONObject(res("model.json")!!.readText())
        val mallets = (1..3).map { FloatArray(0) to FloatArray(0) }
        val a = ModelCore(json, mallets, 1.0, 1f); val b = ModelCore(json, mallets, 1.0, 1f)
        a.strikeAt(0, 0, 1.0, 0.5, 0.0); b.strikeAt(0, 0, 1.0, 0.5, 0.0); b.strikeAt(0, 4800, 1.0, 0.5, 0.0)
        val x = FloatArray(9600); val y = FloatArray(9600); val z = FloatArray(9600)
        a.render(x, z, 9600); b.render(y, z, 9600)
        var d = 0.0; for (k in 6000 until 9600) d += kotlin.math.abs(x[k] - y[k])
        assertTrue(d > 1.0)                                   // the second strike changed the sound
        for (k in 0 until 4800) assertTrue(x[k] == y[k])      // and not before it
    }

    private fun goertzelDb(x: FloatArray, f: Double, from: Int, to: Int): Double {
        val k = 2 * kotlin.math.cos(2 * Math.PI * f / 48000); var s1 = 0.0; var s2 = 0.0
        for (i in from until to) { val s = x[i] + k * s1 - s2; s2 = s1; s1 = s }
        return 10 * log10((s1 * s1 + s2 * s2 - k * s1 * s2).coerceAtLeast(1e-30))
    }

    /** v10: a held hand by position at the app's default strength changes the bell clearly (printed per partial) */
    @Test fun heldHandChangesTheBell() {
        val json = JSONObject(res("model.json")!!.readText())
        val none = (1..3).map { FloatArray(0) to FloatArray(0) }
        val n = 48000 * 4
        fun render(hand: Boolean, I: Double): FloatArray {
            val m = ModelCore(json, none, I, 1f)
            m.strikeAt(2, 0, 1.0, 0.5, 0.0)
            val l = FloatArray(n); val r = FloatArray(n); val bl = FloatArray(64); val br = FloatArray(64)
            var i = 0
            while (i < n) {
                if (hand && i == 48000) m.handDown(7, floatArrayOf(0.25f, 0.25f, 1f))
                m.render(bl, br, 64); for (k in 0 until 64) { l[i + k] = bl[k]; r[i + k] = br[k] }; i += 64
            }
            return FloatArray(n) { (l[it] + r[it]) / 2 }
        }
        val a = render(false, 3.0)
        for (I in listOf(1.0, 3.0, 5.0)) {
            val b = render(true, I)
            val parts = listOf(350.22, 652.19, 699.8).map { f -> f to (goertzelDb(b, f, 96000, 192000) - goertzelDb(a, f, 96000, 192000)) }
            println("HAND held at strength %.0f, bell 3: ".format(I) + parts.joinToString("  ") { "%.0f Hz %+.1f dB".format(it.first, it.second) })
            if (I == 3.0) assertTrue(parts.any { kotlin.math.abs(it.second) > 3.0 })
        }
        // the mallet off removes only the burst: the first 0.4 s differ, the ring after it is identical
        val mal = (1..3).map { FloatArray(19200) { 0.05f } to FloatArray(19200) { 0.05f } }
        val m1 = ModelCore(json, mal, 3.0, 1f, malletGain = 1.0); val m0 = ModelCore(json, mal, 3.0, 1f, malletGain = 0.0)
        m1.strikeAt(0, 0, 1.0, 0.5, 0.0); m0.strikeAt(0, 0, 1.0, 0.5, 0.0)
        val x1 = FloatArray(48000); val x0 = FloatArray(48000); val z = FloatArray(48000)
        m1.render(x1, z, 48000); m0.render(x0, z, 48000)
        assertTrue(kotlin.math.abs(x1[100] - x0[100]) > 0.01f)
        for (k in 20000 until 48000) assertTrue(x1[k] == x0[k])
    }
}
