package com.mantra.player

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRouting
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.concurrent.thread

/**
 * THE ENGINE: one AudioTrack in low-latency mode (float, stereo, 48 kHz), filled one burst at a time by a thread at
 * audio priority: the sound core, the recording being played ([aux]), then the master [Limiter] (never above −1 dBFS).
 * A strike is queued from the touch and starts at the next burst. Every burst is also handed to [tap] (the analyzer)
 * and every event to [onEvent] with the exact frame it started on (the recorder).
 *
 * v19, against the crackle at the first strike: the track starts with a buffer of at least [FLOOR] frames already full
 * of silence, the core computes all the time (its work does not jump at the first strike), nothing is written to the
 * log on the audio thread, the buffer grows two bursts at every underrun and is remembered, the sound fades in and out
 * at start and stop, and the track is made anew when the output device changes or the system takes it away.
 */
class AudioEngine(context: Context, private val rememberedBuffer: Int = 0, private val onBuffer: (Int) -> Unit = {}) {
    private val am = context.getSystemService(AudioManager::class.java)
    /** 48 kHz always: the physical model is defined at 48 kHz (model.json), and so is every take */
    val rate: Int = 48000
    /** how long a hand gesture lasts (the model's tap gesture), for the picture */
    @Volatile var handSeconds = 6.25
    val burst: Int = (am.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)?.toIntOrNull() ?: 192).coerceIn(64, 1024)
    /** what sounds: the sample player or the modal model, made by [factory] (the recorder makes its own the same way) */
    @Volatile var core: SoundCore = Mixer(rate)
        private set
    var factory: () -> SoundCore = { Mixer(rate) }
        private set
    private val lock = Any()
    private val queue = ConcurrentLinkedQueue<Event>()
    private val toneQueue = ConcurrentLinkedQueue<Double>()
    private val master = Limiter(rate)
    /** added to the core's sound before the limiter (the recording being played) */
    @Volatile var aux: ((FloatArray, FloatArray, Int) -> Unit)? = null
    @Volatile var tap: ((FloatArray, FloatArray, Int) -> Unit)? = null
    @Volatile var onEvent: ((frame: Long, e: Event) -> Unit)? = null
    @Volatile private var running = false
    @Volatile private var rerouted = false
    private var worker: Thread? = null
    private val lv = FloatArray(16)
    private val hv = FloatArray(16)
    /** each bell's level now (0…1), read by the stage every frame */
    val levels = FloatArray(16)
    /** each gap's hand now (h 0…1) */
    val hands = FloatArray(16)
    /** v20: the drawn modes' state now (the cymatic picture reads it every frame), and what they are */
    val visual = FloatArray(Cymatics.SLOTS * 2)
    private val visualNow = FloatArray(Cymatics.SLOTS * 2)
    @Volatile var visualInfo = FloatArray(0)
        private set
    /** a test hook: the picture and the meters live, the phone is given silence (am start … --ez silent true) */
    @Volatile var silent = false
    @Volatile var frame = 0L
        private set
    /** underruns since the app started (all tracks), the buffer now, the loudest sample out, the busiest burst */
    @Volatile var underruns = 0
        private set
    @Volatile var bufferFrames = 0
        private set
    @Volatile private var peak = 0f
    @Volatile private var load = 0f

    // a test's recording of exactly what goes to the phone
    @Volatile private var capture: FloatArray? = null
    @Volatile private var captured = 0
    private var captureFile: File? = null
    private var captureUnderruns = 0

    /** records the next [seconds] of the engine's output into [file] (a test hook: am start … --ei capture 60) */
    fun capture(seconds: Int, file: File) {
        captureFile = file; captured = 0; captureUnderruns = underruns
        capture = FloatArray(seconds * rate * 2)
    }

    /** puts a new sound core in place (the samples loaded, or the modal model) */
    fun install(make: () -> SoundCore) {
        val fresh = make().also { it.keepWarm(); it.goLive() }
        val info = fresh.visualInfo
        val old = synchronized(lock) { val o = core; factory = make; core = fresh; visualInfo = info; o }
        old.close()
    }

    private fun post(e: Event) {
        queue.add(e)
        if (e.kind != Event.HAND_MOVE) Log.i(TAG, e.describe() + " frame=$frame")     // on the caller's thread
    }

    fun strike(bell: Int, velocity: Float, height: Float = 0.5f, angle: Float = 0f) = post(Event(Event.STRIKE, bell, velocity, height, angle))

    /** the virtual hand at a named gap (the model's LT/TR/LR) */
    fun handTap(gap: Int) = post(Event(Event.HAND, gap, 0f, 0f, 0f))

    /** v10, the hand by position: weights per bell from where the finger is */
    fun handTapAt(id: Int, weights: FloatArray) = post(Event(Event.HAND_TAP, id, 0f, 0f, 0f, weights.copyOf()))
    fun handDown(id: Int, weights: FloatArray) = post(Event(Event.HAND_DOWN, id, 0f, 0f, 0f, weights.copyOf()))
    fun handMove(id: Int, weights: FloatArray) = post(Event(Event.HAND_MOVE, id, 0f, 0f, 0f, weights.copyOf()))
    fun handUp(id: Int) = post(Event(Event.HAND_UP, id, 0f, 0f, 0f))

    /** v15: the SOUND strip's values now (for the recorder's first events) */
    val params = DoubleArray(Param.COUNT) { Double.NaN }
    fun setParam(p: Int, v: Double) { params[p] = v; post(Event(Event.SETTING, p, v.toFloat(), 0f, 0f)) }

    /** v15: a finger resting on a bell (it damps the bell after 0.35 s) */
    fun touchDown(id: Int, bell: Int, angle: Float) = post(Event(Event.TOUCH_DOWN, id, 0f, bell.toFloat(), angle))
    fun touchUp(id: Int) = post(Event(Event.TOUCH_UP, id, 0f, 0f, 0f))

    /** v16: damp everything that sounds (an event like any other, so it is part of a take) */
    fun stopAll() = post(Event(Event.STOP_ALL, 0, 0f, 0f, 0f))

    /** each live hand's h by id (for drawing it), refreshed every burst */
    @Volatile var handLevels: Map<Int, Float> = emptyMap()
        private set

    /** the analyzer's piano tone: a frequency, or 0 for off */
    fun tone(hz: Double) { toneQueue.add(hz) }

    /** the buffer to start with: a whole number of bursts, at least [FLOOR], or what this phone needed before */
    private fun startBuffer(): Int {
        val floor = (maxOf(FLOOR, burst * 4) + burst - 1) / burst * burst
        return maxOf(floor, rememberedBuffer.coerceAtMost(floor * 2), bufferFrames)
    }

    private fun newTrack(): AudioTrack {
        val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT)
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(rate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
            .setBufferSizeInBytes(maxOf(min, CAPACITY * 8))
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        track.bufferSizeInFrames = startBuffer()
        bufferFrames = track.bufferSizeInFrames
        // silence in the buffer before the first sample is asked for
        val zero = FloatArray(burst * 2)
        var filled = 0
        while (filled < bufferFrames) {
            val w = track.write(zero, 0, minOf(zero.size, (bufferFrames - filled) * 2), AudioTrack.WRITE_NON_BLOCKING)
            if (w <= 0) break
            filled += w / 2
        }
        track.play()
        var device: Int? = null
        track.addOnRoutingChangedListener(AudioRouting.OnRoutingChangedListener { r ->
            val now = r.routedDevice?.id ?: return@OnRoutingChangedListener
            val before = device
            device = now
            if (before != null && before != now) { Log.i(TAG, "output changed to device $now: a new track"); rerouted = true }
        }, Handler(Looper.getMainLooper()))
        device = track.routedDevice?.id
        Log.i(TAG, "engine: $rate Hz, burst $burst, buffer $bufferFrames frames, capacity ${track.bufferCapacityInFrames}, " +
            "low latency ${track.performanceMode == AudioTrack.PERFORMANCE_MODE_LOW_LATENCY}")
        return track
    }

    fun start() {
        if (running) return
        running = true
        worker = thread(name = "engine") {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            var track = newTrack()
            var seen = track.underrunCount
            val l = FloatArray(burst); val r = FloatArray(burst); val inter = FloatArray(burst * 2)
            val burstNanos = burst * 1_000_000_000L / rate
            val fadeFrames = rate * FADE_MS / 1000
            var faded = 0                      // frames of fade-in done
            var leaving = 0                    // frames of fade-out done, after stop()
            var sinceCheck = 0
            var sinceHands = 0
            while (running || leaving < fadeFrames) {
                if (rerouted && running) {
                    rerouted = false
                    runCatching { track.stop(); track.release() }
                    track = newTrack(); seen = track.underrunCount; faded = 0
                }
                val t0 = System.nanoTime()
                synchronized(lock) {
                    val c = core
                    while (true) {
                        val e = queue.poll() ?: break
                        e.applyTo(c)
                        onEvent?.invoke(c.frame, e)
                    }
                    while (true) { val h = toneQueue.poll() ?: break; if (h > 0) c.toneOn(h) else c.toneOff() }
                    c.render(l, r, burst)
                    c.levels(lv); c.hands(hv)
                    sinceHands += burst
                    if (sinceHands >= rate / 100) {
                        sinceHands = 0
                        val hl = c.handLevels(); if (hl.isNotEmpty() || handLevels.isNotEmpty()) handLevels = hl
                        c.visual(visualNow)
                    }
                    frame = c.frame
                }
                System.arraycopy(lv, 0, levels, 0, levels.size)
                System.arraycopy(hv, 0, hands, 0, hands.size)
                System.arraycopy(visualNow, 0, visual, 0, visual.size)
                aux?.invoke(l, r, burst)
                master.process(l, r, burst)
                if (faded < fadeFrames) for (i in 0 until burst) {
                    val g = minOf(1f, faded.toFloat() / fadeFrames); l[i] *= g; r[i] *= g; faded++
                }
                if (!running) for (i in 0 until burst) {
                    val g = maxOf(0f, 1f - leaving.toFloat() / fadeFrames); l[i] *= g; r[i] *= g; leaving++
                }
                var p = peak
                for (i in 0 until burst) {
                    inter[2 * i] = l[i]; inter[2 * i + 1] = r[i]
                    p = maxOf(p, kotlin.math.abs(l[i]), kotlin.math.abs(r[i]))
                }
                peak = p
                capture?.let { cap ->
                    val at = captured
                    val m = minOf(inter.size, cap.size - at)
                    if (m > 0) { System.arraycopy(inter, 0, cap, at, m); captured = at + m }
                }
                tap?.invoke(l, r, burst)
                if (silent) inter.fill(0f)
                val busy = (System.nanoTime() - t0).toFloat() / burstNanos
                if (busy > load) load = busy
                val written = track.write(inter, 0, burst * 2, AudioTrack.WRITE_BLOCKING)
                if (written < 0) {                              // the system took the track away
                    Log.w(TAG, "write failed ($written): a new track")
                    if (!running) break
                    runCatching { track.release() }
                    Thread.sleep(50)
                    track = newTrack(); seen = track.underrunCount; faded = 0
                    continue
                }
                sinceCheck += burst
                if (sinceCheck >= rate / 10) {
                    sinceCheck = 0
                    val u = track.underrunCount
                    if (u > seen) {
                        underruns += u - seen; seen = u
                        track.bufferSizeInFrames = minOf(track.bufferCapacityInFrames, track.bufferSizeInFrames + burst * 2)
                        bufferFrames = track.bufferSizeInFrames
                    }
                }
            }
            runCatching { track.stop(); track.release() }
        }
        // the counters are told by another thread: nothing is logged or saved on the audio thread
        thread(name = "engine-report") {
            var saidUnder = -1; var saidBuffer = 0; var quiet = 0
            while (running) {
                Thread.sleep(500)
                capture?.let { cap -> if (captured >= cap.size) { capture = null; writeCapture(cap) } }
                val p = peak; val b = bufferFrames; val u = underruns
                quiet++
                if (u != saidUnder || b != saidBuffer || (p > 1e-4f && quiet >= 4)) {
                    Log.i(TAG, "audio: peak %.2f dBFS, limiter %.1f dB, load %.0f%%, underruns %d, buffer %d, spaces made late %d".format(
                        20 * kotlin.math.log10(maxOf(p, 1e-6f)), 20 * kotlin.math.log10(master.minGain), load * 100, u, b, SpaceBank.misses))
                    if (b != saidBuffer && b > 0) onBuffer(b)
                    saidUnder = u; saidBuffer = b; quiet = 0
                    peak = 0f; load = 0f; master.resetStats()
                }
            }
        }
    }

    private fun writeCapture(cap: FloatArray) {
        val f = captureFile ?: return
        val n = 4096; val l = FloatArray(n); val r = FloatArray(n)
        Wav.Writer(f, rate).use { w ->
            var i = 0
            while (i < cap.size / 2) {
                val m = minOf(n, cap.size / 2 - i)
                for (k in 0 until m) { l[k] = cap[2 * (i + k)]; r[k] = cap[2 * (i + k) + 1] }
                w.write(l, r, m); i += m
            }
        }
        Log.i(TAG, "capture written: ${f.path}, underruns during it ${underruns - captureUnderruns}")
    }

    fun stop() {
        running = false
        worker?.join(1000); worker = null
    }

    companion object {
        const val TAG = "CrystalBells"
        /** the smallest buffer the engine starts with: 1152 frames = 24 ms */
        const val FLOOR = 1152
        const val CAPACITY = 8192
        const val FADE_MS = 20
    }
}

