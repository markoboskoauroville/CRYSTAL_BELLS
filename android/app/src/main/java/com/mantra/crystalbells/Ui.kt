package com.mantra.crystalbells

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.mantra.theme.HelpKey
import com.mantra.theme.Space
import com.mantra.theme.control
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

// Every colour and the type come from the one theme, com.mantra.theme.Space (tune them there).
val GROUND = Space.GROUND
val SAND = Space.LIGHT
val GREY = Space.DIM
val AMBER = Space.WARM
val PLATE = Color(0xFFF4F3F2)       // the Resonance Group's off-white, behind its dark logo
val GOLD = Space.GOLD

fun mono(size: Int, color: Color = SAND, bold: Boolean = false): TextStyle = Space.text(size, color, bold)

/** A word that acts: short, capital, no box (the Camera language's keys). Dim and dead when not [enabled]. */
@Composable
fun Word(text: String, help: HelpKey, modifier: Modifier = Modifier, color: Color = SAND, size: Int = 13, enabled: Boolean = true, onClick: () -> Unit) {
    BasicText(text, modifier.alpha(if (enabled) 1f else 0.35f).control(help, enabled, onClick)
        .padding(horizontal = 8.dp, vertical = 10.dp), style = mono(size, color, bold = true))
}

/** Text no larger than [max] times: for the fixed furniture of a screen, which must all stay on it. */
@Composable
fun Capped(max: Float = 1.3f, content: @Composable () -> Unit) {
    val d = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(d.density, minOf(d.fontScale, max)), content = content)
}

/** A small dialog on the ground colour with a title, its content and the words that close it. */
@Composable
fun Ask(title: String, onDismiss: () -> Unit, actions: @Composable () -> Unit, content: @Composable () -> Unit = {}) {
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().background(Color(0xF00B0E14), RoundedCornerShape(18.dp)).border(1.dp, Space.GLASS_EDGE, RoundedCornerShape(18.dp)).padding(22.dp)) {
            BasicText(title, style = mono(15, SAND, true))
            Box(Modifier.padding(vertical = 12.dp)) { content() }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { actions() }
        }
    }
}

fun clock(s: Double): String { val t = s.toInt(); return "%d:%02d".format(t / 60, t % 60) }
