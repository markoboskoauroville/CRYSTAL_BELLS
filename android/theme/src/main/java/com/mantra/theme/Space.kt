package com.mantra.theme

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlin.math.sin

/**
 * SPACE, the look of the whole app (Marko, 28.11.2026: "floating in the air ... beyond physics, metaphysical ...
 * the whole app should be like this"): deep dark space, soft light, slow breathing motion, glass-like translucent
 * surfaces, generous emptiness, quiet type; transitions drift and fade. Tune it here; every screen reads it.
 */
object Space {
    // the ground and the light
    val VOID = Color(0xFF030407)                 // deep space
    val GROUND = Color(0xFF06080C)
    val GLASS = Color(0x14DDEBFF)                // a translucent surface
    val GLASS_EDGE = Color(0x26DDEBFF)
    val LIGHT = Color(0xFFEDE6D6)                // words: warm, soft, high contrast on the void
    val DIM = Color(0xFF8E96A3)                  // secondary words (contrast ≥ 6:1 on VOID)
    val FAINT = Color(0xFF4A515C)                // grid, quiet lines
    val GLOW = Color(0xFFCFE6FF)                 // the light of the bells, the analyzer's lines
    val GOLD = Color(0xFFB9AD86)                 // headings: the Resonance Group's gold, lifted for the dark
    val WARM = Color(0xFFE8C88E)                 // amber, gentle: what is sounding, the tone key
    val REC = Color(0xFFE0574F)                  // ONE use only: the dot while recording (no other red anywhere)
    val SAND = Color(0xFFF2DDB4)                 // the Mantra sand (kept for the ground rules)

    fun text(size: Int, color: Color = LIGHT, bold: Boolean = false) = TextStyle(
        fontFamily = FontFamily.Monospace, fontSize = size.sp, color = color,
        fontWeight = if (bold) FontWeight.Medium else FontWeight.Light, lineHeight = (size * 1.55).sp,
        letterSpacing = (size * 0.02).sp,
    )

    /** a drift, not a snap: the length and easing of every screen change and fade */
    fun <T> drift(ms: Int = 900) = tween<T>(ms, easing = FastOutSlowInEasing)
}

/**
 * The background of every screen: the void with two very soft clouds of light that breathe slowly (a 23 s and a
 * 31 s cycle), never enough to compete with the words.
 */
@Composable
fun SpaceBackground(modifier: Modifier = Modifier.fillMaxSize(), strength: Float = 1f) {
    var t by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) { while (true) withFrameNanos { t = it / 1e9f } }
    Canvas(modifier) {
        drawRect(Space.VOID)
        val a = 0.06f + 0.025f * sin(t * 2 * Math.PI.toFloat() / 23f)
        val b = 0.045f + 0.02f * sin(t * 2 * Math.PI.toFloat() / 31f + 1.7f)
        drawCircle(Brush.radialGradient(listOf(Color(0xFF2B3A55).copy(alpha = a * strength * 4), Color.Transparent),
            Offset(size.width * 0.3f, size.height * 0.28f), size.width * 0.9f), size.width * 0.9f, Offset(size.width * 0.3f, size.height * 0.28f))
        drawCircle(Brush.radialGradient(listOf(Color(0xFF3A2E46).copy(alpha = b * strength * 4), Color.Transparent),
            Offset(size.width * 0.75f, size.height * 0.72f), size.width * 0.8f), size.width * 0.8f, Offset(size.width * 0.75f, size.height * 0.72f))
    }
}