/**
 * What the player does to the sound: a strike, a named-gap hand, or a hand by position (tap, down, move, up, with its
 * per-bell weights). Kept with its frame by the recorder, which replays them into the offline render.
 */
class Event(val kind: Int, val index: Int, val gain: Float, val height: Float, val angle: Float, val weights: FloatArray? = null) {
    fun applyTo(c: SoundCore) {
        when (kind) {
            STRIKE -> c.strike(index, gain, height, angle)
            HAND -> c.handTap(index)
            HAND_TAP -> c.handTapAt(index, weights!!)
            HAND_DOWN -> c.handDown(index, weights!!)
            HAND_MOVE -> c.handMove(index, weights!!)
            HAND_UP -> c.handUp(index)
            TOUCH_DOWN -> c.touchDown(index, height.toInt(), angle)
            TOUCH_UP -> c.touchUp(index)
            SETTING -> c.setParam(index, gain.toDouble())
            STOP_ALL -> c.stopAll()
        }
    }
    fun describe(): String = when (kind) {
        STRIKE -> "strike bell=${index + 1} gain=%.2f".format(gain)
        HAND -> "hand gap=${index + 1}"
        HAND_TAP -> "hand tap id=$index w=${weights!!.joinToString(",") { "%.2f".format(it) }}"
        HAND_DOWN -> "hand down id=$index w=${weights!!.joinToString(",") { "%.2f".format(it) }}"
        HAND_MOVE -> "hand move id=$index"
        TOUCH_DOWN -> "touch bell=${height.toInt() + 1} id=$index angle=%.2f".format(angle)
        TOUCH_UP -> "touch up id=$index"
        STOP_ALL -> "stop sound"
        SETTING -> "set ${Param.NAMES.getOrElse(index) { "?" }} = %.4f".format(gain)
        else -> "hand up id=$index"
    }
    companion object { const val STRIKE = 0; const val HAND = 1; const val HAND_TAP = 2; const val HAND_DOWN = 3; const val HAND_MOVE = 4; const val HAND_UP = 5; const val TOUCH_DOWN = 6; const val TOUCH_UP = 7; const val SETTING = 8; const val STOP_ALL = 9 }
}
