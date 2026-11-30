package com.mantra.player

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.PI

/** [Interference] drawn by the graphics chip: the three bells' waves summed at every point (Android 13+). */
@RequiresApi(33)
class InterferenceLight {
    private val shader = RuntimeShader(SRC)
    private val brush = ShaderBrush(shader)
    private val history = Interference.History()
    private val state = FloatArray(Cymatics.SLOTS * 2)
    private val size = FloatArray(Interference.BELLS)
    private val pitch = DoubleArray(Interference.BELLS)
    private val centres = FloatArray(Interference.BELLS * 2)
    private val lambda = FloatArray(Interference.BELLS)
    private val turn = FloatArray(Interference.BELLS)
    // the remembered sizes as a picture: a column per delay, a row per bell
    private val pixels = IntArray(Interference.STEPS * Interference.BELLS)
    private val memory = Bitmap.createBitmap(Interference.STEPS, Interference.BELLS, Bitmap.Config.ARGB_8888)
    private var heardUntil = -1.0

    /** [centre] in pixels per bell, [width] the picture's width in pixels */
    fun draw(s: DrawScope, centre: Array<Offset>, width: Float, info: FloatArray, engineState: FloatArray, time: Float) {
        if (info.size < Cymatics.SLOTS * Cymatics.INFO || centre.size < Interference.BELLS) return
        System.arraycopy(engineState, 0, state, 0, state.size)
        Interference.sources(info, state, size, pitch)
        val t = time.toDouble()
        history.push(t, size)
        var any = false
        for (b in 0 until Interference.BELLS) for (i in 0 until Interference.STEPS) {
            val v = history.at(b, i * Interference.STEP, t, size[b])
            if (v > 0.004f) any = true
            val q = (v / SCALE * 255 + 0.5f).toInt().coerceIn(0, 255)
            pixels[b * Interference.STEPS + i] = (0xFF shl 24) or (q shl 16) or (q shl 8) or q
        }
        if (any) heardUntil = t
        if (t - heardUntil > 0.5 || heardUntil < 0) return      // still water: nothing is drawn
        memory.setPixels(pixels, 0, Interference.STEPS, 0, 0, Interference.STEPS, Interference.BELLS)
        val table = BitmapShader(memory, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        table.filterMode = BitmapShader.FILTER_MODE_LINEAR
        for (b in 0 until Interference.BELLS) {
            centres[2 * b] = centre[b].x; centres[2 * b + 1] = centre[b].y
            lambda[b] = (Interference.wavelength(pitch[b]) * width).toFloat()
            val turns = pitch[b] / Interference.SLOW * t
            turn[b] = (2 * PI * (turns - kotlin.math.floor(turns))).toFloat()
        }
        shader.setInputBuffer("memory", table)
        shader.setFloatUniform("centre", centres)
        shader.setFloatUniform("lambda", lambda)
        shader.setFloatUniform("turn", turn)
        shader.setFloatUniform("speed", (Interference.SPEED * width).toFloat())
        shader.setFloatUniform("near", (Interference.R0 * width).toFloat())
        shader.setFloatUniform("area", s.size.width, s.size.height)
        s.drawRect(brush, blendMode = BlendMode.Plus)
    }

    private companion object {
        const val SCALE = 1.25f
        const val SRC = """
            uniform shader memory;
            uniform float2 centre[3];
            uniform float lambda[3];
            uniform float turn[3];
            uniform float speed;
            uniform float near;
            uniform float2 area;
            half4 main(float2 p) {
                float u = 0.0;
                for (int b = 0; b < 3; b++) {
                    float r = length(p - centre[b]);
                    float back = r / speed / 0.125;
                    if (back < 62.0) {
                        float a = memory.eval(float2(back + 0.5, float(b) + 0.5)).r * 1.25;
                        a *= 1.0 - smoothstep(42.0, 62.0, back);
                        u += a * cos(6.2831853 * r / lambda[b] - turn[b]) / sqrt(1.0 + r / near);
                    }
                }
                float crest = clamp(u * 0.85, 0.0, 1.0);
                float trough = clamp(-u * 0.85, 0.0, 1.0);
                float edge = smoothstep(0.0, 0.10 * area.x, min(p.x, area.x - p.x)) * smoothstep(0.0, 0.08 * area.y, min(p.y, area.y - p.y));
                half3 warm = half3(1.0, 0.92, 0.78);
                half3 cool = half3(0.62, 0.78, 1.0);
                half3 c = warm * half(pow(crest, 1.7) * 0.52) + cool * half(pow(trough, 2.0) * 0.14);
                c *= half(edge);
                return half4(c, max(c.r, max(c.g, c.b)));
            }
        """
    }
}
