package com.mantra.analyzer.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.drawText

// The Spectral Analyzer's colours (App.swift), on the Mantra ground.
// v5: the colours come from the app's one theme (com.mantra.theme.Space): luminous lines on deep black. The roles
// are the Mac app's (sung note green, sounding key amber, over −3 dB red); the hues are quieter.
object Look {
    val GROUND = com.mantra.theme.Space.VOID
    val SAND = com.mantra.theme.Space.LIGHT
    val GREY = com.mantra.theme.Space.DIM
    val GREEN = Color(0xFF8FE3B0)
    val AMBER = com.mantra.theme.Space.WARM
    val CYAN = com.mantra.theme.Space.GLOW
    val GLOW = com.mantra.theme.Space.GLOW
    val LINE = Color(0xFF151A22)
    val TEXT = Color(0xFF6E7684)

    fun mono(size: Int, color: Color = SAND, bold: Boolean = false): TextStyle = com.mantra.theme.Space.text(size, color, bold)
}

/**
 * A label at [at], measured first and kept inside the canvas. (drawText(measurer, text, topLeft) throws when topLeft
 * is at or past the bottom edge: its layout height goes negative. Seen in v2 on the bottom grid line.)
 */
fun androidx.compose.ui.graphics.drawscope.DrawScope.label(
    tm: androidx.compose.ui.text.TextMeasurer, text: String, at: androidx.compose.ui.geometry.Offset, style: TextStyle,
) {
    val m = tm.measure(text, style)
    val x = at.x.coerceIn(0f, maxOf(0f, size.width - m.size.width))
    val y = at.y.coerceIn(0f, maxOf(0f, size.height - m.size.height))
    drawText(m, topLeft = androidx.compose.ui.geometry.Offset(x, y))
}
