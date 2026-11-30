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

/** v19: "like a mad monkey is clicking, we never get distortion": the whole chain the phone hears; v22: at −1 dBFS */
class MasterTest {
    init { TestSpaces.init() }
    private fun res(name: String) = File(javaClass.getResource("/model/$name")!!.toURI())
    private val json = JSONObject(res("model.json").readText())
    private val mallets = (1..3).map { val f = res("mallet_bell_$it.wav"); val info = Wav.info(f)!!; val n = info.frames.toInt()
        val l = FloatArray(n); val r = FloatArray(n)
        Wav.decode(info, f.readBytes().copyOfRange(info.dataOffset.toInt(), (info.dataOffset + info.dataBytes).toInt()), n, l, r); l to r }
    private fun db(x: Double) = 20 * log10(x.coerceAtLeast(1e-12))

    /** the engine's chain, in the engine's block size; [watch] sees the core's own output and what leaves */
    private class Chain(val core: SoundCore) {
        val bus = Limiter(48000)
        val l = FloatArray(192); val r = FloatArray(192); val dl = FloatArray(192); val dr = FloatArray(192)
        var before = 0f; var after = 0f; var flat = 0; var bad = 0; private var run = 0; private var last = 0f
        /** the true peak of what leaves, measured by the analyzer's 4× interpolator (EBU R128, libebur128's) */
        private val meter = Loudness(48000)
        val truePeak: Double get() = maxOf(meter.truePeakMax[0], meter.truePeakMax[1])
        /** blocks heard, blocks the limiter touched, the sum and the most of its reduction (dB) */
        var blocks = 0; var touched = 0; var reduced = 0.0; var most = 0.0
        fun block(extra: Float = 0f) {
            core.render(l, r, 192)
            if (extra != 0f) for (i in 0 until 192) { val s = if (i / 24 % 2 == 0) extra else -extra; l[i] += s; r[i] += s }
            for (i in 0 until 192) before = maxOf(before, abs(l[i]), abs(r[i]))
            bus.resetStats()
            bus.process(l, r, 192)
            meter.add(arrayOf(l, r), 192)
            val down = -20 * log10(bus.minGain.toDouble())
            blocks++; if (down > 0.01) touched++; reduced += down; most = maxOf(most, down)
            for (i in 0 until 192) {
                val a = maxOf(abs(l[i]), abs(r[i])); after = maxOf(after, a)
                if (l[i].isNaN() || r[i].isNaN() || l[i].isInfinite() || r[i].isInfinite()) bad++
                // a clipped wave shows as the same value at the ceiling again and again
                if (l[i] == last && abs(l[i]) > 0.85f) { run++; if (run >= 3) flat++ } else run = 0
                last = l[i]
            }
        }
    }

    @Test fun theMadMonkeyNeverPassesMinusOne() {
        val rnd = Random(1)
        var worst = 0f; var loudestAsked = 0f; var flat = 0; var bad = 0; var guarded = 0L; var strikes = 0; var combos = 0
        var seconds = 0.0; val t0 = System.nanoTime()
        var truest = 0.0; var blockCount = 0; var touched = 0; var reduced = 0.0; var most = 0.0
        for (hand in 1..5) for (mallet in listOf(0.0, 0.3162, 0.5623, 1.0)) for (ring in listOf(0.4, 1.0, 1.6)) for (space in 0..2) {
            val core = ModelCore(json, mallets); core.keepWarm()
            core.setParam(Param.HAND, hand.toDouble()); core.setParam(Param.MALLET, mallet); core.setParam(Param.RING, ring)
            // v24: every space in turn (dry and the eight), at the space's full level
            core.setParam(Param.SPACE, (combos % (Spaces.ALL.size + 1)).toDouble()); core.setParam(Param.WET, 1.0)
            core.setParam(Param.TONE, listOf(-0.3, 0.0, 0.3)[rnd.nextInt(3)]); core.setParam(Param.BEAT, listOf(0.5, 1.0, 1.5)[rnd.nextInt(3)])
            val c = Chain(core)
            val blocks = 250                                      // one second
            for (b in 0 until blocks) {
                if (b % 3 == 0) repeat(1 + rnd.nextInt(6)) {       // up to six fingers at once, 80 times a second
                    core.strike(rnd.nextInt(3), 1f, rnd.nextFloat(), rnd.nextFloat() * 1.57f - 0.785f); strikes++
                }
                if (b % 23 == 5) core.handDown(b, floatArrayOf(rnd.nextFloat(), rnd.nextFloat(), rnd.nextFloat()))
                if (b % 23 == 15) core.handUp(b - 10)
                if (b % 41 == 7) core.handTapAt(1000 + b, floatArrayOf(1f, 1f, 1f))
                if (b % 57 == 9) core.touchDown(b, rnd.nextInt(3), 0.3f)
                if (b == 180) core.stopAll()
                c.block()
            }
            worst = maxOf(worst, c.after); loudestAsked = maxOf(loudestAsked, c.before); flat += c.flat; bad += c.bad; guarded += c.bus.guarded
            truest = maxOf(truest, c.truePeak); blockCount += c.blocks; touched += c.touched; reduced += c.reduced; most = maxOf(most, c.most)
            seconds += blocks * 192 / 48000.0; combos++
            core.close()
        }
        println("MAD MONKEY: $combos settings, $strikes strikes, %.0f s rendered in %.0f s; the bells asked for %+.1f dBFS, the phone got at most %.2f dBFS; flat tops %d, broken samples %d, guard %d"
            .format(seconds, (System.nanoTime() - t0) / 1e9, db(loudestAsked.toDouble()), db(worst.toDouble()), flat, bad, guarded))
        println("MAD MONKEY true peak %.2f dBTP; the limiter worked in %.0f%% of the time, %.1f dB on average, %.1f dB at most"
            .format(db(truest), 100.0 * touched / blockCount, reduced / blockCount, most))
        assertTrue("true peak ${db(truest)}", db(truest) <= -1.0)
        assertTrue("the test must be loud enough to need the limiter", loudestAsked > 1f)
        assertTrue("peak ${db(worst.toDouble())}", worst <= Limiter.CEILING)
        assertTrue(db(worst.toDouble()) <= -0.999)
        assertEquals(0, flat); assertEquals(0, bad); assertEquals(0L, guarded)
    }

