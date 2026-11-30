package com.mantra.analyzer.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.mantra.analyzer.Analyzer
import com.mantra.analyzer.Snap
import com.mantra.analyzer.hz
import com.mantra.theme.HelpKey
import com.mantra.theme.control
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** The four pages of the analyzer on a phone: one meter fills the screen, the tabs (or a swipe) change it. */
val PAGES = listOf("SPECTRUM", "SPECTROGRAM", "LEVELS", "LOUDNESS")
private val PAGE_KEYS = listOf(HelpKey.SPECTRUM_TAB, HelpKey.SPECTROGRAM_TAB, HelpKey.LEVELS_TAB, HelpKey.LOUDNESS_TAB)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AnalyzerMeters(
    s: Snap, analyzer: Analyzer, modifier: Modifier = Modifier, tone: Int? = null, onKey: (Int) -> Unit = {},
    initialPage: Int = 0, demo: Offset? = null,
) {
    val pager = rememberPagerState(initialPage = initialPage) { PAGES.size }
    val scope = rememberCoroutineScope()
    Column(modifier) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            PAGES.forEachIndexed { i, name ->
                val on = pager.currentPage == i
                BasicText(name, Modifier.control(PAGE_KEYS[i]) { scope.launch { pager.animateScrollToPage(i) } }.padding(vertical = 10.dp, horizontal = 2.dp),
                    style = Look.mono(11, if (on) Look.SAND else Look.GREY, on))
            }
        }
        HorizontalPager(pager, Modifier.fillMaxWidth().weight(1f)) { page ->
            Box(Modifier.fillMaxSize().padding(4.dp)) {
                when (page) {
                    0 -> SpectrumWithPiano(s, Modifier.fillMaxSize(), tone, demo, onKey)
                    1 -> SpectrogramView(s, analyzer, Modifier.fillMaxSize(), demo)
                    2 -> LevelsView(s, Modifier.fillMaxSize(), demo)
                    else -> LoudnessView(s, Modifier.fillMaxSize(), demo)
                }
            }
        }
    }
}

/** SPECTROGRAM: scrolling, newest at the right, Spek's palette, log frequency 20 Hz … half the rate. */
@Composable
fun SpectrogramView(s: Snap, analyzer: Analyzer, modifier: Modifier = Modifier, demo: Offset? = null) {
    val W = Analyzer.GRAM_COLUMNS; val H = Analyzer.GRAM_ROWS
    val bmp = remember { Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888) }
    val img = remember(bmp) { bmp.asImageBitmap() }
    val tm = rememberTextMeasurer()
    val nyq = s.rate / 2
    Canvas(modifier.crosshair(HelpKey.SPECTROGRAM_GRAPH, demo) { p, size ->
        "-%.1f s".format((1 - p.x / size.width) * W / 30.0) to hz(20 * (nyq / 20).pow(1 - (p.y / size.height).toDouble()))
    }) {
        bmp.setPixels(analyzer.gram, 0, W, 0, 0, W, H)
        val head = (s.gramHead % W).toInt()
        val full = s.gramHead >= W
        val dh = size.height.roundToInt(); val dw = size.width
        if (full) {
            // oldest (head … W) on the left, newest (0 … head) on the right
            val wa = ((W - head) * dw / W).roundToInt()
            if (W - head > 0) drawImage(img, IntOffset(head, 0), IntSize(W - head, H), IntOffset(0, 0), IntSize(max(1, wa), dh))
            if (head > 0) drawImage(img, IntOffset(0, 0), IntSize(head, H), IntOffset(wa, 0), IntSize(max(1, dw.roundToInt() - wa), dh))
        } else if (head > 0) {
            val w = (head * dw / W).roundToInt()
            drawImage(img, IntOffset(0, 0), IntSize(head, H), IntOffset(dw.roundToInt() - w, 0), IntSize(max(1, w), dh))
        }
        val lab = Look.mono(10, Look.SAND)
        for (f in listOf(100.0, 1000.0, 10000.0)) {
            if (f >= nyq) continue
            val y = (1 - kotlin.math.log10(f / 20) / kotlin.math.log10(nyq / 20)).toFloat() * size.height
            drawLine(Color.White.copy(alpha = 0.25f), Offset(0f, y), Offset(size.width, y), 1f)
            label(tm, if (f >= 1000) "${(f / 1000).toInt()}k" else "${f.toInt()}", Offset(4f, y + 2), lab)
        }
    }
}

