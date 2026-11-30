package com.mantra.player

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope

/** [Cymatics] drawn by the graphics chip: one shader over the bells that ring (Android 13+). Nothing on the audio thread. */
@RequiresApi(33)
class CymaticLight {
    private val shader = RuntimeShader(SRC)
    private val brush = ShaderBrush(shader)
    private val state = FloatArray(Cymatics.SLOTS * 2)
    private val modes = FloatArray(Cymatics.SLOTS * 4)
    private val mags = FloatArray(Cymatics.SLOTS)
    private val strength = FloatArray(Cymatics.BELLS)
    private val centres = FloatArray(Cymatics.BELLS * 2)
    private val radii = FloatArray(Cymatics.BELLS)

    init {
        val w = Cymatics.TABLE; val h = Cymatics.ORDERS
        val px = IntArray(w * h)
        for (n in 0 until h) for (i in 0 until w) {
            val v = ((Cymatics.bessel(n, Cymatics.X_MAX * i / (w - 1)) + 1) * 0.5 * 255 + 0.5).toInt().coerceIn(0, 255)
            px[n * w + i] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        val table = BitmapShader(Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        table.filterMode = BitmapShader.FILTER_MODE_LINEAR
        shader.setInputBuffer("table", table)                 // numbers, not colours
        shader.setFloatUniform("columns", (w - 1) / Cymatics.X_MAX.toFloat())
    }

    /** [centre] and [radius] in pixels per bell; [info] and [engineState] from the engine */
    fun draw(s: DrawScope, centre: Array<Offset>, radius: FloatArray, info: FloatArray, engineState: FloatArray, time: Float) {
        if (info.size < Cymatics.SLOTS * Cymatics.INFO) return
        System.arraycopy(engineState, 0, state, 0, state.size)
        Cymatics.uniforms(info, state, time.toDouble(), modes, mags, strength)
        var left = Float.MAX_VALUE; var top = Float.MAX_VALUE; var right = -Float.MAX_VALUE; var bottom = -Float.MAX_VALUE
        for (b in 0 until minOf(Cymatics.BELLS, centre.size)) {
            centres[2 * b] = centre[b].x; centres[2 * b + 1] = centre[b].y; radii[b] = radius[b]
            if (strength[b] <= 0f) continue
            val far = radius[b] * Cymatics.REACH.toFloat()
            left = minOf(left, centre[b].x - far); right = maxOf(right, centre[b].x + far)
            top = minOf(top, centre[b].y - far); bottom = maxOf(bottom, centre[b].y + far)
        }
        if (right <= left) return                             // nothing rings: nothing is drawn
        shader.setFloatUniform("centre", centres)
        shader.setFloatUniform("radius", radii)
        shader.setFloatUniform("strength", strength)
        shader.setFloatUniform("mode", modes)
        shader.setFloatUniform("size", mags)
        s.drawRect(brush, Offset(left, top), Size(right - left, bottom - top), blendMode = BlendMode.Plus)
    }

    private companion object {
        // light on dark water: fine cool lines where the surface stands still (where Chladni's sand would gather),
        // warm soft light on the crests; the three bells' fields add with their signs, so where they overlap the lines
        // belong to the sum: interference
        const val SRC = """
            uniform shader table;
            uniform float columns;
            uniform float2 centre[3];
            uniform float radius[3];
            uniform float strength[3];
            uniform float4 mode[18];
            uniform float size[18];
            half4 main(float2 p) {
                float f = 0.0; float e = 0.0; float w = 0.0;
                for (int b = 0; b < 3; b++) {
                    float2 d = p - centre[b];
                    float r = length(d) / radius[b];
                    if (r < 2.1) {
                        if (strength[b] > 0.0) {
                            float th = atan(d.y, d.x);
                            // inside the bell in full; outside, the standing wave runs on and thins away
                            float edge = (1.0 - smoothstep(1.1, 2.1, r)) * (r < 1.0 ? 1.0 : 1.0 / sqrt(r));
                            for (int k = 0; k < 6; k++) {
                                float4 m = mode[b * 6 + k];
                                float j = table.eval(float2(m.z * r * columns + 0.5, m.y + 0.5)).r * 2.0 - 1.0;
                                f += edge * m.x * j * cos(m.y * (th - m.w));
                                e += edge * size[b * 6 + k] * abs(j);
                            }
                            w = max(w, edge * strength[b]);
                        }
                    }
                }
                if (w <= 0.0) { return half4(0.0); }
                float q = clamp(f / (e + 0.03), -1.0, 1.0);
                float line = exp(-q * q / 0.004);
                float crest = q * q;
                float body = smoothstep(0.015, 0.16, e);
                float a = w * body * (0.50 * line + 0.42 * crest);
                half3 cool = half3(0.70, 0.84, 1.0);
                half3 warm = half3(1.0, 0.90, 0.72);
                half3 c = mix(cool, warm, half(smoothstep(0.1, 0.8, crest)));
                return half4(c * half(a), half(a));
            }
        """
    }
}