    @Test fun aLongStormWithAFullScaleRecordingOnTop() {
        val rnd = Random(2)
        val core = ModelCore(json, mallets); core.keepWarm(); core.setParam(Param.MALLET, 1.0); core.setParam(Param.RING, 1.6)
        val c = Chain(core)
        var step = 0.0; var g = 1.0
        for (b in 0 until 250 * 20) {
            if (b % 2 == 0) repeat(4) { core.strike(rnd.nextInt(3), 1f, rnd.nextFloat(), 0f) }
            c.block(extra = if (b % 500 < 250) 1f else 0f)          // a square wave at full scale, on and off
            step = maxOf(step, abs(c.bus.gain - g)); g = c.bus.gain
        }
        println("STORM 20 s: asked %+.1f dBFS, got %.2f dBFS, flat %d, guard %d, the gain moved at most %.4f per block"
            .format(db(c.before.toDouble()), db(c.after.toDouble()), c.flat, c.bus.guarded, step))
        println("STORM true peak %.2f dBTP".format(db(c.truePeak)))
        assertTrue(c.after <= Limiter.CEILING); assertTrue("true peak ${db(c.truePeak)}", db(c.truePeak) <= -1.0)
        assertEquals(0, c.bad); assertEquals(0L, c.bus.guarded)
    }

    /** the gain never jumps: from one sample to the next it moves by no more than one step of the look-ahead */
    @Test fun theGainIsSmooth() {
        val rnd = Random(3); val bus = Limiter(48000)
        val l = FloatArray(1); val r = FloatArray(1); var g = 1.0; var most = 0.0
        for (i in 0 until 200000) {
            l[0] = if (rnd.nextInt(700) == 0 || i / 9000 % 2 == 1) (rnd.nextFloat() * 8 - 4) else rnd.nextFloat() * 0.2f; r[0] = l[0]
            bus.process(l, r, 1)
            assertTrue(abs(l[0]) <= Limiter.CEILING)
            most = maxOf(most, abs(bus.gain - g)); g = bus.gain
        }
        println("LIMITER: largest gain step %.5f per sample (limit %.5f)".format(most, 1.0 / Limiter.LOOK))
        assertTrue(most <= 1.0 / Limiter.LOOK + 1e-9); assertEquals(0L, bus.guarded)
    }

