package com.mantra.player

import android.graphics.RuntimeShader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.mantra.theme.HelpKey
import com.mantra.theme.helpTarget
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * PLAY: the instrument on black. Tap a bell and it sounds at once (multi-touch, overlapping); where the finger lands
 * sets the loudness (the centre of the bell is the fullest strike) and pressure, where the screen reports it.
 *
 * The picture, layer (a), works with no video at all:
 *  - idle: the whole instrument levitates (a slow float and breath, 7 s), faint glints wander over the glass, and a
 *    shadow under it breathes with the height;
 *  - struck: that bell trembles (its part of the photo drawn again, shaken, fading with the sound's own envelope), a
 *    shimmer of light ripples through the glass and a resonance ring runs outward from it. On Android 13+ the shimmer
 *    and the ring are one AGSL shader per bell; below 13 a radial glow and a drawn ring.
 * Layer (b), the video, is [VideoStage]: used instead of the photo when the instrument's clips are in its assets.
 */
@Composable
fun InstrumentStage(
    spec: InstrumentSpec,
    photo: ImageBitmap,
    engine: AudioEngine,
    modifier: Modifier = Modifier,
    video: VideoStage? = null,
    onStrike: (Int) -> Unit = {},
    onHand: (Int) -> Unit = {},
    cymatic: Boolean = false,
) {
    var t by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) { while (true) withFrameNanos { t = it / 1e9f } }
    val strikeAt = remember { FloatArray(spec.bells.size) { -100f } }
    val shaders = remember { if (Build.VERSION.SDK_INT >= 33) Shine.make(spec.bells.size) else null }
    val floatPx = 7f * LocalDensity.current.density
    val strikeCb by rememberUpdatedState(onStrike)
    val handCb by rememberUpdatedState(onHand)
    // v10: every touch that is not on a bell is a hand, from the moment it goes down
    val touches = remember { HashMap<Long, Touch>() }
    val visuals = remember { ArrayList<Visual>() }
    val nextId = remember { intArrayOf(1) }
    val holds = remember { ArrayList<Hold>() }
    val view = androidx.compose.ui.platform.LocalView.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val ghost = remember { runCatching { GhostHand(ctx) }.getOrNull() }
    // v20: WAVES CYMATIC (Android 13+): each ringing bell's water figure instead of its rings
    val water = remember { if (Build.VERSION.SDK_INT >= 33) runCatching { CymaticLight() }.onFailure { Log.w(SampleBank.TAG, "cymatic: $it") }.getOrNull() else null }
    val showWater by rememberUpdatedState(cymatic && water != null)
    val waterCentre = remember { Array(spec.bells.size) { Offset.Zero } }
    val waterRadius = remember { FloatArray(spec.bells.size) }
    // v20: WAVES NORMAL (Android 13+): the bells' circular waves in one field, adding and cancelling
    val ripples = remember { if (Build.VERSION.SDK_INT >= 33) runCatching { InterferenceLight() }.onFailure { Log.w(SampleBank.TAG, "interference: $it") }.getOrNull() else null }
    // v16: HELP on: a touch on a bell or between them is explained instead of played
    val help = com.mantra.theme.LocalHelp.current
    val helpCb by rememberUpdatedState(help)
    val aspect = photo.width.toFloat() / photo.height

    BoxWithConstraints(modifier) {
        val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
        // v17: on a short stage the instrument is sized by the bells, not by the photo's empty top and bottom
        val top = spec.bells.minOf { it.region.cy - it.region.ry }; val bottom = spec.bells.maxOf { it.region.cy + it.region.ry }
        val needed = (bottom - top + 0.14f).coerceAtMost(1f)        // the share of the photo's height that must show
        val fitW = min(w, h / needed * aspect); val fitH = fitW / aspect
        val cropped = fitH > h + 1f
        val base = Rect(Offset((w - fitW) / 2, if (cropped) h / 2 - (top + bottom) / 2 * fitH else (h - fitH) / 2), Size(fitW, fitH))
        fun lift(time: Float) = if (video != null) 0f else sin(time * 2 * PI.toFloat() / 7f) * floatPx
        fun rectAt(time: Float) = base.translate(0f, lift(time))

        if (video != null) video.Surface(base)

        // v21: HELP names a bell or the hand's space under the finger (the same test a strike makes)
        val named = Modifier.helpTarget(HelpKey.HAND_BETWEEN) { p ->
            val r = rectAt(t); val x = (p.x - r.left) / r.width; val y = (p.y - r.top) / r.height
            var best = -1; var bestD = 1f
            spec.bells.forEachIndexed { i, b -> val d = b.area.distance(x, y); if (d <= bestD) { bestD = d; best = i } }
            bellKey(if (best >= 0) spec.bells[best].n else 0)
        }
        Canvas(Modifier.fillMaxSize().then(named).graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.pointerInput(spec, w, h, help != null) {
            /** per-bell weights of a hand at (x, y) in fractions of the picture: the nearest bell (or pair) 1.0, far ones 0.25 */
            fun weights(x: Float, y: Float, r: Rect): FloatArray {
                val k = r.height / r.width
                val d = FloatArray(spec.bells.size) { i -> val g = spec.bells[i].region
                    val dx = x - g.cx; val dy = (y - g.cy) * k; sqrt(dx * dx + dy * dy) }
                val dmin = d.minOrNull() ?: 0f
                return FloatArray(d.size) { i -> val q = (d[i] - dmin) / 0.12f; 0.25f + 0.75f * kotlin.math.exp(-q * q) }
            }
            try { awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent()
                    val r = rectAt(t)
                    for (c in e.changes) {
                        val x = (c.position.x - r.left) / r.width; val y = (c.position.y - r.top) / r.height
                        val tch = touches[c.id.value]
                        if (c.changedToDown()) {
                            // a bell is its region; EVERYTHING else on the picture is a hand (no dead zones)
                            var best = -1; var bestD = 1f
                            spec.bells.forEachIndexed { i, b -> val d = b.area.distance(x, y); if (d <= bestD) { bestD = d; best = i } }
                            val explain = helpCb
                            if (explain != null) {
                                explain(bellKey(if (best >= 0) spec.bells[best].n else 0))
                                c.consume()
                                continue
                            }
                            if (best >= 0) {
                                // velocity from the touch's pressure where the screen reports it, else full; the place on
                                // the bell: across it the doublet angle (±0.785 rad), up and down the strike height (0…1)
                                val p = c.pressure
                                val g = if (p in 0.05f..0.99f) (0.55f + 0.45f * p) else 1f
                                val rg = spec.bells[best].region
                                val angle = ((x - rg.cx) / rg.rx).coerceIn(-1f, 1f) * 0.785f
                                val height = (0.5f - (y - rg.cy) / (2 * rg.ry)).coerceIn(0f, 1f)
                                engine.strike(best, g, height, angle)
                                // v15: the finger stays on the glass: after 0.35 s it damps the bell (the engine's contact)
                                val tid = nextId[0]++
                                engine.touchDown(tid, best, angle)
                                touches[c.id.value] = Touch(tid, c.uptimeMillis, c.position, c.position, 0f, c.uptimeMillis, FloatArray(0), best)
                                holds.add(Hold(tid, best, c.position, t))
                                strikeAt[best] = t
                                video?.strike(best)
                                Log.i(SampleBank.TAG, "tap bell=${best + 1} at %.0f,%.0f velocity=%.2f height=%.2f angle=%.2f touch-age=%d ms".format(c.position.x, c.position.y, g, height, angle, android.os.SystemClock.uptimeMillis() - c.uptimeMillis))
                                strikeCb(best)
                            } else {
                                val id = nextId[0]++
                                val w = weights(x, y, r)
                                engine.handDown(id, w)
                                touches[c.id.value] = Touch(id, c.uptimeMillis, c.position, c.position, 0f, c.uptimeMillis, w)
                                visuals.add(Visual(id, c.position, t))
                                Log.i(SampleBank.TAG, "touch hand id=$id at %.0f,%.0f (%.2f,%.2f) w=%s".format(c.position.x, c.position.y, x, y, w.joinToString(",") { "%.2f".format(it) }))
                                handCb(id)
                            }
                            c.consume()
                        } else if (tch != null && tch.bell >= 0) {
                            if (c.pressed) { tch.pos = c.position; holds.firstOrNull { it.id == tch.handId }?.pos = c.position }
                            else { touches.remove(c.id.value); engine.touchUp(tch.handId); holds.firstOrNull { it.id == tch.handId }?.upT = t }
                            c.consume()
                        } else if (tch != null) {
                            if (c.pressed) {
                                val dp = c.position - tch.pos
                                tch.moved += dp.getDistance(); tch.pos = c.position
                                visuals.firstOrNull { it.handId == tch.handId }?.pos = c.position
                                if (c.uptimeMillis - tch.sentMs >= 33 && dp.getDistance() > 0f) {
                                    tch.w = weights(x, y, r); engine.handMove(tch.handId, tch.w); tch.sentMs = c.uptimeMillis
                                }
                            } else {
                                touches.remove(c.id.value)
                                engine.handUp(tch.handId)
                                // a quick touch that hardly moved is a TAP: the model's gesture, five times in and out
                                if (c.uptimeMillis - tch.downMs < 300 && tch.moved < 40f) {
                                    val id = nextId[0]++
                                    engine.handTapAt(id, tch.w)
                                    visuals.add(Visual(id, tch.pos, t))
                                }
                            }
                            c.consume()
                        }
                    }
                }
            } } finally {
                // the stage is turned away or help comes on while fingers rest on it: every finger is lifted
                for (tc in touches.values) if (tc.bell >= 0) {
                    engine.touchUp(tc.handId); holds.firstOrNull { it.id == tc.handId }?.upT = t
                } else engine.handUp(tc.handId)
                touches.clear()
            }
        }) {
            val time = t
            val r = rectAt(time)
            val lift = lift(time)
            if (video == null) {
                // the shadow under the floating instrument: wider and darker the lower it hangs
                val k = 0.5f - lift / floatPx * 0.5f
                drawOval(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.55f + 0.2f * k), Color.Transparent),
                    center = Offset(base.center.x, base.top + base.height * 0.74f), radius = base.width * 0.42f),
                    topLeft = Offset(base.center.x - base.width * 0.42f, base.top + base.height * 0.70f),
                    size = Size(base.width * 0.84f, base.height * 0.08f))
                drawImage(photo, dstOffset = IntOffset(r.left.toInt(), r.top.toInt()), dstSize = IntSize(r.width.toInt(), r.height.toInt()))
                // the photograph dissolves into space: no edge, no frame (a radial mask over what is drawn so far)
                val mc = Offset(r.left + r.width * 0.5f, r.top + r.height * 0.42f)
                drawRect(Brush.radialGradient(0f to Color.Black, 0.55f to Color.Black, 1f to Color.Transparent, center = mc, radius = r.width * 0.62f),
                    blendMode = BlendMode.DstIn)
                // where the stage cuts the photo, it fades out there too
                if (cropped) drawRect(Brush.verticalGradient(0f to Color.Transparent, 0.08f to Color.Black, 0.92f to Color.Black, 1f to Color.Transparent),
                    blendMode = BlendMode.DstIn)
            }
            // the hand in each gap: what it is doing now (h), and how much the bells beside it feel it
            val hb = FloatArray(spec.bells.size)
            for (b in hb.indices) hb[b] = engine.hands.getOrElse(b) { 0f }
            spec.bells.forEachIndexed { i, b ->
                val level = engine.levels.getOrElse(i) { 0f } * (1f - 0.45f * hb[i])
                val age = time - strikeAt[i]
                val c = Offset(r.left + b.region.cx * r.width, r.top + b.region.cy * r.height)
                val rad = Size(b.region.rx * r.width, b.region.ry * r.height)
                // while it rings, the light breathes at the bell's own slow beat (its split fundamental)
                val pulse = if (b.beatHz > 0 && age >= 0f) 0.72f + 0.28f * kotlin.math.cos(2 * PI.toFloat() * b.beatHz.toFloat() * age) else 1f
                val glow = level * pulse
                // the visible trembling is the first, loud part of the ring; the glow follows the whole long decay
                val shake = level * level * level
                if (shaders != null) {
                    if (shake > 0.01f && video == null) Shine.tremble(this, shaders[i], photo, r, c, rad, shake, time)
                    // the bell's own light in the glass; its waves are drawn once for all bells, below
                    if (!showWater) Shine.draw(this, shaders[i], c, rad, glow, 0.05f + 0.035f * sin(time * 0.6f + i * 2.1f), time,
                        if (ripples != null) -1f else age)
                } else glowFallback(c, rad, glow, age)
                // the hand's effect on this bell, seen: a soft ring round it that swells and fades with H
                if (hb[i] > 0.01f && !showWater) drawOval(Color(0xFFDDEBFF).copy(alpha = 0.45f * hb[i]),
                    Offset(c.x - rad.width * (1.12f + 0.12f * hb[i]), c.y - rad.height * (1.12f + 0.12f * hb[i])),
                    Size(rad.width * 2 * (1.12f + 0.12f * hb[i]), rad.height * 2 * (1.12f + 0.12f * hb[i])),
                    style = Stroke((1.5f + 2.5f * hb[i]) * density), blendMode = BlendMode.Plus)
            }
            if (Build.VERSION.SDK_INT >= 33) {
                spec.bells.forEachIndexed { i, b ->
                    waterCentre[i] = Offset(r.left + b.region.cx * r.width, r.top + b.region.cy * r.height)
                    waterRadius[i] = 1.15f * maxOf(b.region.rx * r.width, b.region.ry * r.height)
                }
                if (showWater) water?.draw(this, waterCentre, waterRadius, engine.visualInfo, engine.visual, time)
                else ripples?.draw(this, waterCentre, r.width, engine.visualInfo, engine.visual, time)
            }
            // v15: a finger resting on a bell: a soft fingertip glow on the glass as the contact grows; a gentle tick at 2 s
            val hi = holds.iterator()
            while (hi.hasNext()) {
                val hd = hi.next()
                if (hd.upT >= 0f && time - hd.upT > 0.5f) { hi.remove(); continue }
                val cNow = if (hd.upT >= 0f) 0f else Contact.c((time - hd.downT).toDouble()).toFloat()
                if (hd.upT < 0f && !hd.ticked && time - hd.downT >= 2.0f) {
                    hd.ticked = true; view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                }
                val fade = if (hd.upT >= 0f) kotlin.math.max(0f, 1f - (time - hd.upT) / 0.5f) else 1f
                val a = (0.10f + 0.40f * kotlin.math.max(cNow, hd.lastC * fade)) * fade
                if (hd.upT < 0f) hd.lastC = cNow
                if (time - hd.downT > 0.3f) {
                    val rr = r.width * 0.05f * (1f + 0.4f * cNow)
                    drawCircle(Brush.radialGradient(listOf(Color(0xFFF4EEE4).copy(alpha = a), Color.Transparent), hd.pos, rr), rr, hd.pos, blendMode = BlendMode.Screen)
                }
            }
            // the hands (v11): a ghost hand of smoke at each finger, palm towards the nearest bell, condensing in 0.4 s,
            // moving in and out with its h, dispersing in 0.7 s when it ends; its placement eases, never snaps
            val hl = engine.handLevels
            val bowl = spec.bells.map { it.region.rx * 2 * r.width }.average().toFloat()
            val g = ghost
            val vi = visuals.iterator()
            while (vi.hasNext()) {
                val v = vi.next()
                val h = hl[v.handId]
                val alive = h != null || time - v.bornS < 0.5f
                val look = v.look ?: HandLook(v.pos, 0f, 1f).also { it.bornS = time; v.look = it; v.lastT = time }
                if (!alive && look.endS < 0f) look.endS = time
                val presence = min(1f, (time - look.bornS) / 0.4f) * (if (look.endS < 0f) 1f else kotlin.math.max(0f, 1f - (time - look.endS) / 0.7f))
                if (look.endS >= 0f && presence <= 0f) { vi.remove(); if (android.os.Build.VERSION.SDK_INT >= 33) SmokeShader.forget(v.handId); continue }
                // fingers towards the nearest bell
                var target = Offset(r.center.x, r.top + r.height * 0.45f); var best = Float.MAX_VALUE
                for (b in spec.bells) { val c2 = Offset(r.left + b.region.cx * r.width, r.top + b.region.cy * r.height)
                    val d2 = (c2 - v.pos).getDistanceSquared(); if (d2 < best) { best = d2; target = c2 } }
                val ta = handAngle(v.pos, target)
                if (time - look.bornS < 0.02f) look.angle = ta else look.angle = easeAngle(look.angle, ta, 0.10f)
                val sa = sin(look.angle)
                if (sa > 0.3f) look.mirror = -1f else if (sa < -0.3f) look.mirror = 1f        // the thumb stays up
                // in and out with h: towards the bell as h rises
                val dir = Offset(sin(look.angle), -kotlin.math.cos(look.angle))
                val want = v.pos + dir * ((h ?: 0f) - 0.3f) * bowl * 0.18f
                val dt = (time - v.lastT).coerceIn(1f / 120f, 0.1f); v.lastT = time
                val np = look.pos + (want - look.pos) * 0.30f
                var nv = look.vel * 0.7f + ((np - look.pos) / dt) * 0.3f
                val sp = nv.getDistance(); if (sp > 900f) nv = nv * (900f / sp)          // the trail never jumps
                look.vel = nv
                look.pos = np
                if ((time * 2).toInt() != (v.lastLog * 2).toInt()) { v.lastLog = time
                    Log.i(SampleBank.TAG, "ghost id=${v.handId} pos=%.0f,%.0f target=%.0f,%.0f angle=%.0f° mirror=%.0f h=%.2f presence=%.2f".format(
                        look.pos.x, look.pos.y, target.x, target.y, Math.toDegrees(look.angle.toDouble()), look.mirror, h ?: -1f, presence)) }
                if (g != null) {
                    val scale = (0.5f * bowl) / g.widthPx
                    if (android.os.Build.VERSION.SDK_INT >= 33) SmokeShader.draw(this, v.handId, g, look, scale, presence, time)
                    else ghostFallback(g, look, scale, presence, time)
                }
            }
        }
    }
}

