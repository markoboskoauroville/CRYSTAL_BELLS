package com.mantra.analyzer

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/** One frame of every meter (Analyzer.swift Snap, the parts this app shows). */
class Snap(
    val momentary: Double = -70.0, val shortTerm: Double = -70.0, val integrated: Double = -70.0, val range: Double = 0.0,
    val truePeak: DoubleArray = doubleArrayOf(-70.0, -70.0), val truePeakMax: DoubleArray = doubleArrayOf(-70.0, -70.0),
    val truePeakHold: DoubleArray = doubleArrayOf(-70.0, -70.0),
    val rms: DoubleArray = doubleArrayOf(-70.0, -70.0), val peak: DoubleArray = doubleArrayOf(-70.0, -70.0),
    val peakMax: DoubleArray = doubleArrayOf(-70.0, -70.0),
    val specRange: Double = 90.0,
    val pitch: Double = 0.0, val pitchClarity: Double = 0.0,
    val spectrum: FloatArray = FloatArray(0), val peakLine: FloatArray = FloatArray(0),
    val history: DoubleArray = DoubleArray(0),
    val clipped: Int = 0, val rate: Double = 48000.0, val signal: Boolean = false,
    val gramHead: Long = 0,
)

/**
 * Analyzer.swift's settings (FabFilter Pro-Q's analyzer plus a meter's HOLD): hold seconds (0 off, infinity = freeze),
 * speed (the spectrum's release), range 60/90/120 dB, tilt dB/oct about 1 kHz, resolution 2048/4096/8192 points.
 */
data class MeterSettings(
    val hold: Double = 2.0,
    val speed: Int = 2,
    val range: Double = 90.0,
    val tilt: Double = 0.0,
    val nbits: Int = 13,
) {
    val release: Float get() = SPEEDS[speed.coerceIn(0, 4)].second
    companion object {
        val SPEEDS = listOf("VERY SLOW" to 6f, "SLOW" to 12f, "MEDIUM" to 30f, "FAST" to 60f, "VERY FAST" to 120f)
        val HOLDS = listOf(0.0, 0.5, 1.0, 2.0, 5.0, 10.0, Double.POSITIVE_INFINITY)
        val RANGES = listOf(60.0, 90.0, 120.0)
        val TILTS = listOf(0.0, 1.5, 3.0, 4.5, 6.0)
    }
}

/**
 * THE METERS, from the ring, about 30 times a second, off the audio threads: the port of Analyzer.swift tick().
 *   loudness      EBU R128 (Loudness.kt, libebur128's method): momentary, short-term, integrated, range, true peak
 *   levels        x42 Kmeterdsp: RMS and digital peak per channel, hold marks per HOLD
 *   spectrum      FFT 8192, Blackman–Harris, 512 log columns 20 Hz … 20 kHz, release by SPEED, peak line by HOLD
 *   spectrogram   one column per frame, the app's palette over −120 … 0 dB, 600 columns × 1024 rows
 *   pitch         the lowest strong peak of a long spectrum (made for bells), for the piano's note and cents
 *   history       short-term every 100 ms, the last 60 s
 */
class Analyzer(val ring: Ring) {
    var rate = 48000
        private set
    @Volatile var settings = MeterSettings()
    private val cursor = Cursor()
    private var loud = Loudness(rate)
    private var km = arrayOf(KMeter(rate.toFloat()), KMeter(rate.toFloat()))
    private var nbits = 13
    private var fft = Fft(nbits)
    private var window = Fft.blackmanHarris(fft.n)
    private var histL = FloatArray(fft.n)
    private var histR = FloatArray(fft.n)
    val columns = 512
    private var spec = FloatArray(columns) { -140f }
    private var peakLine = FloatArray(columns) { -140f }
    private var heldAt = DoubleArray(columns)
    private val history = ArrayDeque<Double>()
    private var lastHistory = 0.0
    private var clips = 0
    private val pitches = ArrayDeque<Pair<Double, Double>>()
    private val pitchFft = Fft(14)
    private val pitchWindow = Pitch.hann(1 shl 14)
    private val pitchHist = FloatArray(1 shl 14)
    /** how many times the analysis had to skip ahead (it was too slow) */
    var skipped = 0
        private set
    private val holdPeak = doubleArrayOf(-70.0, -70.0)
    private val peakHeldAt = doubleArrayOf(0.0, 0.0)
    private val tpHold = doubleArrayOf(-70.0, -70.0)
    private val tpHeldAt = doubleArrayOf(0.0, 0.0)
    private var bufL = FloatArray(0)
    private var bufR = FloatArray(0)
    @Volatile var snap = Snap()
        private set

