package com.mantra.analyzer

/**
 * The spectrogram's colours, from the app's own light: black, deep blue, the bells' glow, warm, white. (v18: Spek's
 * palette, which passed through red, left: the app has one red thing only, the dot while recording.)
 */
object Palette {
    private val STOPS = listOf(0.0 to 0x000000, 0.30 to 0x0A1430, 0.55 to 0x28477A, 0.72 to 0x78A4D6,
        0.84 to 0xCFE6FF, 0.93 to 0xE8C88E, 1.0 to 0xFFFFFF)

    /** level 0…1 to an opaque ARGB int */
    fun color(l: Double): Int {
        val x = l.coerceIn(0.0, 1.0)
        val i = STOPS.indexOfLast { it.first <= x }.coerceAtMost(STOPS.size - 2)
        val (a, ca) = STOPS[i]; val (b, cb) = STOPS[i + 1]
        val k = (x - a) / (b - a)
        fun mix(shift: Int) = (((ca shr shift) and 255) + (((cb shr shift) and 255) - ((ca shr shift) and 255)) * k + 0.5).toInt()
        return (0xFF shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }

    /** 256 entries of [color], for the spectrogram */
    val lut = IntArray(256) { color(it / 255.0) }
}
