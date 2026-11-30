package com.mantra.player

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.cos

/**
 * v24, THE SPACES: real places, measured. Each is an impulse response from OpenAIR (University of York's Open Acoustic
 * Impulse Response Library), CC BY 4.0, prepared by tools/make_spaces.py (private repo): B-format decoded to stereo where
 * needed (two virtual cardioids pointing left and right), resampled to 48 kHz, started at the direct sound, ended where
 * the decay meets the noise floor with a fade, the level set so that every space sounds about as loud (the energy in
 * the bells' band, 150 Hz to 5 kHz, is 1), 16-bit. [gain] puts back the level the 16-bit file was scaled from, times the
 * v24 measurement of SpacesTest.theSpacesAreAboutEquallyLoud (the bells' own strikes through each space): every space at
 * LEVEL 50 % sits 6 LU under the dry bells (at 100 %, as loud as them).
 * The files live in the player's assets, player/spaces/<id>.irw (a WAV; its own extension keeps it compressed in the APK).
 */
class SpaceInfo(
    val id: String, val name: String, val title: String, val place: String, val about: String,
    val gain: Float, val seconds: Double, val credit: String, val url: String,
    val licence: String = "CC BY 4.0", val changes: String = SpaceInfo.CHANGES,
) {
    val file: String get() = "$id.irw"
    companion object {
        const val CHANGES = "trimmed, faded, level normalised, resampled to 48 kHz, 16-bit"
        const val CHANGES_B = "decoded from B-format to stereo, trimmed, faded, level normalised, resampled to 48 kHz, 16-bit"
    }
}

object Spaces {
    /** DRY is 0 in [Param.SPACE]; space k (1…) is ALL[k − 1] */
    val ALL = listOf(
        SpaceInfo("hamilton", "Hamilton", "Hamilton Mausoleum", "Hamilton, Scotland",
            "A domed stone mausoleum (1858), famous for the longest echo of any building: a whisper hangs for many seconds.",
            0.090276f, 11.0, "www.openairlib.net, Audiolab University of York, Damian T. Murphy",
            "https://www.openair.hosted.york.ac.uk/?page_id=502"),
        SpaceInfo("stpauls", "St Paul's", "St Paul's Cathedral, under the dome", "London, England",
            "Wren's cathedral, measured under its great dome (2022).",
            0.261984f, 9.0, "www.openairlib.net, Damian Murphy, Aglaia Foteinou, Frank Stevens",
            "https://www.openair.hosted.york.ac.uk/?page_id=1516", changes = SpaceInfo.CHANGES_B),
        SpaceInfo("minster", "Minster", "York Minster", "York, England",
            "The largest medieval gothic cathedral in Britain, measured in its nave.",
            0.072563f, 7.5, "www.openairlib.net, Audiolab University of York, Damian T. Murphy",
            "https://www.openair.hosted.york.ac.uk/?page_id=797"),
        SpaceInfo("ladychapel", "Lady Chapel", "Lady Chapel, St Albans Cathedral", "St Albans, England",
            "A medieval chapel at the east end of the cathedral: intimate, warm stone.",
            0.249212f, 3.5, "www.openairlib.net, Audiolab University of York, Marcin Gorzel, Gavin Kearney, Aglaia Foteinou, Sorrel Hoare, Simon Shelley",
            "https://www.openair.hosted.york.ac.uk/?page_id=595"),
        SpaceInfo("newgrange", "Newgrange", "Newgrange passage tomb", "Boyne Valley, Ireland",
            "A Neolithic passage tomb (about 3200 BC), its stone chamber known for its low resonance.",
            0.334887f, 2.5, "www.openairlib.net, Audiolab University of York, Francis Stevens",
            "https://www.openair.hosted.york.ac.uk/?page_id=611", changes = SpaceInfo.CHANGES_B),
        SpaceInfo("maeshowe", "Maes Howe", "Maes Howe chambered cairn", "Orkney, Scotland",
            "A Neolithic chambered cairn (about 3000 BC): a small chamber of great flat stones.",
            0.168870f, 0.858, "www.openairlib.net, Audiolab University of York, Damian T. Murphy",
            "https://www.openair.hosted.york.ac.uk/?page_id=602"),
        SpaceInfo("creswell", "Cave", "Robin Hood Cave, Creswell Crags", "Derbyshire, England",
            "A limestone cave of the Ice Age, measured deep inside.",
            0.089905f, 1.373, "www.openairlib.net",
            "https://www.openair.hosted.york.ac.uk/?page_id=441", changes = SpaceInfo.CHANGES_B),
        SpaceInfo("mine", "Mine", "Gill Heads Mine", "Yorkshire Dales, England",
            "A disused lead mine near Trollers Gill, measured underground.",
            0.290580f, 2.0, "www.openairlib.net, Andrew Chadwick, Simon Shelley",
            "https://www.openair.hosted.york.ac.uk/?page_id=494", changes = SpaceInfo.CHANGES_B),
    )

