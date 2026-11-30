package com.mantra.player

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.RuntimeShader
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * THE GHOST HAND (v11, Marko: "more like a ghost hand ... like the hand is like smoke"). The silhouette is a texture
 * (assets/player/hand.png, made by tools/make_hand.py from anatomical proportions: R = alpha, G = density, B = depth
 * inside): a relaxed open right hand, palm towards the bells, the wrist fading out. The look is smoke: an AGSL shader
 * warps the texture with drifting fbm noise, so the edges curl and wisp away, the palm and finger cores stay dense,
 * thin trails leave the fingertips; it condenses in 0.4 s at the touch and disperses on release; it trails a little
 * behind its motion. Screen-blended: it glows faintly and the glass stays visible through it. Below Android 13: the
 * same texture, softly breathing alpha.
 */
class GhostHand(c: Context) {
    val texture: ImageBitmap = c.assets.open("player/hand.png").use { BitmapFactory.decodeStream(it) }.asImageBitmap()
    /** the point of the texture that sits under the finger: the middle of the palm */
    val anchor = Offset(237f, 290f)
    /** the hand's width in the texture (thumb to little finger), px */
    val widthPx = 280f
    /** below Android 13: white with the texture's alpha */
    val fallback: ImageBitmap by lazy {
        val src = c.assets.open("player/hand.png").use { BitmapFactory.decodeStream(it) }
        val out = android.graphics.Bitmap.createBitmap(src.width, src.height, android.graphics.Bitmap.Config.ARGB_8888)
        val px = IntArray(src.width * src.height); src.getPixels(px, 0, src.width, 0, 0, src.width, src.height)
        for (i in px.indices) { val a = (px[i] shr 16) and 0xFF; val g = (px[i] shr 8) and 0xFF
            val v = (180 + g * 75 / 255).coerceAtMost(255); px[i] = (a shl 24) or (v shl 16) or (v shl 8) or v }
        out.setPixels(px, 0, src.width, 0, 0, src.width, src.height); out.asImageBitmap()
    }
}

/** one hand being drawn; its placement eases, never snaps */
internal class HandLook(var pos: Offset, var angle: Float, var mirror: Float) {
    var vel = Offset.Zero
    var bornS = 0f; var endS = -1f
}

@RequiresApi(33)
internal object SmokeShader {
    private const val SRC = """
        uniform shader hand;
        uniform float2 center;     // the finger, screen px
        uniform float2 axis;       // cos, sin of the hand's turn
        uniform float scale;       // screen px per texture px
        uniform float mirror;      // 1 right hand, -1 left hand
        uniform float2 anchor;     // the palm in the texture
        uniform float2 vel;        // the hand's motion, texture px per second, in the hand's frame
        uniform float time;
        uniform float presence;    // 0 → 1 condensing, 1 → 0 dispersing
        uniform float3 tint;

        float hash(float2 p) { return fract(sin(dot(p, float2(127.1, 311.7))) * 43758.5453); }
        float vnoise(float2 p) {
            float2 i = floor(p); float2 f = fract(p); f = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
            return mix(mix(hash(i), hash(i + float2(1, 0)), f.x), mix(hash(i + float2(0, 1)), hash(i + float2(1, 1)), f.x), f.y);
        }
        float fbm(float2 p) { float a = 0.5; float s = 0.0;
            for (int k = 0; k < 4; k++) { s += a * vnoise(p); p = float2(p.x * 1.6 - p.y * 1.2, p.x * 1.2 + p.y * 1.6) + float2(17.1, 9.2); a *= 0.5; } return s; }

        half4 main(float2 p) {
            float2 d = (p - center) / scale;
            float2 local = float2(d.x * axis.x + d.y * axis.y, -d.x * axis.y + d.y * axis.x);
            local.x *= mirror;
            float2 uv = local + anchor;
            // drifting smoke: a domain warp that slowly rolls upwards (towards the fingertips) and grows as it disperses
            float2 q = uv * 0.011;
            float2 w = float2(fbm(q + float2(0.0, time * 0.10)), fbm(q + float2(5.2, 1.3 - time * 0.08))) - 0.5;
            float spread = 34.0 + 80.0 * (1.0 - presence);
            float2 uv2 = uv + w * spread + float2(0.0, -time * 6.0 * (1.0 - presence));
            // the trail behind the motion: three samples back along the movement
            float a = 0.0; float dens = 0.0; float core = 0.0;
            for (int k = 0; k < 3; k++) {
                float lag = float(k) * 0.045;
                float2 b = uv2 + vel * lag;
                // a soft edge: the silhouette sampled five times around the point
                half4 t = hand.eval(b) * 0.4 + (hand.eval(b + float2(6, 6)) + hand.eval(b + float2(-6, 6))
                          + hand.eval(b + float2(6, -6)) + hand.eval(b + float2(-6, -6))) * 0.15;
                float wgt = k == 0 ? 1.0 : (k == 1 ? 0.45 : 0.22);
                a += float(t.r) * wgt; dens += float(t.g) * wgt; core += float(t.b) * wgt;
            }
            a /= 1.67; dens /= 1.67; core /= 1.67;
            // smoke structure: billowing density, holes and curls towards the edges; the cores stay readable
            float n1 = fbm(uv * 0.030 + float2(time * 0.05, -time * 0.18));
            float n2 = fbm(uv * 0.032 + float2(-time * 0.09, -time * 0.22) + w * 1.5);
            float smoke = smoothstep(0.25, 0.85, n1 * 1.05 + core * 0.70) * (0.55 + 0.45 * n2);
            // thin trails rising off the fingertips and the hand's edges
            float wisp = pow(fbm(float2(uv.x * 0.035 + w.x * 2.0, uv.y * 0.008 + time * 0.25)), 2.0) * (1.0 - core) * smoothstep(0.0, 0.35, a);
            float v = (dens * smoke * 0.62 + wisp * 0.45) * a * presence;
            float3 c = mix(float3(0.80, 0.86, 0.95), tint, 0.30) * v;
            return half4(half3(c), half(v));
        }
    """

