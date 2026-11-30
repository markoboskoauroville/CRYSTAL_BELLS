package com.mantra.analyzer.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.mantra.analyzer.NOTE_NAMES
import com.mantra.analyzer.Palette
import com.mantra.analyzer.Snap
import com.mantra.analyzer.cents
import com.mantra.analyzer.frequency
import com.mantra.analyzer.hz
import com.mantra.analyzer.midi
import com.mantra.analyzer.note
import com.mantra.analyzer.noteName
import com.mantra.theme.HelpKey
import com.mantra.theme.LocalHelp
import com.mantra.theme.helpTarget
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** SPECTRUM (LiveView.swift SpectrumView): rainbow bars on a log axis, the white peak line, the dB grid; the piano under it. */
@Composable
fun SpectrumWithPiano(s: Snap, modifier: Modifier = Modifier, tone: Int? = null, demo: Offset? = null, onKey: (Int) -> Unit = {}) {
    Column(modifier) {
        SpectrumView(s, Modifier.fillMaxWidth().weight(1f), tone, demo)
        Spacer(Modifier.height(6.dp))
        PianoView(fmax = min(20000.0, s.rate / 2), pitch = s.pitch, playing = tone, onKey = onKey,
            modifier = Modifier.fillMaxWidth().height(72.dp))
    }
}

@Composable
fun SpectrumView(s: Snap, modifier: Modifier = Modifier, tone: Int? = null, demo: Offset? = null) {
    val tm = rememberTextMeasurer()
    val fmax = min(20000.0, s.rate / 2)
    Canvas(modifier.crosshair(HelpKey.SPECTRUM_GRAPH, demo) { p, size ->
        hz(20 * (fmax / 20).pow((p.x / size.width).toDouble())) to "%.1f dB".format(-(p.y / size.height) * s.specRange)
    }) {
        fun xf(f: Double) = (log10(f / 20) / log10(fmax / 20)).toFloat() * size.width
        val range = s.specRange
        val step = if (range <= 60) 6.0 else if (range <= 90) 10.0 else 12.0
        fun yd(d: Float) = min(1.0, -d / range).toFloat() * size.height
        val lab = Look.mono(10, Look.TEXT)
        var d = 0.0
        while (d <= range) {
            val y = yd(-d.toFloat())
            drawLine(Look.LINE, Offset(0f, y), Offset(size.width, y), 1f)
            label(tm, "${-d.toInt()}", Offset(4f, y + 2), lab)
            d += step
        }
        for (f in listOf(50.0, 100.0, 200.0, 500.0, 1000.0, 2000.0, 5000.0, 10000.0, 20000.0)) {
            if (f > fmax) continue
            val x = xf(f)
            drawLine(Look.LINE, Offset(x, 0f), Offset(x, size.height), 1f)
            label(tm, if (f >= 1000) "${(f / 1000).toInt()}k" else "${f.toInt()}", Offset(x + 3, size.height - 34), lab)
        }
        val n = s.spectrum.size
        if (n < 2) return@Canvas
        val cw = size.width / n
        // v5: the sound as light (the theme): a soft luminous body under a bright line, no rainbow
        val body = Path(); val edge = Path()
        body.moveTo(0f, size.height)
        for (i in 0 until n) {
            val pt = Offset((i + 0.5f) * cw, yd(s.spectrum[i]))
            body.lineTo(pt.x, pt.y)
            if (i == 0) edge.moveTo(pt.x, pt.y) else edge.lineTo(pt.x, pt.y)
        }
        body.lineTo(size.width, size.height); body.close()
        drawPath(body, Brush.verticalGradient(listOf(Look.GLOW.copy(alpha = 0.32f), Look.GLOW.copy(alpha = 0.02f)), 0f, size.height))
        drawPath(edge, Look.GLOW.copy(alpha = 0.25f), style = Stroke(6f))
        drawPath(edge, Look.GLOW.copy(alpha = 0.9f), style = Stroke(1.6f))
        val p = Path()
        for (i in 0 until n) {
            val pt = Offset((i + 0.5f) * cw, yd(s.peakLine[i]))
            if (i == 0) p.moveTo(pt.x, pt.y) else p.lineTo(pt.x, pt.y)
        }
        drawPath(p, Color.White.copy(alpha = 0.45f), style = Stroke(1.2f))
        // the sounding key's exact frequency through the grid
        if (tone != null) {
            val f = frequency(tone)
            if (f in 20.0..fmax) {
                val x = xf(f)
                drawLine(Look.AMBER, Offset(x, 0f), Offset(x, size.height), 4f)
                val t = "%s  %.1f Hz".format(noteName(tone), f)
                val m = tm.measure(t, Look.mono(12, Look.AMBER, true))
                drawText(m, topLeft = Offset(if (x < size.width - m.size.width - 12) x + 8 else x - 8 - m.size.width, 6f))
            }
        }
    }
}

/**
 * THE PIANO (Crosshair.swift Piano): every key at its frequency on the spectrum's log axis, white keys full height,
 * black keys 62 %, each C named; the sounding key amber, the detected note green with its cents (deep green within 10).
 * A tap on a key toggles a pure sine at it (Pitch.swift Tone).
 */