/** LEVELS dBFS (LiveView.swift Bars): PEAK, RMS and TRUE PEAK, left and right, −60 … 0, amber above −3, hold marks. */
@Composable
fun LevelsView(s: Snap, modifier: Modifier = Modifier, demo: Offset? = null) {
    val tm = rememberTextMeasurer()
    val lo = -60.0
    fun y(d: Double, h: Float) = (max(0.0, min(1.0, (d - lo) / -lo))).toFloat() * h
    val left = 64f
    Canvas(modifier.crosshair(HelpKey.LEVELS_GRAPH, demo) { p, size ->
        val h = size.height - 40
        val d = lo + max(0f, min(1f, (h - p.y) / h)) * -lo
        val gw = (size.width - left) / 3
        val x = if (p.x >= left) {
            val g = min(2, ((p.x - left) / gw).toInt()); val c = if ((p.x - left - g * gw) < gw / 2) "L" else "R"
            listOf("PEAK", "RMS", "TRUE PEAK")[g] + " " + c
        } else ""
        x to "%.1f dBFS".format(d)
    }) {
        val h = size.height - 40
        val lab = Look.mono(10, Look.TEXT)
        var d = 0.0
        while (d >= -60) {
            val yy = h - y(d, h)
            label(tm, "${d.toInt()}", Offset(4f, yy - 14), lab)
            drawLine(Look.LINE, Offset(left - 8, yy), Offset(size.width, yy), 1f)
            d -= 6
        }
        val names = listOf("PEAK", "RMS", "TRUE PEAK")
        val gw = (size.width - left) / 3
        val blue = Brush.verticalGradient(listOf(Look.GLOW.copy(alpha = 0.85f), Look.GLOW.copy(alpha = 0.12f)), 0f, h)
        for (g in 0 until 3) {
            for (c in 0 until 2) {
                val v = when (g) { 0 -> s.peak[c]; 1 -> s.rms[c]; else -> s.truePeak[c] }
                val hold = when (g) { 0 -> s.peakMax[c]; 2 -> s.truePeakHold[c]; else -> -100.0 }
                val x = left + g * gw + c * gw / 2 + 6
                val bw = gw / 2 - 12
                val top = h - y(v, h)
                drawRect(blue, Offset(x, top), Size(bw, h - top))
                if (v > -3) { val t3 = h - y(-3.0, h); drawRect(Look.AMBER, Offset(x, top), Size(bw, t3 - top)) }
                if (hold > lo) { val hy = h - y(hold, h); drawRect(if (hold > -3) Look.AMBER else Color.White, Offset(x, hy - 2), Size(bw, 4f)) }
            }
            val t = tm.measure(names[g], Look.mono(11, Look.SAND, true))
            drawText(t, topLeft = Offset(left + g * gw + gw / 2 - t.size.width / 2, size.height - 30))
        }
    }
}

/** LOUDNESS EBU R128 (the numbers, nailed down) and the short-term history of the last 60 s. */
@Composable
fun LoudnessView(s: Snap, modifier: Modifier = Modifier, demo: Offset? = null) {
    BoxWithConstraints(modifier.padding(8.dp)) {
        // v17: on a short screen the numbers are smaller, so the history keeps room
        val short = maxHeight < 400.dp
        Column(Modifier.fillMaxSize()) {
            Big("MOMENTARY", s.momentary, "LUFS", short)
            Big("SHORT TERM", s.shortTerm, "LUFS", short)
            Big("INTEGRATED", s.integrated, "LUFS", short)
            Big("RANGE", s.range, "LU", short)
            Big("TRUE PEAK", max(s.truePeakMax[0], s.truePeakMax[1]), "dBTP", short, warn = max(s.truePeakMax[0], s.truePeakMax[1]) > -1)
            BasicText("SHORT TERM, 60 s", Modifier.padding(top = if (short) 4.dp else 12.dp, bottom = 4.dp), style = Look.mono(11, Look.GREY, true))
            HistoryView(s, Modifier.fillMaxWidth().weight(1f), demo)
        }
    }
}

@Composable
private fun Big(name: String, value: Double, unit: String, short: Boolean, warn: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = if (short) 0.dp else 4.dp), verticalAlignment = Alignment.Bottom) {
        BasicText(name, Modifier.width(118.dp), style = Look.mono(12, Look.TEXT, true))
        BasicText(if (value <= -69.9) "—" else "%.1f".format(value), Modifier.weight(1f),
            style = Look.mono(if (short) 15 else 30, if (warn) Look.AMBER else Look.SAND).copy(textAlign = TextAlign.End))
        BasicText(unit, Modifier.width(56.dp).padding(start = 8.dp), style = Look.mono(12, Look.TEXT))
    }
}

@Composable
fun HistoryView(s: Snap, modifier: Modifier = Modifier, demo: Offset? = null) {
    val tm = rememberTextMeasurer()
    Canvas(modifier.crosshair(HelpKey.LOUDNESS_GRAPH, demo) { p, size ->
        "-%.1f s".format((1 - p.x / size.width) * 60) to "%.1f LUFS".format((size.height - p.y) / size.height * 60 - 60)
    }) {
        fun y(d: Double) = max(0.0, min(1.0, (d + 60) / 60)).toFloat() * size.height
        for (t in listOf(-23.0, -14.0)) {
            val yy = size.height - y(t)
            drawLine(Look.AMBER.copy(alpha = 0.6f), Offset(0f, yy), Offset(size.width, yy), 1f,
                pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
            label(tm, "${t.toInt()}", Offset(4f, yy - 16), Look.mono(10, Look.AMBER))
        }
        val n = 600; val bw = size.width / n
        val hs = s.history
        for (i in hs.indices) {
            val x = (n - hs.size + i) * bw
            val hh = y(hs[i])
            drawRect(Look.GLOW.copy(alpha = 0.55f), Offset(x, size.height - hh), Size(bw + 0.5f, hh))
        }
        drawRect(Look.LINE, Offset.Zero, size, style = Stroke(1f))
    }
}