    private val shaders = HashMap<Int, RuntimeShader>()
    private var bitmapShader: android.graphics.BitmapShader? = null
    private var forTex: ImageBitmap? = null

    fun draw(s: DrawScope, id: Int, g: GhostHand, look: HandLook, scale: Float, presence: Float, time: Float) {
        if (forTex !== g.texture) {
            bitmapShader = android.graphics.BitmapShader(g.texture.asAndroidBitmap(), android.graphics.Shader.TileMode.DECAL,
                android.graphics.Shader.TileMode.DECAL)
            forTex = g.texture
        }
        val sh = shaders.getOrPut(id) { RuntimeShader(SRC) }
        sh.setInputShader("hand", bitmapShader!!)
        sh.setFloatUniform("center", look.pos.x, look.pos.y)
        sh.setFloatUniform("axis", cos(look.angle), sin(look.angle))
        sh.setFloatUniform("scale", scale)
        sh.setFloatUniform("mirror", look.mirror)
        sh.setFloatUniform("anchor", g.anchor.x, g.anchor.y)
        // the motion in the hand's own frame, texture px per second (the smoke trails behind it)
        val vx = look.vel.x / scale; val vy = look.vel.y / scale
        val lx = (vx * cos(look.angle) + vy * sin(look.angle)) * look.mirror; val ly = -vx * sin(look.angle) + vy * cos(look.angle)
        sh.setFloatUniform("vel", lx, ly)
        sh.setFloatUniform("time", time % 1000f)
        sh.setFloatUniform("presence", presence)
        sh.setFloatUniform("tint", 0.80f, 0.86f, 1.0f)
        val half = 380f * scale
        s.drawRect(ShaderBrush(sh), Offset(look.pos.x - half, look.pos.y - half), Size(half * 2, half * 2), blendMode = BlendMode.Screen)
    }

    fun forget(id: Int) { shaders.remove(id) }
}

/** below Android 13: the same silhouette, white, breathing softly, still clearly a hand */
internal fun DrawScope.ghostFallback(g: GhostHand, look: HandLook, k: Float, presence: Float, time: Float) {
    val tex = g.fallback
    val deg = Math.toDegrees(look.angle.toDouble()).toFloat()
    rotate(deg, look.pos) {
        scale(look.mirror, 1f, look.pos) {
            drawImage(tex, IntOffset.Zero, IntSize(tex.width, tex.height),
                IntOffset((look.pos.x - g.anchor.x * k).toInt(), (look.pos.y - g.anchor.y * k).toInt()),
                IntSize((tex.width * k).toInt(), (tex.height * k).toInt()),
                alpha = (0.32f + 0.06f * sin(time * 2f)) * presence, blendMode = BlendMode.Screen)
        }
    }
}

/** the hand's turn: fingers towards [target], coming from the finger's side; returns radians (0 = fingers up) */
internal fun handAngle(from: Offset, target: Offset): Float {
    val dx = target.x - from.x; val dy = target.y - from.y
    if (sqrt(dx * dx + dy * dy) < 1f) return 0f
    return atan2(dx, -dy)          // 0 when the target is straight above
}

internal fun easeAngle(cur: Float, target: Float, k: Float): Float {
    var d = target - cur
    while (d > PI) d -= (2 * PI).toFloat(); while (d < -PI) d += (2 * PI).toFloat()
    return cur + d * k
}
