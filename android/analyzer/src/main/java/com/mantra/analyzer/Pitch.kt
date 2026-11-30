package com.mantra.analyzer

/** The pitch of what sounds. (The Mac app's YIN, made for the voice, left with the microphone in v16.) */
object Pitch {
    /**
     * v8, FOR BELLS: the lowest strong peak of a long spectrum (Hann, 16384 points = 0.34 s at 48 kHz): the lowest local
     * maximum between 50 Hz and 2 kHz that is within 20 dB of the strongest, refined by a parabola through its log
     * magnitudes. YIN (the Mac app's) assumes harmonic partials; a bell's are not (bell 3: 350, 652, 700 Hz), and
     * on the physical model's own renders YIN read bell 1 as G#2 and bell 3 anywhere from −47 to +46 cents, while this
     * reads G3 +8.6, D4 +4.9, F4 +3.5 (model: +8.5, +5.0, +4.9). Returns Hz, 0 when nothing stands out.
     */
    fun spectral(x: FloatArray, rate: Double, fft: Fft, window: FloatArray, fmin: Double = 50.0, fmax: Double = 2000.0, within: Float = 20f): Double {
        val n = fft.n
        if (x.size < n) return 0.0
        val re = FloatArray(n) { x[x.size - n + it] * window[it] }; val im = FloatArray(n)
        var e = 0f; for (v in re) e += v * v
        if (e / n < 1e-9f) return 0.0
        fft.transform(re, im)
        val k0 = maxOf(1, (fmin * n / rate).toInt()); val k1 = minOf(n / 2 - 2, (fmax * n / rate).toInt())
        val db = FloatArray(k1 + 2) { k -> if (k == 0) -300f else (10 * kotlin.math.log10((re[k] * re[k] + im[k] * im[k]).toDouble() + 1e-24)).toFloat() }
        var top = -300f
        for (k in k0..k1) if (db[k] > top) top = db[k]
        for (k in k0 + 1 until k1) {
            if (db[k] >= top - within && db[k] >= db[k - 1] && db[k] >= db[k + 1]) {
                val a = db[k - 1]; val b = db[k]; val c = db[k + 1]; val den = a - 2 * b + c
                val d = if (den != 0f) 0.5 * (a - c) / den else 0.0
                return (k + d) * rate / n
            }
        }
        return 0.0
    }

    /** a periodic Hann window, for [spectral] */
    fun hann(n: Int) = FloatArray(n) { (0.5 * (1 - kotlin.math.cos(2 * Math.PI * it / n))).toFloat() }
}
