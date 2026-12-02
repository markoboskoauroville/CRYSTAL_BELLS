package com.mantra.crystalbells

import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.mantra.player.Ripple
import com.mantra.theme.HelpKey
import com.mantra.theme.Space
import com.mantra.theme.control
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin

// The two keys that live on both sides of the coin (PLAY and ANALYZE), each made once.

/**
 * RECORD, quiet and white: a white outline, a white dot and the word. While recording only the dot turns red (the one
 * red thing in the app) and grows and shrinks gently on the same 7 s breath on which the instrument floats.
 */
@Composable
fun RecordKey(modifier: Modifier = Modifier) {
    val c = LocalContext.current
    val recording by Studio.recording
    val saving by Studio.saving
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(recording) { while (recording) { now = System.currentTimeMillis(); delay(250) } }
    val breath = rememberInfiniteTransition(label = "rec").animateFloat(0f, 1f,
        infiniteRepeatable(tween(BREATH_MS, easing = LinearEasing)), label = "breath")
    val shape = RoundedCornerShape(24.dp)
    Row(modifier.heightIn(min = 44.dp).clip(shape).border(1.dp, Color.White.copy(alpha = 0.75f), shape)
        .control(HelpKey.RECORD, enabled = !saving) {
            if (!recording) Studio.startRecording() else Studio.stopRecording { t ->
                (c as? android.app.Activity)?.runOnUiThread {
                    Toast.makeText(c, if (t == null) "Nothing was played: no recording saved." else "Saved in PLAYER: ${t.name}", Toast.LENGTH_LONG).show()
                }
            }
        }.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (!saving) Canvas(Modifier.padding(end = 8.dp).size(14.dp)) {
            val r = 4.5.dp.toPx()
            if (recording) drawCircle(Space.REC, r * (1.1f + 0.35f * sin(breath.value * 2 * PI.toFloat())))
            else drawCircle(Color.White, r)
        }
        val time = clock(((now - Studio.recorder.startedAt) / 1000.0).coerceAtLeast(0.0))
        BasicText(when { saving -> "SAVING…"; recording -> "STOP  $time"; else -> "RECORD" },
            style = mono(13, Color.White, true), softWrap = false)
    }
}

/** the period of the instrument's float (Stage.kt), which the recording dot shares */
private const val BREATH_MS = 7000

/**
 * S, STOP SOUND: a small round key of the same family as H, half transparent and quiet, above the other keys. One
 * press lays hands on all the bells at once; everything tapers away.
 */
@Composable
fun StopSoundKey(modifier: Modifier = Modifier) {
    // S and F side by side: F is the full screen key
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        StopKey()
        FullScreenKey()
    }
}

@Composable
private fun StopKey() {
    // where this key is on the screen, for the ripple that starts there
    val centre = remember { floatArrayOf(0f, 0f) }
    Box(Modifier.size(48.dp).onGloballyPositioned { val c = it.boundsInRoot().center; centre[0] = c.x; centre[1] = c.y }
        .clip(CircleShape).control(HelpKey.STOP_SOUND) { Studio.stopSound(); StopRipple.start(Offset(centre[0], centre[1])) },
        contentAlignment = Alignment.Center) {
        Box(Modifier.size(36.dp).background(SAND.copy(alpha = 0.10f), CircleShape).border(1.dp, GREY.copy(alpha = 0.6f), CircleShape),
            contentAlignment = Alignment.Center) {
            BasicText("S", style = mono(15, SAND.copy(alpha = 0.8f), true))
        }
    }
}

/** v28: F, FULL SCREEN: hides the status bar and the navigation bar; a swipe from the edge shows them for a moment. Press again to bring them back. */
@Composable
private fun FullScreenKey() {
    val c = LocalContext.current
    var full by remember { mutableStateOf(false) }
    Box(Modifier.size(48.dp).clip(CircleShape).control(HelpKey.FULL_SCREEN) {
        val w = (c as? android.app.Activity)?.window ?: return@control
        full = !full
        val ctl = WindowCompat.getInsetsController(w, w.decorView)
        if (full) {
            ctl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            ctl.hide(WindowInsetsCompat.Type.systemBars())
        } else ctl.show(WindowInsetsCompat.Type.systemBars())
    }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(36.dp).background(SAND.copy(alpha = if (full) 0.22f else 0.10f), CircleShape).border(1.dp, GREY.copy(alpha = 0.6f), CircleShape),
            contentAlignment = Alignment.Center) {
            BasicText("F", style = mono(15, SAND.copy(alpha = 0.8f), true))
        }
    }
}

/** v23: the S key's ripple, asked for here and drawn by [StopRippleLayer] over the whole screen */
object StopRipple {
    var count by mutableIntStateOf(0)
        private set
    var origin = Offset.Zero
        private set
    fun start(at: Offset) { origin = at; count++ }
}

/** Thin rings of light from the S key, out and home again. It only draws: it has no touch of its own, so it blocks none. */
@Composable
fun StopRippleLayer() {
    val n = StopRipple.count
    val p = remember { Animatable(1f) }
    // a new press starts the gesture afresh
    LaunchedEffect(n) { if (n > 0) { p.snapTo(0f); p.animateTo(1f, tween(Ripple.MILLIS, easing = LinearEasing)) } }
    Canvas(Modifier.fillMaxSize()) {
        val at = p.value.toDouble()
        if (n == 0 || at >= 1.0) return@Canvas
        val key = 18.dp.toPx()                       // the S circle's own radius: the rings start on it and end in it
        val widest = size.width * 0.52f
        for (i in 0 until Ripple.RINGS) {
            val r = Ripple.radius(i, at); val a = Ripple.strength(i, at).toFloat()
            if (r < 0 || a <= 0f) continue
            val radius = key * (1f - 0.9f * ((at.toFloat() - 0.75f) / 0.25f).coerceIn(0f, 1f)) + widest * r.toFloat()
            drawCircle(SAND.copy(alpha = 0.10f * a), radius, StopRipple.origin, style = Stroke(5.dp.toPx()))
            drawCircle(Color.White.copy(alpha = 0.55f * a), radius, StopRipple.origin, style = Stroke(1.dp.toPx()))
        }
    }
}

