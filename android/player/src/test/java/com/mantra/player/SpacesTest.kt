package com.mantra.player

import com.mantra.analyzer.Loudness
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Random
import kotlin.math.abs
import kotlin.math.log10

/**
 * v24, THE SPACES: the vendored convolver against direct convolution, every space through the whole chain (never above
 * −1 dBTP), switching without clicks, the live bank sounding as a take, loudness per space, and the time it costs.
 */
class SpacesTest {
    init { TestSpaces.init() }
    private fun res(name: String) = File(javaClass.getResource("/model/$name")!!.toURI())
    private val json = JSONObject(res("model.json").readText())
    private val mallets = (1..3).map { val f = res("mallet_bell_$it.wav"); val info = Wav.info(f)!!; val n = info.frames.toInt()
        val l = FloatArray(n); val r = FloatArray(n)
        Wav.decode(info, f.readBytes().copyOfRange(info.dataOffset.toInt(), (info.dataOffset + info.dataBytes).toInt()), n, l, r); l to r }
    private fun db(x: Double) = 20 * log10(x.coerceAtLeast(1e-12))

    /** feeds [x] through a convolver in uneven pieces (the engine's, and odd ones) */
    private fun convolve(irL: FloatArray, irR: FloatArray, x: FloatArray, pieces: IntArray): Pair<FloatArray, FloatArray> {
        val h = ConvolverNative.create(irL, irR, irL.size, Spaces.HEAD, Spaces.TAIL)
        assertTrue(h != 0L)
        val yl = FloatArray(x.size); val yr = FloatArray(x.size)
        val buf = FloatArray(8192); val ol = FloatArray(8192); val or = FloatArray(8192)
        var i = 0; var k = 0
        while (i < x.size) {
            val n = minOf(pieces[k++ % pieces.size], x.size - i)
            System.arraycopy(x, i, buf, 0, n)
            ConvolverNative.process(h, buf, ol, or, n)
            System.arraycopy(ol, 0, yl, i, n); System.arraycopy(or, 0, yr, i, n)
            i += n
        }
        ConvolverNative.destroy(h)
        return yl to yr
    }

    private fun direct(ir: FloatArray, x: FloatArray): DoubleArray {
        val y = DoubleArray(x.size)
        for (j in x.indices) { val v = x[j].toDouble(); if (v == 0.0) continue; val m = minOf(ir.size, x.size - j); for (k in 0 until m) y[j + k] += v * ir[k] }
        return y
    }

    private fun worst(a: FloatArray, b: DoubleArray): Double {
        var e = 0.0; var peak = 0.0
        for (i in a.indices) { e = maxOf(e, abs(a[i] - b[i])); peak = maxOf(peak, abs(b[i])) }
        return e / peak
    }

    @Test fun theConvolverIsConvolution() {
        val rnd = Random(24)
        // longer than two tail blocks, so all three stages of the two-stage convolver work
        val irL = FloatArray(20011) { (rnd.nextGaussian() * Math.exp(-it / 6000.0)).toFloat() }
        val irR = FloatArray(20011) { (rnd.nextGaussian() * Math.exp(-it / 5000.0)).toFloat() }
        val x = FloatArray(40000) { (rnd.nextFloat() * 2 - 1) * (if (it in 20000..25000) 0f else 1f) }
        val dl = direct(irL, x); val dr = direct(irR, x)
        for (pieces in listOf(intArrayOf(192), intArrayOf(1, 77, 256, 1000, 4096, 31, 3000), intArrayOf(8192))) {
            val (yl, yr) = convolve(irL, irR, x, pieces)
            val el = worst(yl, dl); val er = worst(yr, dr)
            println("CONVOLUTION vs direct, pieces ${pieces.joinToString(",")}: worst error %.1f dB / %.1f dB of the peak".format(db(el), db(er)))
            assertTrue(db(el) < -90); assertTrue(db(er) < -90)
        }
    }