@Composable
fun PianoView(fmax: Double, pitch: Double, playing: Int?, onKey: (Int) -> Unit, modifier: Modifier = Modifier) {
    val help = LocalHelp.current
    val tm = rememberTextMeasurer()
    val black = setOf(1, 3, 6, 8, 10)
    fun isBlack(m: Int) = black.contains(((m % 12) + 12) % 12)
    Canvas(modifier.helpTarget(HelpKey.PIANO).pointerInput(fmax, help != null) {
        detectTapGestures { pt ->
            if (help != null) { help(HelpKey.PIANO); return@detectTapGestures }
            val w = size.width.toFloat(); val h = size.height.toFloat()
            fun xf(f: Double) = (log10(f / 20) / log10(fmax / 20)).toFloat() * w
            fun edges(m: Int) = xf(frequency(m) / 2.0.pow(1 / 24.0)) to xf(frequency(m) * 2.0.pow(1 / 24.0))
            val near = midi(20 * (fmax / 20).pow((pt.x / w).toDouble()))
            var key = near
            var found = false
            if (pt.y < h * 0.62f) for (m in near - 1..near + 1) if (isBlack(m)) {
                val (a, b) = edges(m); if (pt.x >= a && pt.x < b) { key = m; found = true }
            }
            if (!found) for (m in near - 2..near + 2) if (!isBlack(m)) {
                val below = if (isBlack(m - 1)) edges(m - 1).first else edges(m).first
                val above = if (isBlack(m + 1)) edges(m + 1).second else edges(m).second
                if (pt.x >= below && pt.x < above) key = m
            }
            onKey(key)
        }
    }) {
        fun xf(f: Double) = (log10(f / 20) / log10(fmax / 20)).toFloat() * size.width
        fun edges(m: Int) = xf(frequency(m) / 2.0.pow(1 / 24.0)) to xf(frequency(m) * 2.0.pow(1 / 24.0))
        val lo = midi(20.0); val hi = midi(fmax)
        for (m in lo..hi) if (!isBlack(m)) {
            val below = if (isBlack(m - 1)) edges(m - 1).first else edges(m).first
            val above = if (isBlack(m + 1)) edges(m + 1).second else edges(m).second
            drawRect(Color(0.78f, 0.78f, 0.78f), Offset(below, 0f), Size(max(0.5f, above - below), size.height))
            drawRect(Color(0.25f, 0.25f, 0.25f), Offset(below, 0f), Size(max(0.5f, above - below), size.height), style = Stroke(1f))
            if (m % 12 == 0 && above - below > 18) {
                val t = tm.measure("C${m / 12 - 1}", Look.mono(8, Color(0.25f, 0.25f, 0.25f), true))
                drawText(t, topLeft = Offset((below + above) / 2 - t.size.width / 2, size.height - t.size.height - 2))
            }
        }
        for (m in lo..hi) if (isBlack(m)) {
            val (a, b) = edges(m)
            drawRect(Color(0.08f, 0.08f, 0.08f), Offset(a, 0f), Size(max(0.5f, b - a), size.height * 0.62f))
        }
        if (playing != null && playing in lo..hi) {
            val (a, b) = edges(playing)
            val w = max(16f, b - a)
            val bh = if (isBlack(playing)) size.height * 0.62f else size.height
            drawRect(Look.AMBER.copy(alpha = 0.9f), Offset((a + b) / 2 - w / 2, 0f), Size(w, bh))
            drawRect(Color.White, Offset((a + b) / 2 - w / 2, 0f), Size(w, bh), style = Stroke(3f))
        }
        if (pitch > 20 && pitch < fmax) {
            val m = midi(pitch)
            if (m in lo..hi) {
                val (a, b) = edges(m)
                drawRect(Look.GREEN.copy(alpha = 0.85f), Offset(a, 0f), Size(max(4f, b - a), if (isBlack(m)) size.height * 0.62f else size.height))
            }
            val x = xf(pitch)
            drawLine(Color.White, Offset(x, 0f), Offset(x, size.height), 3f)
            val c = cents(pitch)
            val t = tm.measure("%s %+.0f¢".format(note(pitch), c),
                Look.mono(13, if (abs(c) <= 10) Color(0f, 0.45f, 0.15f) else Color(0.05f, 0.05f, 0.05f), true))
            val left = if (x + 10 + t.size.width < size.width) x + 10 else x - 10 - t.size.width
            drawRect(Color.White.copy(alpha = 0.85f), Offset(left - 4, size.height * 0.55f), Size(t.size.width + 8f, t.size.height.toFloat()))
            drawText(t, topLeft = Offset(left, size.height * 0.55f))
        }
    }
}

/** "A4  440.0 Hz" */
fun keyLabel(k: Int) = "%s  %.1f Hz".format(NOTE_NAMES[((k % 12) + 12) % 12] + (Math.floorDiv(k, 12) - 1), frequency(k))