private fun bellKey(n: Int) = when (n) { 1 -> HelpKey.BELL_LEFT; 2 -> HelpKey.BELL_TOP; 3 -> HelpKey.BELL_RIGHT; else -> HelpKey.HAND_BETWEEN }

/** a finger on the picture that is a hand (v10) */
private class Touch(val handId: Int, val downMs: Long, val start: Offset, var pos: Offset, var moved: Float, var sentMs: Long, var w: FloatArray, val bell: Int = -1)
/** a finger resting on a bell (v15) */
private class Hold(val id: Int, val bell: Int, var pos: Offset, val downT: Float) { var upT = -1f; var ticked = false; var lastC = 0f }
/** a hand being drawn: where, and since when */
private class Visual(val handId: Int, var pos: Offset, val bornS: Float) {
    var look: HandLook? = null
    var lastT = 0f
    var lastLog = 0f
}

/** below Android 13: a glow in the glass and a ring running outward */
private fun DrawScope.glowFallback(c: Offset, rad: Size, level: Float, age: Float) {
    val rr = maxOf(rad.width, rad.height)
    if (level > 0.01f) drawCircle(Brush.radialGradient(listOf(Color(0xFFDDEEFF).copy(alpha = 0.40f * level), Color.Transparent), c, rr),
        rr, c, blendMode = BlendMode.Plus)
    if (age in 0f..2.4f) {
        val k = age / 2.4f
        drawOval(Color(0xFFE8F4FF).copy(alpha = 0.45f * (1 - k)), Offset(c.x - rad.width * (1 + k * 1.4f), c.y - rad.height * (1 + k * 1.4f)),
            Size(rad.width * 2 * (1 + k * 1.4f), rad.height * 2 * (1 + k * 1.4f)), style = Stroke(2f * density * (1 - k) + 1f), blendMode = BlendMode.Plus)
    }
}