    /** the longest space, whole, against the direct sum of its own shifted copies */
    @Test fun theLongestSpaceIsItsImpulseResponse() {
        val (irL, irR) = Spaces.ir(1, 0)!!
        val n = irL.size + 300000
        val x = FloatArray(n); x[0] = 1f; x[12345] = -0.5f; x[300001] = 0.25f
        val (yl, yr) = convolve(irL, irR, x, intArrayOf(192))
        val el = worst(yl, direct(irL, x)); val er = worst(yr, direct(irR, x))
        println("HAMILTON (%d samples, %.1f s) three impulses: worst error %.1f / %.1f dB of the peak".format(irL.size, irL.size / 48000.0, db(el), db(er)))
        assertTrue(db(el) < -90); assertTrue(db(er) < -90)
        // and a stretch of noise through it, against the direct sum
        val rnd = Random(5); val y = FloatArray(1500) { rnd.nextFloat() * 2 - 1 }
        val z = FloatArray(1500 + irL.size); System.arraycopy(y, 0, z, 0, y.size)
        val (zl, _) = convolve(irL, irR, z, intArrayOf(192, 96, 1024))
        val e = worst(zl, direct(irL, z))
        println("HAMILTON noise: worst error %.1f dB of the peak".format(db(e)))
        assertTrue(db(e) < -80)
    }

    /** the chain the phone hears: core → limiter, in the engine's block size; a storm in every space at full level */
    @Test fun aStormInEverySpaceStaysUnderMinusOne() {
        for (space in 0..Spaces.ALL.size) {
            val rnd = Random(10L + space)
            val core = ModelCore(json, mallets); core.keepWarm()
            core.setParam(Param.MALLET, 1.0); core.setParam(Param.RING, 1.6); core.setParam(Param.SPACE, space.toDouble()); core.setParam(Param.WET, 1.0)
            val bus = Limiter(48000); val meter = Loudness(48000)
            val l = FloatArray(192); val r = FloatArray(192)
            var asked = 0f; var got = 0f; var bad = 0
            for (b in 0 until 250 * 8) {
                if (b % 2 == 0 && b < 250 * 6) repeat(1 + rnd.nextInt(4)) { core.strike(rnd.nextInt(3), 1f, rnd.nextFloat(), rnd.nextFloat() * 1.57f - 0.785f) }
                if (b == 250 * 4) core.stopAll()
                core.render(l, r, 192)
                for (i in 0 until 192) asked = maxOf(asked, abs(l[i]), abs(r[i]))
                bus.process(l, r, 192); meter.add(arrayOf(l, r), 192)
                for (i in 0 until 192) { got = maxOf(got, abs(l[i]), abs(r[i])); if (l[i].isNaN() || r[i].isNaN()) bad++ }
            }
            core.close()
            val tp = db(maxOf(meter.truePeakMax[0], meter.truePeakMax[1]))
            println("STORM in %-34s asked %+.1f dBFS, got %.2f dBFS, true peak %.2f dBTP, guard %d".format(
                if (space == 0) "dry" else Spaces.ALL[space - 1].title, db(asked.toDouble()), db(got.toDouble()), tp, bus.guarded))
            assertTrue(got <= Limiter.CEILING); assertTrue("true peak $tp", tp <= -1.0); assertEquals(0, bad); assertEquals(0L, bus.guarded)
        }
    }