    @Test fun oneStrikeIsUntouched() {
        var loudest = 0f
        for (mallet in listOf(0.0, 0.3162, 1.0)) for (bell in 0..2) for (height in listOf(0f, 0.5f, 1f)) for (angle in listOf(-0.785f, 0f, 0.785f)) {
            val a = ModelCore(json, mallets, malletGain = mallet); val b = ModelCore(json, mallets, malletGain = mallet)
            a.strike(bell, 1f, height, angle); b.strike(bell, 1f, height, angle)
            val n = 48000
            val al = FloatArray(n); val ar = FloatArray(n); a.render(al, ar, n)
            val bl = FloatArray(n); val br = FloatArray(n); b.render(bl, br, n)
            val bus = Limiter(48000); bus.process(bl, br, n)
            assertEquals(1f, bus.minGain, 0f)
            for (i in Limiter.LOOK until n) assertTrue(bl[i] == al[i - Limiter.LOOK])
            for (i in 0 until n) loudest = maxOf(loudest, abs(al[i]), abs(ar[i]))
        }
        println("ONE STRIKE: loudest %.2f dBFS, never touched by the limiter".format(db(loudest.toDouble())))
        assertTrue(loudest < Limiter.TARGET)
    }

    /** how much the limiter does in ordinary playing: one bell after another, at the approved settings and at fuller ones */
    @Test fun ordinaryPlaying() {
        fun play(name: String, chords: Boolean, set: ModelCore.() -> Unit) {
            val rnd = Random(4); val core = ModelCore(json, mallets); core.set()
            val c = Chain(core); var step = 0
            for (b in 0 until 250 * 60) {
                if (b % 150 == 0) {                                     // a strike every 0.6 s for a minute
                    if (chords && step % 5 == 4) for (k in 0..2) core.strike(k, 0.85f, 0.5f, 0f)
                    else core.strike(step % 3, 0.7f + 0.3f * rnd.nextFloat(), 0.2f + 0.6f * rnd.nextFloat(), rnd.nextFloat() * 0.8f - 0.4f)
                    step++
                }
                c.block()
            }
            println("ORDINARY $name: asked %+.1f dBFS, got %.2f dBFS, true peak %.2f dBTP; the limiter worked in %.1f%% of the time, %.2f dB on average, %.1f dB at most"
                .format(db(c.before.toDouble()), db(c.after.toDouble()), db(c.truePeak), 100.0 * c.touched / c.blocks, c.reduced / c.blocks, c.most))
            assertTrue(c.after <= Limiter.CEILING); assertTrue(db(c.truePeak) <= -1.0)
        }
        play("single strikes, approved settings", false) { }
        play("single strikes and a chord now and then, approved settings", true) { }
        play("fuller settings (medium mallet, hand 4, long, bright, deep, room)", true) {
            setParam(Param.MALLET, 0.5623); setParam(Param.HAND, 4.0); setParam(Param.RING, 1.6); setParam(Param.TONE, 0.3); setParam(Param.BEAT, 1.5); setParam(Param.SPACE, 1.0) }
    }

    /** the live core, kept warm and heated by WarmUp, sounds as the recorder's own */
    @Test fun keptWarmSoundsTheSame() {
        WarmUp.run({ ModelCore(json, mallets) }, 192, 1.0)
        val a = ModelCore(json, mallets); val b = ModelCore(json, mallets); b.keepWarm()
        val l = FloatArray(96000); val r = FloatArray(96000); val x = FloatArray(96000); val y = FloatArray(96000)
        a.render(l, r, 48000); b.render(x, y, 48000)
        a.strike(1, 1f); b.strike(1, 1f)
        a.render(l, r, 96000); b.render(x, y, 96000)
        for (i in 0 until 96000) assertEquals(l[i], x[i], 1e-6f)
    }

    @Test fun aRecordingPlaysIntoTheStreamAndTapers() {
        val f = File.createTempFile("take", ".wav"); f.deleteOnExit()
        val n = 48000 * 3; val l = FloatArray(n) { 0.25f }
        Wav.Writer(f, 48000).use { it.write(l, l, n) }
        fun waitFor(p: TakePlayer, bl: FloatArray, br: FloatArray) { repeat(500) { bl.fill(0f); br.fill(0f); p.mixInto(bl, br, 192); if (bl[0] != 0f) return; Thread.sleep(2) } }
        val p = TakePlayer(); var ended = false; p.onEnd = { ended = true }
        val bl = FloatArray(192); val br = FloatArray(192)
        p.play(f); waitFor(p, bl, br)
        assertEquals(0.25f, bl[100], 1e-4f)
        p.fadeOut()
        var prev = bl[191]; var frames = 0
        while (!ended && frames < 96000) {
            bl.fill(0f); br.fill(0f); p.mixInto(bl, br, 192); frames += 192
            for (v in bl) { assertTrue(v <= prev + 1e-6f); prev = v }
            Thread.sleep(1)
        }
        assertTrue(ended); assertEquals(0f, prev, 1e-4f); assertTrue("taper $frames", frames in 66000..69000)
    }
}