    /** the scrolling spectrogram, row-major ARGB (row 0 = the top = the highest frequency) */
    val gram = IntArray(GRAM_COLUMNS * GRAM_ROWS) { 0xFF000000.toInt() }
    @Volatile var gramHead = 0L
        private set

    var clock: () -> Double = { System.nanoTime() / 1e9 }

    fun reset(newRate: Int = rate) {
        rate = newRate
        loud = Loudness(rate)
        km = arrayOf(KMeter(rate.toFloat()), KMeter(rate.toFloat()))
        nbits = settings.nbits.coerceIn(11, 13)
        fft = Fft(nbits); window = Fft.blackmanHarris(fft.n)
        histL = FloatArray(fft.n); histR = FloatArray(fft.n)
        spec = FloatArray(columns) { -140f }; peakLine = FloatArray(columns) { -140f }; heldAt = DoubleArray(columns)
        history.clear(); clips = 0; pitches.clear(); pitchHist.fill(0f)
        holdPeak.fill(-70.0); tpHold.fill(-70.0)
        gram.fill(0xFF000000.toInt()); gramHead = 0
        cursor.pos = ring.fill()
        snap = Snap(rate = rate.toDouble())
    }

    private fun held(old: Double, new: Double, at: DoubleArray, i: Int, fall: Double): Double {
        val t = clock()
        if (new >= old) { at[i] = t; return new }
        val h = settings.hold
        if (h.isInfinite() || t - at[i] < h) return old
        return max(new, old - fall)
    }

    fun tick(): Snap {
        if (settings.nbits != nbits) reset(rate)
        // v5: the meters show NOW. A slow device (or a long pause) that leaves the analysis more than half a second
        // behind skips to the last tenth of a second instead of working through old sound (seen on a slow emulator:
        // the spectrum then showed sound from long before)
        val behind = ring.fill() - cursor.pos
        if (behind > rate / 2) { cursor.pos = ring.fill() - rate / 10; skipped++ }
        val avail = min(rate.toLong(), ring.fill() - cursor.pos).toInt()
        var signal = false
        if (avail > 0) {
            if (bufL.size < avail) { bufL = FloatArray(avail); bufR = FloatArray(avail) }
            ring.read(cursor, bufL, bufR, avail)
            val l = bufL; val r = bufR
            loud.add(arrayOf(l, r), avail)
            km[0].process(l, avail); km[1].process(r, avail)
            val n = fft.n
            if (avail >= n) {
                System.arraycopy(l, avail - n, histL, 0, n); System.arraycopy(r, avail - n, histR, 0, n)
            } else {
                System.arraycopy(histL, avail, histL, 0, n - avail); System.arraycopy(l, 0, histL, n - avail, avail)
                System.arraycopy(histR, avail, histR, 0, n - avail); System.arraycopy(r, 0, histR, n - avail, avail)
            }
            // the mono history for the bells' pitch (16384 samples)
            val pn = pitchHist.size
            if (avail >= pn) for (i in 0 until pn) pitchHist[i] = (l[avail - pn + i] + r[avail - pn + i]) / 2
            else { System.arraycopy(pitchHist, avail, pitchHist, 0, pn - avail); for (i in 0 until avail) pitchHist[pn - avail + i] = (l[i] + r[i]) / 2 }
            val full = 10.0.pow(-0.1 / 20).toFloat()
            var mx = 0f
            for (i in 0 until avail) {
                if (abs(l[i]) >= full || abs(r[i]) >= full) clips++
                mx = max(mx, abs(l[i]))
            }
            signal = mx > 1e-5f
        }
        val tp = DoubleArray(2); val tpm = DoubleArray(2); val rms = DoubleArray(2); val pk = DoubleArray(2)
        val pkMax = DoubleArray(2); val tpH = DoubleArray(2)
        for (c in 0..1) {
            tp[c] = 20 * log10(max(loud.prevTruePeak[c], 1e-7))
            tpm[c] = 20 * log10(max(loud.truePeakMax[c], 1e-7))
            val (rm, p) = km[c].read()
            rms[c] = 20 * log10(max(rm.toDouble(), 1e-7)); pk[c] = 20 * log10(max(p.toDouble(), 1e-7))
            holdPeak[c] = held(holdPeak[c], pk[c], peakHeldAt, c, 20.0 / 30); pkMax[c] = holdPeak[c]
            tpHold[c] = held(tpHold[c], tp[c], tpHeldAt, c, 20.0 / 30); tpH[c] = tpHold[c]
        }
        var pitch = 0.0; var clarity = 0.0
        if (signal) {
            pitch = Pitch.spectral(pitchHist, rate.toDouble(), pitchFft, pitchWindow); clarity = if (pitch > 0) 1.0 else 0.0
        }
        // the note shown is the median of the last 1.25 s of readings (about one beat of a split fundamental,
        // bell 1 beats at 0.96 Hz)
        val now = clock()
        if (pitch > 0) pitches.addLast(now to pitch)
        while (pitches.isNotEmpty() && now - pitches.first().first > MEDIAN_SECONDS) pitches.removeFirst()
        if (pitches.size >= 3) pitch = pitches.map { it.second }.sorted()[pitches.size / 2]
        val st = loud.shortTerm
        val t = clock()
        if (t - lastHistory >= 0.1) {
            lastHistory = t; history.addLast(st); while (history.size > 600) history.removeFirst()
        }
        spectrumAndGram(max(avail, 1).toDouble() / rate)
        val s = Snap(
            momentary = loud.momentary, shortTerm = st, integrated = loud.integrated, range = loud.range,
            truePeak = tp, truePeakMax = tpm, truePeakHold = tpH, rms = rms, peak = pk, peakMax = pkMax,
            specRange = settings.range, pitch = pitch, pitchClarity = clarity,
            spectrum = spec.copyOf(), peakLine = peakLine.copyOf(), history = history.toDoubleArray(),
            clipped = clips, rate = rate.toDouble(), signal = signal, gramHead = gramHead,
        )
        snap = s
        return s
    }