    /** how loud each space is beside the dry bells (the same strikes; the space alone = with it − without it) */
    @Test fun theSpacesAreAboutEquallyLoud() {
        val levels = ArrayList<Double>()
        for (space in 1..Spaces.ALL.size) {
            val a = ModelCore(json, mallets); val b = ModelCore(json, mallets)
            b.setParam(Param.SPACE, space.toDouble()); b.setParam(Param.WET, 0.5)
            val dry = Loudness(48000); val wet = Loudness(48000)
            val al = FloatArray(192); val ar = FloatArray(192); val bl = FloatArray(192); val br = FloatArray(192)
            for (k in 0 until 250 * 12) {
                if (k % 150 == 0) { val bell = (k / 150) % 3; a.strike(bell, 0.8f); b.strike(bell, 0.8f) }
                a.render(al, ar, 192); b.render(bl, br, 192)
                for (i in 0 until 192) { bl[i] -= al[i]; br[i] -= ar[i] }
                dry.add(arrayOf(al, ar), 192); wet.add(arrayOf(bl, br), 192)
            }
            b.close()
            val d = wet.integrated - dry.integrated
            levels.add(d)
            println("LOUDNESS %-34s the space at 50 %%: %.1f LUFS beside the bells' %.1f LUFS (%+.1f LU)".format(
                Spaces.ALL[space - 1].title, wet.integrated, dry.integrated, d))
        }
        val spread = levels.max() - levels.min()
        println("LOUDNESS spread between the spaces: %.1f LU".format(spread))
        assertTrue("spread $spread", spread < 1.0)
        for (d in levels) assertEquals(-6.0, d, 1.0)
    }

    /** a sustained bell while the space changes every half second through all of them: no step in the sound */
    @Test fun changingTheSpaceNeverClicks() {
        val core = ModelCore(json, mallets); val ref = ModelCore(json, mallets)
        core.setParam(Param.WET, 1.0); core.setParam(Param.SPACE, 1.0)
        val l = FloatArray(192); val r = FloatArray(192); val x = FloatArray(192); val y = FloatArray(192)
        var steady = 0f; var switching = 0f; var last = 0f; var since = 1000
        var order = 0
        for (b in 0 until 250 * 12) {
            if (b % 125 == 0) { core.strike(b / 125 % 3, 0.9f); ref.strike(b / 125 % 3, 0.9f) }
            if (b % 125 == 60) { order++; core.setParam(Param.SPACE, (order % (Spaces.ALL.size + 1)).toDouble()); since = 0 }
            if (b % 250 == 200) { core.setParam(Param.PREDELAY, listOf(0.0, 40.0, 80.0, 10.0)[b / 250 % 4]); core.setParam(Param.COLOUR, listOf(-1.0, 0.0, 1.0)[b / 250 % 3]); since = 0 }
            core.render(l, r, 192); ref.render(x, y, 192)
            for (i in 0 until 192) {
                val w = l[i] - x[i]; val d = abs(w - last); last = w
                if (since < 13) switching = maxOf(switching, d) else if (b > 250) steady = maxOf(steady, d)
            }
            since++
        }
        core.close()
        println("SWITCHING: the space's largest sample step while changing %.5f, otherwise %.5f".format(switching, steady))
        assertTrue(switching <= steady * 1.5f)
    }

    /** v25: SPACE held = bypassed: after 40 ms the sound is the dry bells exactly; no step on the way out or back */
    @Test fun holdingSpaceBypassesItAndLettingGoBringsItBack() {
        val core = ModelCore(json, mallets); val ref = ModelCore(json, mallets)
        core.setParam(Param.SPACE, 1.0); core.setParam(Param.WET, 1.0)
        val l = FloatArray(192); val r = FloatArray(192); val x = FloatArray(192); val y = FloatArray(192)
        var held = 0f; var during = 0f; var steady = 0f; var after = 0f; var last = 0f; var since = 1000
        for (b in 0 until 250 * 8) {
            if (b % 125 == 0) { core.strike(b / 125 % 3, 0.9f); ref.strike(b / 125 % 3, 0.9f) }
            if (b == 500) { core.setParam(Param.BYPASS, 1.0); since = 0 }
            if (b == 1000) { core.setParam(Param.BYPASS, 0.0); since = 0 }
            core.render(l, r, 192); ref.render(x, y, 192)
            for (i in 0 until 192) {
                val w = l[i] - x[i]; val d = abs(w - last); last = w
                if (since < 13) during = maxOf(during, d) else if (b > 250) steady = maxOf(steady, d)
                if (b in 520 until 1000) held = maxOf(held, abs(w), abs(r[i] - y[i]))
                if (b in 1100 until 1400) after = maxOf(after, abs(w))
            }
            since++
        }
        core.close()
        println("BYPASS: the space while held %.2e (silent), its largest step going and coming %.5f (otherwise %.5f), after release up to %.3f"
            .format(held, during, steady, after))
        assertEquals(0f, held, 1e-7f); assertTrue(during <= steady * 1.5f); assertTrue(after > 0.01f)
    }

