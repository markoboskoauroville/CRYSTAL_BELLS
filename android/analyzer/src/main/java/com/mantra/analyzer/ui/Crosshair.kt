package com.mantra.analyzer.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import com.mantra.theme.HelpKey
import com.mantra.theme.LocalHelp
import com.mantra.theme.control
import com.mantra.theme.helpTarget

/**
 * THE CROSSHAIR (Crosshair.swift), by touch: a finger on any graph draws two lines through it and writes the graph's
 * own x and y reading on the horizontal line, x left of the vertical line and y right of it; near an edge both move to
 * the side with room. It stays 3 s after the finger lifts. Nothing is consumed, so the pages still swipe.
 * [demo] parks it at a fraction of the graph (for screenshots).
 */
fun Modifier.crosshair(key: HelpKey, demo: Offset? = null, read: (Offset, Size) -> Pair<String, String>): Modifier = composed {
    // v16: HELP on: a press explains the graph instead of drawing the crosshair
    if (LocalHelp.current != null) return@composed this.control(key) {}
    val entered = Modifier.helpTarget(key)
    var at by remember { mutableStateOf<Offset?>(null) }
    var upAt by remember { mutableStateOf(0L) }
    val tm = rememberTextMeasurer()
    this.then(entered)
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                at = down.position; upAt = 0L
                while (true) {
                    val e = awaitPointerEvent()
                    val c = e.changes.firstOrNull() ?: break
                    if (c.pressed) at = c.position
                    if (e.changes.none { it.pressed }) break
                }
                upAt = System.currentTimeMillis()
            }
        }
        .drawWithContent {
            drawContent()
            val p = at?.takeIf { upAt == 0L || System.currentTimeMillis() - upAt < 3000 }
                ?: demo?.let { Offset(it.x * size.width, it.y * size.height) } ?: return@drawWithContent
            if (p.x < 0 || p.y < 0 || p.x > size.width || p.y > size.height) return@drawWithContent
            val line = Color.White.copy(alpha = 0.55f)
            drawLine(line, Offset(p.x, 0f), Offset(p.x, size.height), 1f)
            drawLine(line, Offset(0f, p.y), Offset(size.width, p.y), 1f)
            val (xs, ys) = read(p, size)
            val style = Look.mono(12, Look.SAND, bold = true).copy(shadow = Shadow(Color.Black, Offset.Zero, 4f))
            val mx = if (xs.isEmpty()) null else tm.measure(xs, style)
            val my = if (ys.isEmpty()) null else tm.measure(ys, style)
            val gap = 8f
            val h = maxOf(mx?.size?.height ?: 0, my?.size?.height ?: 0).toFloat()
            val top = if (p.y - h - 2 >= 0) p.y - h - 2 else p.y + 4
            val wx = (mx?.size?.width ?: 0).toFloat(); val wy = (my?.size?.width ?: 0).toFloat()
            var xLeft = p.x - gap - wx; var yLeft = p.x + gap
            if (xLeft < 0) { xLeft = p.x + gap; yLeft = xLeft + wx + 2 * gap }
            if (yLeft + wy > size.width) { yLeft = p.x - gap - wy; xLeft = yLeft - 2 * gap - wx }
            mx?.let { drawText(it, topLeft = Offset(xLeft, top)) }
            my?.let { drawText(it, topLeft = Offset(yLeft, top)) }
        }
}
