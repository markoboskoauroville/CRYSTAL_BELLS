package com.mantra.player

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.util.Log
import java.io.File
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The bells' sounds at the engine's rate. A real sample (bell_N.ogg, or .wav/.flac/.m4a) is decoded with MediaCodec
 * and resampled; while it is missing, a placeholder bell is synthesised (inharmonic partials with long decays, a slow
 * beat between two near fundamentals). [real] says which bells have their real sound.
 */
class SampleBank(private val c: Context, private val rate: Int) {
    val real = mutableListOf<Boolean>()

    fun load(spec: InstrumentSpec): Array<Sample?> {
        real.clear()
        return Array(spec.bells.size) { i ->
            val b = spec.bells[i]
            val path = candidates(b.sample).firstOrNull { InstrumentSpec.assetExists(c, it) }
            val decoded = path?.let { p -> runCatching { decode(p) }.onFailure { Log.w(TAG, "decode $p: $it") }.getOrNull() }
            real.add(decoded != null)
            Log.i(TAG, "bell ${b.n}: " + if (decoded != null) "sample $path" else "placeholder ${b.placeholderHz} Hz")
            decoded ?: synth(b.placeholderHz)
        }
    }

    private fun candidates(p: String): List<String> {
        val base = p.substringBeforeLast('.')
        return listOf(p, "$base.wav", "$base.flac", "$base.m4a", "$base.ogg").distinct()
    }

    /**
     * The decoded sound is kept in the app's files (16-bit, at the engine's rate) after the first start, so later
     * starts read it in a moment instead of decoding 70 s of Vorbis again. A failed decode (a busy codec service) is
     * tried twice more.
     */
    private fun decode(path: String): Sample {
        val size = runCatching { c.assets.openFd(path).use { it.length } }.getOrElse { c.assets.open(path).use { it.available().toLong() } }
        val cache = File(c.filesDir, "pcm/" + path.replace('/', '_') + "-$size-$rate.pcm")
        if (cache.exists()) runCatching { return readCache(cache) }.onFailure { cache.delete() }
        var last: Throwable? = null
        repeat(3) { attempt ->
            try {
                val t0 = System.currentTimeMillis()
                val s = decodeOnce(path)
                Log.i(TAG, "decoded $path: ${s.frames} frames in ${System.currentTimeMillis() - t0} ms (attempt ${attempt + 1})")
                runCatching { writeCache(cache, s) }
                return s
            } catch (e: Throwable) { last = e; Log.w(TAG, "decode $path attempt ${attempt + 1}: $e"); Thread.sleep(300) }
        }
        throw last ?: IllegalStateException("decode failed")
    }

