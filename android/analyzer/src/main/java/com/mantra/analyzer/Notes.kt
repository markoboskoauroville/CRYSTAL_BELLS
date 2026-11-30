package com.mantra.analyzer

import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

// Crosshair.swift: the piano's arithmetic. A4 = 440 Hz = MIDI 69, middle C = C4.
val NOTE_NAMES = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

/** the MIDI key nearest to a frequency */
fun midi(f: Double): Int = (69 + 12 * log2(f / 440)).roundToInt()
fun noteName(m: Int): String = NOTE_NAMES[((m % 12) + 12) % 12] + (Math.floorDiv(m, 12) - 1)
fun note(f: Double): String = noteName(midi(f))
fun frequency(midi: Int): Double = 440 * 2.0.pow((midi - 69) / 12.0)
/** cents from the nearest key: −50 … +50 (Pitch.swift) */
fun cents(f: Double): Double = 1200 * log2(f / frequency(midi(f)))

/** 200 Hz (G3), 2.4 kHz (D7) */
fun hz(f: Double): String {
    val v = if (f >= 1000) "%.1f kHz".format(f / 1000) else "%.0f Hz".format(f)
    return if (f in 16.0..20000.0) "$v (${note(f)})" else v
}

/** 12.34 s, or m:ss.s past a minute */
fun secs(t: Double): String =
    if (t >= 60) "%d:%04.1f".format((t / 60).toInt(), t % 60) else "%.2f s".format(t)
