package com.mantra.player

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.sqrt

/** An ellipse in fractions of the image: centre (cx, cy), radii (rx, ry). */
data class Region(val cx: Float, val cy: Float, val rx: Float, val ry: Float)

/**
 * A place on the picture, in fractions of the image: a polygon when the regions file gives one (hit_regions.json),
 * else an ellipse. [region] is always there (the polygon's bounding ellipse), for the light effects.
 */
class Area(val region: Region, val polygon: FloatArray? = null) {
    /** 0 at the centre, 1 at the edge, above 1 outside (the polygon: 0.5 inside, by the distance to its centre) */
    fun distance(x: Float, y: Float): Float {
        val p = polygon
        val dx = (x - region.cx) / region.rx; val dy = (y - region.cy) / region.ry
        val d = sqrt(dx * dx + dy * dy)
        if (p == null) return d
        return if (inside(p, x, y)) minOf(d, 0.99f) else maxOf(d, 1.01f)
    }

    companion object {
        fun inside(p: FloatArray, x: Float, y: Float): Boolean {
            var c = false; var j = p.size / 2 - 1
            for (i in 0 until p.size / 2) {
                val xi = p[2 * i]; val yi = p[2 * i + 1]; val xj = p[2 * j]; val yj = p[2 * j + 1]
                if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) c = !c
                j = i
            }
            return c
        }

        fun ofPolygon(a: JSONArray): Area {
            val p = FloatArray(a.length() * 2)
            for (i in 0 until a.length()) { val q = a.getJSONArray(i); p[2 * i] = q.getDouble(0).toFloat(); p[2 * i + 1] = q.getDouble(1).toFloat() }
            var x0 = 1f; var x1 = 0f; var y0 = 1f; var y1 = 0f
            for (i in 0 until p.size / 2) { x0 = minOf(x0, p[2 * i]); x1 = maxOf(x1, p[2 * i]); y0 = minOf(y0, p[2 * i + 1]); y1 = maxOf(y1, p[2 * i + 1]) }
            return Area(Region((x0 + x1) / 2, (y0 + y1) / 2, (x1 - x0) / 2, (y1 - y0) / 2), p)
        }

        fun of(o: JSONObject): Area = o.optJSONArray("polygon")?.let { ofPolygon(it) }
            ?: Area(Region(o.getDouble("cx").toFloat(), o.getDouble("cy").toFloat(), o.getDouble("rx").toFloat(), o.getDouble("ry").toFloat()))
    }
}

data class BellSpec(
    val n: Int,                 // 1, 2, 3 …: the bell's number, as the sound files use it
    val name: String,
    val sample: String,         // asset path of the sample (bell_N.ogg); also tried as .wav / .flac / .m4a
    val clip: String,           // asset path of the optional strike clip (strike_N.mp4)
    val area: Area,
    val placeholderHz: Double,  // the synthetic tone used while the real sample is missing
    val beatHz: Double,         // the slow beat of the bell's split fundamental: the glow breathes at it while it rings
    val pan: Float,             // −1 left … +1 right (the modal engine)
) {
    val region: Region get() = area.region
}

/**
 * An instrument of the series, entirely data: assets/<id>/instrument.json in the instrument's own module, and the
 * files it names: the picture, the hit regions (in it, or a separate regions file), the samples, the clips, the
 * modes for the modal engine, the gallery. The player reads it; nothing in the player knows which instrument it is.
 */
data class InstrumentSpec(
    val id: String,
    val title: String,
    val subtitle: String,
    val maker: String,
    val image: String,
    val idleClip: String,
    val bells: List<BellSpec>,
    val gaps: List<GapSpec>,
    val engine: String,         // "model" (the physical model) or "sample" (the recordings)
    val model: String,          // asset path of model.json (the mallet WAVs beside it)
    val gallery: String,        // asset path of gallery.json
) {
    companion object {
        fun load(c: Context, path: String): InstrumentSpec {
            val j = JSONObject(c.assets.open(path).bufferedReader().readText())
            // the regions may live in their own file (hit_regions.json: {"bells": [{"n", "polygon"}], "gaps": [...]})
            val rf = j.optString("regions")
            val rj = if (rf.isNotEmpty() && assetExists(c, rf)) JSONObject(c.assets.open(rf).bufferedReader().readText()) else null
            val bells = j.getJSONArray("bells")
            // "samples": the one line that says which file each bell plays (bells in their order); else each bell's "sample"
            val dir = j.optString("soundDir")
            val files = j.optJSONArray("samples")
            fun regionFor(n: Int, own: JSONObject): Area {
                val rb = rj?.optJSONArray("bells")
                if (rb != null) for (k in 0 until rb.length()) { val o = rb.getJSONObject(k); if (o.optInt("n") == n) return Area.of(o) }
                return Area.of(own)
            }
            val bs = (0 until bells.length()).map { i ->
                val b = bells.getJSONObject(i)
                val n = b.getInt("n")
                BellSpec(
                    n = n, name = b.optString("name"),
                    sample = if (files != null && i < files.length()) dir + files.getString(i) else b.getString("sample"),
                    clip = b.optString("clip"),
                    area = regionFor(n, b),
                    placeholderHz = b.optDouble("placeholderHz", 440.0),
                    beatHz = b.optDouble("beatHz", 0.0),
                    pan = b.optDouble("pan", 0.0).toFloat(),
                )
            }
            val ga = rj?.optJSONArray("gaps") ?: j.optJSONArray("gaps") ?: JSONArray()
            val gaps = (0 until ga.length()).map { k ->
                val o = ga.getJSONObject(k); val p = o.getJSONArray("bells")
                GapSpec(bs.indexOfFirst { it.n == p.getInt(0) }, bs.indexOfFirst { it.n == p.getInt(1) }, Area.of(o), o.optString("model"))
            }.filter { it.a >= 0 && it.b >= 0 }
            return InstrumentSpec(
                id = j.getString("id"), title = j.getString("title"), subtitle = j.optString("subtitle"), maker = j.optString("maker"),
                image = rj?.optString("image")?.takeIf { it.isNotEmpty() } ?: j.getString("image"),
                idleClip = j.optJSONObject("clips")?.optString("idle").orEmpty(),
                bells = bs, gaps = gaps,
                engine = j.optString("engine", "sample"), model = j.optString("model"), gallery = j.optString("gallery"),
            )
        }

        fun assetExists(c: Context, path: String): Boolean {
            if (path.isEmpty()) return false
            val dir = path.substringBeforeLast('/', ""); val name = path.substringAfterLast('/')
            return runCatching { c.assets.list(dir)?.contains(name) == true }.getOrDefault(false)
        }
    }
}
