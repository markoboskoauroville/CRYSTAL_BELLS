package com.mantra.player

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A recorded take: a WAV in the app's takes folder; its name is the file name. */
class Take(val file: File, val seconds: Double) {
    val name: String get() = file.nameWithoutExtension
}

/**
 * THE RECORDER: the performance, not the room. While recording, every strike and every hand is kept with the frame it started on;
 * STOP renders them offline through a fresh sound core of the same kind ([AudioEngine.factory]) and the same block size, so the
 * WAV is sample-for-sample the sound that was played, with its ring-out (to −90 dBFS, at most 60 s, faded if cut).
 */
class Recorder(private val dir: File, private val engine: AudioEngine) {
    private class Hit(val frame: Long, val e: Event)
    private val hits = ArrayList<Hit>(20000)
    @Volatile var recording = false
        private set
    private var startFrame = 0L
    var startedAt = 0L
        private set

    init { dir.mkdirs() }

    fun start() {
        synchronized(hits) { hits.clear() }
        startFrame = engine.frame
        startedAt = System.currentTimeMillis()
        // v15: the SOUND strip as it is now, as the take's first events, so the offline render starts the same
        synchronized(hits) { for (p in 0 until Param.COUNT) { val v = engine.params[p]; if (!v.isNaN()) hits.add(Hit(startFrame, Event(Event.SETTING, p, v.toFloat(), 0f, 0f))) } }
        engine.onEvent = { f, e -> synchronized(hits) { hits.add(Hit(f, e)) } }
        recording = true
    }

    /** Stops and renders the take; null when nothing was struck. Call off the main thread. */
    fun stopAndRender(): Take? {
        recording = false
        engine.onEvent = null
        val endFrame = engine.frame
        val list = synchronized(hits) { hits.toList() }
        if (list.isEmpty()) return null
        val m = engine.factory()
        // the same master limiter as the live sound, so a take is what was heard and never above −1 dBFS
        val bus = Limiter(engine.rate)
        val bs = engine.burst
        // the live mixer starts strikes at block boundaries counted from its own frame 0; the offline one counts from
        // the recording's first block, so the first block is aligned to the same grid
        val origin = startFrame - (startFrame % bs)
        val stamp = SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.US).format(Date())
        val file = uniqueFile("Take $stamp")
        val l = FloatArray(bs); val r = FloatArray(bs)
        var k = 0
        try {
        // the ring-out after the last strike (or after STOP, whichever is later) is kept until it is below −90 dBFS, at
        // most [TAIL] seconds; the last [FADE] seconds of a tail that is cut are faded, so a take never ends in a click
        val tailFrom = maxOf(endFrame, list.last().frame)
        val tailMax = (TAIL * engine.rate).toLong(); val fade = (FADE * engine.rate).toLong()
        Wav.Writer(file, engine.rate).use { w ->
            while (true) {
                val at = origin + m.frame
                while (k < list.size && list[k].frame <= at) { list[k].e.applyTo(m); k++ }
                m.render(l, r, bs)
                bus.process(l, r, bs)
                val into = at - tailFrom
                if (into > tailMax - fade) {
                    for (i in 0 until bs) {
                        val g = ((tailMax - (into + i)).toFloat() / fade).coerceIn(0f, 1f)
                        l[i] *= g; r[i] *= g
                    }
                }
                w.write(l, r, bs)
                if (k >= list.size && into >= 0) {
                    var peak = 0f
                    for (i in 0 until bs) peak = maxOf(peak, kotlin.math.abs(l[i]), kotlin.math.abs(r[i]))
                    if ((m.active == 0 && !m.spaceSounding) || peak < 3e-5f || into >= tailMax) break
                }
            }
        }
        } finally { m.close() }
        return Take(file, (Wav.info(file)?.seconds) ?: 0.0)
    }

    fun list(): List<Take> = (dir.listFiles { f -> f.extension.equals("wav", true) } ?: emptyArray())
        .sortedByDescending { it.lastModified() }
        .map { Take(it, Wav.info(it)?.seconds ?: 0.0) }

    fun rename(t: Take, name: String): Boolean {
        val clean = name.trim().replace(Regex("[/\\\\:*?\"<>|]"), " ").take(80)
        if (clean.isEmpty()) return false
        val to = File(dir, "$clean.wav")
        return !to.exists() && t.file.renameTo(to)
    }

    fun delete(t: Take) = t.file.delete()

    companion object { const val TAIL = 60.0; const val FADE = 4.0 }

    private fun uniqueFile(base: String): File {
        var f = File(dir, "$base.wav"); var i = 2
        while (f.exists()) { f = File(dir, "$base $i.wav"); i++ }
        return f
    }
}