    private fun spectrumAndGram(dt: Double) {
        val dl = fft.powerDb(histL, window)
        val dr = fft.powerDb(histR, window)
        val half = fft.n / 2
        val nyq = rate / 2.0
        val fmax = min(20000.0, nyq)
        fun bin(f: Double) = max(1, min(half - 1, (f / nyq * half).toInt()))
        val rel = settings.release * dt.toFloat()
        val fall = (20 * dt).toFloat()
        val tilt = settings.tilt.toFloat()
        val t = clock(); val hold = settings.hold
        for (c in 0 until columns) {
            val f0 = 20 * (fmax / 20).pow(c.toDouble() / columns)
            val f1 = 20 * (fmax / 20).pow((c + 1).toDouble() / columns)
            var m = -140f
            val b0 = bin(f0); val b1 = max(b0, bin(f1))
            for (b in b0..b1) m = max(m, max(dl[b], dr[b]))
            if (tilt != 0f) m += tilt * log2(sqrt(f0 * f1) / 1000).toFloat()
            spec[c] = if (m > spec[c]) m else max(m, spec[c] - rel)
            if (spec[c] >= peakLine[c]) { peakLine[c] = spec[c]; heldAt[c] = t }
            else if (!hold.isInfinite() && t - heldAt[c] >= hold) peakLine[c] = max(spec[c], peakLine[c] - fall)
        }
        // SPECTROGRAM: one column per frame, Spek's palette over −120 … 0 dB, top row first
        val x = (gramHead % GRAM_COLUMNS).toInt()
        val gh = GRAM_ROWS
        for (y in 0 until gh) {
            val f = 20 * (nyq / 20).pow((gh - 1 - y).toDouble() / (gh - 1))
            val b = bin(f)
            val lvl = ((max(dl[b], dr[b]) + 120) / 120).coerceIn(0f, 1f)
            gram[y * GRAM_COLUMNS + x] = Palette.lut[(lvl * 255).toInt()]
        }
        gramHead++
    }

    companion object {
        const val MEDIAN_SECONDS = 1.25
        const val GRAM_COLUMNS = 600     // 600 columns at 30 a second: 20 s (GPU.swift)
        const val GRAM_ROWS = 1024       // 20 Hz … half the rate
    }
}