    /** LENGTH: the share of the space's decay that is kept (the rest faded away) */
    val LENGTHS = doubleArrayOf(1.0, 0.75, 0.5, 0.25)
    fun lengthIndex(v: Double): Int { var b = 0; for (i in LENGTHS.indices) if (kotlin.math.abs(LENGTHS[i] - v) < kotlin.math.abs(LENGTHS[b] - v)) b = i; return b }
    /** one small number for a (space, length) pair; small enough that it is never a new object when boxed */
    fun key(space: Int, length: Int) = space * 4 + length

    /** how the app (assets) or a test (files) reads a space's file */
    @Volatile private var open: ((String) -> ByteArray)? = null
    fun init(open: (String) -> ByteArray) { this.open = open }

    /** true when the spaces can sound: the native convolver is there and the files can be read */
    val available: Boolean get() = open != null && ConvolverNative.loaded

    const val HEAD = 256
    const val TAIL = 4096

    /** the stereo IR of space [space] (1…) at [length] (index into [LENGTHS]), level applied; null if it cannot be read */
    fun ir(space: Int, length: Int): Pair<FloatArray, FloatArray>? {
        val info = ALL.getOrNull(space - 1) ?: return null
        val bytes = runCatching { open?.invoke(info.file) }.getOrNull() ?: return null
        val (l, r) = decode(bytes) ?: return null
        for (i in l.indices) { l[i] *= info.gain; r[i] *= info.gain }
        val f = LENGTHS[length.coerceIn(0, LENGTHS.size - 1)]
        if (f >= 1.0) return l to r
        // a shorter space: keep the first part and let it die away over its second half (raised cosine)
        val n = maxOf(HEAD, (l.size * f).toInt())
        val from = n / 2
        for (i in from until n) { val g = (0.5 + 0.5 * cos(PI * (i - from) / (n - from))).toFloat(); l[i] *= g; r[i] *= g }
        return l.copyOf(n) to r.copyOf(n)
    }

    /** a ready convolver for this pair (made now, on the calling thread); 0 if it cannot be */
    fun build(space: Int, length: Int): Long {
        if (!ConvolverNative.loaded) return 0
        val (l, r) = ir(space, length) ?: return 0
        return ConvolverNative.create(l, r, l.size, HEAD, TAIL)
    }

    /** 16-bit (or float) WAV bytes into left and right */
    internal fun decode(b: ByteArray): Pair<FloatArray, FloatArray>? {
        val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        if (b.size < 44 || String(b, 0, 4) != "RIFF" || String(b, 8, 4) != "WAVE") return null
        var p = 12; var ch = 0; var bits = 0; var fmt = 1
        while (p + 8 <= b.size) {
            val id = String(b, p, 4); val size = bb.getInt(p + 4)
            if (id == "fmt ") { fmt = bb.getShort(p + 8).toInt(); ch = bb.getShort(p + 10).toInt(); bits = bb.getShort(p + 22).toInt() }
            else if (id == "data") {
                val bps = bits / 8; if (ch < 1 || bps < 2) return null
                val n = minOf(size, b.size - p - 8) / (ch * bps)
                val l = FloatArray(n); val r = FloatArray(n)
                var o = p + 8
                for (i in 0 until n) {
                    for (c in 0 until ch) {
                        val v = if (fmt == 3 && bps == 4) bb.getFloat(o) else if (bps == 2) bb.getShort(o) / 32768f else bb.getInt(o) / 2147483648f
                        if (c == 0) { l[i] = v; r[i] = v } else if (c == 1) r[i] = v
                        o += bps
                    }
                }
                return l to r
            }
            p += 8 + size + (size and 1)
        }
        return null
    }
}