@RequiresApi(33)
private object Shine {
    // light in the glass: slow rippling bands that run out from the centre, a soft body of light, a resonance ring
    // running outward after a strike, and a faint idle glint; premultiplied light, added onto the photo
    private const val SRC = """
        uniform float2 center;
        uniform float2 radius;
        uniform float level;
        uniform float idle;
        uniform float time;
        uniform float age;
        half4 main(float2 p) {
            float2 q = (p - center) / radius;
            float d = length(q);
            float body = smoothstep(1.05, 0.1, d);
            float ripple = 0.5 + 0.5 * sin(d * 14.0 - time * 5.0);
            float x = d - 1.0 - age * 1.1;
            float ring = exp(-(x * x) * 28.0) * exp(-age * 1.4) * step(0.0, age);
            float glint = idle * smoothstep(0.35, 0.0, abs(q.x + q.y * 0.4 - sin(time * 0.31) * 0.9)) * body;
            float a = level * body * (0.10 + 0.22 * ripple) + 0.55 * ring + glint;
            half3 c = mix(half3(0.72, 0.86, 1.0), half3(1.0, 0.95, 0.86), half(ripple));
            return half4(c * half(a), half(a));
        }
    """

    // the bell itself trembles: the photo is sampled a few pixels displaced inside the bell, fading out at its edge
    private const val TREMBLE = """
        uniform shader photo;
        uniform float2 center;
        uniform float2 radius;
        uniform float2 shift;
        half4 main(float2 p) {
            float2 q = (p - center) / radius;
            float m = smoothstep(1.1, 0.55, length(q));
            half4 c = photo.eval(p - shift * m);
            return c * half(m);
        }
    """