    private fun writeCache(f: File, s: Sample) {
        f.parentFile?.mkdirs()
        val tmp = File(f.path + ".part")
        java.io.DataOutputStream(tmp.outputStream().buffered(1 shl 16)).use { o ->
            o.writeInt(s.frames)
            val bb = java.nio.ByteBuffer.allocate(s.frames * 4).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until s.frames) { bb.putShort(s.l[i]); bb.putShort(s.r[i]) }
            o.write(bb.array())
        }
        tmp.renameTo(f)
    }

    private fun readCache(f: File): Sample {
        java.io.DataInputStream(f.inputStream().buffered(1 shl 16)).use { i ->
            val n = i.readInt()
            val b = ByteArray(n * 4); i.readFully(b)
            val bb = java.nio.ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
            val l = ShortArray(n); val r = ShortArray(n)
            for (k in 0 until n) { l[k] = bb.getShort(); r[k] = bb.getShort() }
            Log.i(TAG, "read cached ${f.name}: $n frames")
            return withEnvelope(l, r)
        }
    }

    private fun decodeOnce(path: String): Sample {
        // the asset is copied to the cache first: MediaExtractor needs a seekable file, whatever the APK compressed
        val f = File(c.cacheDir, "samples/" + path.replace('/', '_'))
        f.parentFile?.mkdirs()
        if (!f.exists()) c.assets.open(path).use { i -> f.outputStream().use { o -> i.copyTo(o) } }
        val ex = MediaExtractor(); ex.setDataSource(f.path)
        val track = (0 until ex.trackCount).first { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/") }
        ex.selectTrack(track)
        val fmt = ex.getTrackFormat(track)
        val codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
        var srcRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val dur = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else 0L
        val outL = ShortList((dur * srcRate / 1_000_000).toInt() + 8192); val outR = ShortList(outL.capacity)
        try {
            codec.configure(fmt, null, null, 0); codec.start()
            var floatPcm = false
            val info = MediaCodec.BufferInfo()
            var inDone = false; var outDone = false
            while (!outDone) {
                if (!inDone) {
                    val ii = codec.dequeueInputBuffer(10000)
                    if (ii >= 0) {
                        val buf = codec.getInputBuffer(ii)!!
                        buf.clear()
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) { codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true }
                        else { codec.queueInputBuffer(ii, 0, n, maxOf(0L, ex.sampleTime), 0); ex.advance() }
                    }
                }
                val oi = codec.dequeueOutputBuffer(info, 10000)
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val of = codec.outputFormat
                    srcRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE); ch = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    floatPcm = of.containsKey(MediaFormat.KEY_PCM_ENCODING) && of.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                } else if (oi >= 0) {
                    val ob = codec.getOutputBuffer(oi)!!.order(ByteOrder.nativeOrder())
                    ob.position(info.offset); ob.limit(info.offset + info.size)
                    if (floatPcm) {
                        val fb = ob.asFloatBuffer()
                        while (fb.remaining() >= ch) { val a = fb.get(); val b = if (ch > 1) fb.get() else a; repeat(max(0, ch - 2)) { fb.get() }
                            outL.add((a.coerceIn(-1f, 1f) * 32767f).toInt().toShort()); outR.add((b.coerceIn(-1f, 1f) * 32767f).toInt().toShort()) }
                    } else {
                        val sb = ob.asShortBuffer()
                        while (sb.remaining() >= ch) { val a = sb.get(); val b = if (ch > 1) sb.get() else a; repeat(max(0, ch - 2)) { sb.get() }; outL.add(a); outR.add(b) }
                    }
                    codec.releaseOutputBuffer(oi, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
                }
            }
            codec.stop()
        } finally { codec.release(); ex.release() }
        var l = outL.toArray(); var r = outR.toArray()
        if (srcRate != rate) { l = resample(l, srcRate); r = resample(r, srcRate) }
        // the true silence at the end is not kept
        var end = l.size
        while (end > 0 && l[end - 1].toInt() == 0 && r[end - 1].toInt() == 0) end--
        if (end < l.size) { l = l.copyOf(end); r = r.copyOf(end) }
        return withEnvelope(l, r)
    }

    private fun resample(x: ShortArray, from: Int): ShortArray {
        val n = (x.size.toLong() * rate / from).toInt()
        val k = from.toDouble() / rate
        return ShortArray(n) { i ->
            val p = i * k; val a = p.toInt(); val f = (p - a).toFloat()
            val x0 = x.getOrElse(a) { 0 }.toFloat(); val x1 = x.getOrElse(a + 1) { 0 }.toFloat()
            (x0 + (x1 - x0) * f).toInt().toShort()
        }
    }

    /** a crystal-bowl-like placeholder: 8 s, partials 1, 2.76, 5.40, 8.9 with their own decays, −6 dBFS */
    fun synth(f: Double): Sample {
        val n = rate * 8
        val l = FloatArray(n); val r = FloatArray(n)
        val parts = listOf(Triple(1.0, 1.0, 5.5), Triple(2.76, 0.32, 2.4), Triple(5.40, 0.14, 1.1), Triple(8.93, 0.06, 0.5))
        var peak = 0f
        for (i in 0 until n) {
            val t = i.toDouble() / rate
            val attack = min(1.0, t / 0.004)
            var a = 0.0; var b = 0.0
            for ((k, amp, tau) in parts) {
                val e = amp * exp(-t / tau)
                a += e * sin(2 * PI * f * k * t)
                b += e * sin(2 * PI * (f * k + 0.35) * t + 0.6)       // a near twin: the slow beat crystal makes
            }
            l[i] = (attack * (0.62 * a + 0.38 * b)).toFloat()
            r[i] = (attack * (0.38 * a + 0.62 * b)).toFloat()
            peak = max(peak, max(kotlin.math.abs(l[i]), kotlin.math.abs(r[i])))
        }
        val g = 0.5f / max(peak, 1e-6f)
        for (i in 0 until n) { l[i] *= g; r[i] *= g }
        return withEnvelope(Mixer.toShorts(l), Mixer.toShorts(r))
    }

    private fun withEnvelope(l: ShortArray, r: ShortArray): Sample {
        val blk = 256
        val env = FloatArray((l.size + blk - 1) / blk) { b ->
            var s = 0.0; var k = 0
            for (i in b * blk until min(l.size, (b + 1) * blk)) { val a = l[i].toDouble(); val c = r[i].toDouble(); s += (a * a + c * c) / 2.0; k++ }
            sqrt(s / max(1, k)).toFloat()
        }
        val m = env.maxOrNull()?.takeIf { it > 0 } ?: 1f
        for (i in env.indices) env[i] = env[i] / m
        return Sample(l, r, env, blk)
    }

    private class ShortList(var capacity: Int) {
        var a = ShortArray(maxOf(capacity, 1024)); var n = 0
        fun add(v: Short) { if (n == a.size) a = a.copyOf(n + n / 2); a[n++] = v }
        fun toArray() = if (n == a.size) a else a.copyOf(n)
    }

    companion object { const val TAG = "CrystalBells" }
}