/** the native side: HiFi-LoFi's FFTConvolver (MIT), two channels from one input (cpp/spaces_jni.cpp) */
object ConvolverNative {
    val loaded: Boolean = runCatching { System.loadLibrary("crystalspaces") }.isSuccess
    @JvmStatic external fun create(irL: FloatArray, irR: FloatArray, n: Int, head: Int, tail: Int): Long
    /** convolves [n] samples of [input] into [outL] and [outR] (overwritten) */
    @JvmStatic external fun process(h: Long, input: FloatArray, outL: FloatArray, outR: FloatArray, n: Int)
    @JvmStatic external fun destroy(h: Long)
}

/**
 * v24, THE BANK of ready convolvers for the live sound: making one (reading the IR, its FFTs) takes milliseconds, which
 * the audio thread must never spend. The app asks for the space BEFORE it tells the engine ([prepare], one job after the
 * other, so the engine's settings and the bank always agree); the audio thread only takes ([take]), asks for a spare
 * ([ask]) or gives back ([release]); those three make nothing new and never wait. One thread makes and frees.
 */
object SpaceBank {
    private val ready = ConcurrentHashMap<Int, ConcurrentLinkedQueue<Long>>()
    private val order = ConcurrentLinkedQueue<Long>()
    private val jobs = LinkedBlockingQueue<Runnable>()
    private val asks = IntArray(64); private val askHead = AtomicInteger(0); private val askTail = AtomicInteger(0)
    private val gone = LongArray(64); private val goneHead = AtomicInteger(0); private val goneTail = AtomicInteger(0)
    @Volatile private var thread: Thread? = null
    /** how many times the audio thread found nothing ready and made one itself (should stay 0) */
    @Volatile var misses = 0

    @Synchronized fun start() {
        if (thread != null) return
        thread = Thread({
            while (true) {
                val job = jobs.poll(20, TimeUnit.MILLISECONDS)
                job?.run()
                while (askHead.get() != askTail.get()) { val k = asks[askTail.get() % 64]; askTail.incrementAndGet(); put(k) }
                while (goneHead.get() != goneTail.get()) { val h = gone[goneTail.get() % 64]; goneTail.incrementAndGet(); ConvolverNative.destroy(h) }
            }
        }, "spaces").apply { isDaemon = true; start() }
    }

    private fun put(key: Int) {
        val h = Spaces.build(key / 4, key % 4)
        if (h == 0L) return
        ready.getOrPut(key) { ConcurrentLinkedQueue() }.add(h)
        order.add(h)
        // keep few: the oldest unused ones are freed
        while (order.size > 3) { val o = order.poll() ?: break; for (q in ready.values) if (q.remove(o)) { ConvolverNative.destroy(o); break } }
    }

    /** makes the space ready, then calls [then] (which tells the engine), on the bank's thread, in order */
    fun prepare(key: Int, then: () -> Unit) {
        start()
        jobs.add(Runnable { if (key % 4 >= 0 && key / 4 > 0 && ready[key].isNullOrEmpty()) put(key); then() })
    }

    /** the audio thread: a ready convolver for [key], or 0 */
    fun take(key: Int): Long {
        val h = ready[key]?.poll() ?: return 0
        return h
    }

    /** the audio thread: a spare for [key], soon */
    fun ask(key: Int) {
        val h = askHead.get(); if (h - askTail.get() >= 64) return
        asks[h % 64] = key; askHead.set(h + 1)
    }

    /** the audio thread: this one is no longer needed */
    fun release(h: Long) {
        if (h == 0L) return
        val p = goneHead.get(); if (p - goneTail.get() >= 64) { ConvolverNative.destroy(h); return }
        gone[p % 64] = h; goneHead.set(p + 1)
    }
}