    fun make(n: Int): Array<Pair<RuntimeShader, RuntimeShader>> = Array(n) { RuntimeShader(SRC) to RuntimeShader(TREMBLE) }

    private var bitmapShader: android.graphics.BitmapShader? = null
    private var bitmapFor: ImageBitmap? = null
    private val matrix = android.graphics.Matrix()

    fun tremble(s: DrawScope, sh: Pair<RuntimeShader, RuntimeShader>, photo: ImageBitmap, r: Rect, c: Offset, rad: Size, level: Float, time: Float) {
        if (bitmapFor !== photo) {
            bitmapShader = android.graphics.BitmapShader(photo.asAndroidBitmap(), android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP)
            bitmapFor = photo
        }
        val bs = bitmapShader ?: return
        matrix.setScale(r.width / photo.width, r.height / photo.height); matrix.postTranslate(r.left, r.top)
        bs.setLocalMatrix(matrix)
        val t = sh.second
        t.setInputShader("photo", bs)
        val amp = level * 2.6f * s.density
        t.setFloatUniform("center", c.x, c.y)
        t.setFloatUniform("radius", rad.width * 1.1f, rad.height * 1.1f)
        t.setFloatUniform("shift", sin(time * 2 * PI.toFloat() * 23f) * amp, sin(time * 2 * PI.toFloat() * 17f + 1f) * amp * 0.5f)
        s.drawRect(ShaderBrush(t), Offset(c.x - rad.width * 1.2f, c.y - rad.height * 1.2f), Size(rad.width * 2.4f, rad.height * 2.4f))
    }

    fun draw(s: DrawScope, shp: Pair<RuntimeShader, RuntimeShader>, c: Offset, rad: Size, level: Float, idle: Float, time: Float, age: Float) {
        val sh = shp.first
        sh.setFloatUniform("center", c.x, c.y)
        sh.setFloatUniform("radius", rad.width, rad.height)
        sh.setFloatUniform("level", level)
        sh.setFloatUniform("idle", idle)
        sh.setFloatUniform("time", time % 1000f)
        sh.setFloatUniform("age", if (age < 0f || age > 30f) 30f else age)
        // the full ring area only while a ring runs out (3 s after a strike); otherwise just the bell itself
        val ext = if (age in 0f..3f) 3.4f else 1.1f
        s.drawRect(ShaderBrush(sh), Offset(c.x - rad.width * ext, c.y - rad.height * ext), Size(rad.width * 2 * ext, rad.height * 2 * ext),
            blendMode = BlendMode.Plus)
    }
}