    /** the live core takes its spaces from the bank; a take's core makes its own: the same sound */
    @Test fun theLiveBankSoundsAsTheTake() {
        SpaceBank.start()
        val live = ModelCore(json, mallets); live.keepWarm(); live.goLive()
        val take = ModelCore(json, mallets)
        val l = FloatArray(192); val r = FloatArray(192); val x = FloatArray(192); val y = FloatArray(192)
        var most = 0f; var peak = 0f
        fun both(f: SoundCore.() -> Unit) { live.f(); take.f() }
        for (b in 0 until 250 * 10) {
            if (b % 100 == 0) both { strike(b / 100 % 3, 1f) }
            if (b % 500 == 50) {
                val s = 1 + b / 500 % Spaces.ALL.size
                val ready = java.util.concurrent.CountDownLatch(1)
                SpaceBank.prepare(Spaces.key(s, 0)) { ready.countDown() }
                ready.await()
                both { setParam(Param.SPACE, s.toDouble()) }
            }
            if (b == 1700) both { stopAll() }
            if (b == 900) both { setParam(Param.BYPASS, 1.0) }
            if (b == 1100) both { setParam(Param.BYPASS, 0.0) }
            live.render(l, r, 192); take.render(x, y, 192)
            for (i in 0 until 192) { most = maxOf(most, abs(l[i] - x[i]), abs(r[i] - y[i])); peak = maxOf(peak, abs(x[i])) }
        }
        live.close(); take.close()
        println("LIVE vs TAKE: largest difference %.2e (peak %.3f), spaces the audio thread had to make itself: %d".format(most, peak, SpaceBank.misses))
        assertTrue(most <= 1e-6f * maxOf(1f, peak))
    }

    /**
     * the time it costs: the longest space, fast playing, the engine's 192-frame bursts against a 1152-frame buffer
     * (the engine's smallest) played out in real time. An underrun is a burst that came after the buffer ran dry.
     */
    @Test fun noUnderrunsInTheLongestSpace() {
        val core = ModelCore(json, mallets); core.keepWarm()
        core.setParam(Param.SPACE, 1.0); core.setParam(Param.WET, 1.0)
        val bus = Limiter(48000); val l = FloatArray(192); val r = FloatArray(192); val rnd = Random(7)
        val burst = 192 * 1e9 / 48000
        var ahead = 1152.0; var under = 0; var worst = 0.0; var total = 0.0; var counted = 0
        for (b in 0 until 250 * 30) {
            if (b % 3 == 0) repeat(1 + rnd.nextInt(3)) { core.strike(rnd.nextInt(3), 1f, rnd.nextFloat(), 0f) }
            val t0 = System.nanoTime()
            core.render(l, r, 192); bus.process(l, r, 192)
            val dt = (System.nanoTime() - t0).toDouble()
            if (b < 250 * 5) continue                                    // the first 5 s: the JIT compiles (WarmUp's job on the phone)
            counted++; total += dt; worst = maxOf(worst, dt)
            ahead = minOf(1152.0, ahead + 192 - dt / 1e9 * 48000)
            if (ahead < 0) { under++; ahead = 0.0 }
        }
        core.close()
        println("TIME in the longest space with fast playing: average %.0f%% of a burst, worst burst %.2f ms (a burst is %.2f ms); simulated underruns %d"
            .format(100 * total / counted / burst, worst / 1e6, burst / 1e6, under))
        assertEquals(0, under)
    }
}
