package com.mantra.crystalbells

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Log
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.mantra.analyzer.Analyzer
import com.mantra.analyzer.Ring
import com.mantra.instrument.crystalbells.CrystalBells
import com.mantra.player.AudioEngine
import com.mantra.player.Gallery
import com.mantra.player.InstrumentSpec
import com.mantra.player.Mixer
import com.mantra.player.ModelCore
import com.mantra.player.Param
import com.mantra.player.Recorder
import com.mantra.player.SampleBank
import com.mantra.player.SpaceBank
import com.mantra.player.Spaces
import com.mantra.player.Take
import com.mantra.player.TakePlayer
import com.mantra.player.WarmUp
import com.mantra.player.Wav
import java.io.File
import kotlin.concurrent.thread

/**
 * The app's one set of parts: the instrument (its data), the engine, the recorder, the take player and the analyzer,
 * which hears only what the app plays. The screens only show and press them.
 */
object Studio {
    lateinit var spec: InstrumentSpec
    lateinit var photo: ImageBitmap
    lateinit var engine: AudioEngine
    lateinit var recorder: Recorder
    val takePlayer = TakePlayer()
    val ring = Ring()
    val analyzer = Analyzer(ring)
    val realSound = mutableStateOf(listOf<Boolean>())
    val tone = mutableStateOf<Int?>(null)
    val recording = mutableStateOf(false)
    val saving = mutableStateOf(false)
    val takes = mutableStateOf(listOf<Take>())
    val playingTake = mutableStateOf<File?>(null)
    private var ready = false
    @Volatile var gallery: Gallery? = null
    /** H is on */
    @Volatile var helping = false

    fun init(c: Context) {
        if (ready) return
        ready = true
        val app = c.applicationContext
        val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
        // v10: the default became 3; a stored 2 from v9 (the old default) moves to 3 once
        if (!prefs.getBoolean("v10", false)) prefs.edit().putBoolean("v10", true).putInt("hand", maxOf(3, prefs.getInt("hand", 3))).apply()

        // v24: the spaces (impulse responses in the player's assets) and the bank that makes them ready off the audio thread
        com.mantra.player.Spaces.init { name -> app.assets.open("player/spaces/$name").use { it.readBytes() } }
        com.mantra.player.SpaceBank.start()
        spec = CrystalBells.spec(app)
        photo = app.assets.open(spec.image).use { BitmapFactory.decodeStream(it) }.asImageBitmap()
        engine = AudioEngine(app, prefs.getInt("audio_buffer", 0)) { prefs.edit().putInt("audio_buffer", it).apply() }
        engine.aux = takePlayer::mixInto
        recorder = Recorder(File(app.filesDir, "takes"), engine)
        analyzer.reset(engine.rate)
        refreshTakes()
        loadSound(app)
        cymatic.value = prefs.getBoolean("cymatic", false)
        gallery = Gallery.load(app, spec.gallery)
        thread(name = "sound") {
            val pairs = spec.gaps.map { it.a to it.b }
            val model = if (spec.engine == "model") runCatching { loadModel(app) }.onFailure { Log.w("CrystalBells", "model: $it") }.getOrNull() else null
            if (model != null) {
                val (json, mallets) = model
                val order = spec.gaps.map { it.key }
                // v19: run the whole sound once into nothing, so the first real strike finds everything ready
                val make = { ModelCore(json, mallets, gapOrder = order).also { applySound(it) } }
                val t0 = android.os.SystemClock.elapsedRealtime()
                WarmUp.run(make, engine.burst)
                Log.i("CrystalBells", "warmed up in ${android.os.SystemClock.elapsedRealtime() - t0} ms")
                engine.install(make)
                engine.handSeconds = ModelCore(json, mallets, gapOrder = order).gestureSeconds
                realSound.value = List(spec.bells.size) { true }
                Log.i("CrystalBells", "sound ready: physical model, " + CONTROLS.indices.joinToString(", ") { "${CONTROLS[it].name} ${CONTROLS[it].labels[sound[it]]}" })
            } else {
                // below the UI: decoding 70 s of Vorbis must never starve the screen
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                val bank = SampleBank(app, engine.rate)
                val samples = bank.load(spec)
                engine.install { Mixer(engine.rate, 12, pairs).also { it.samples = samples; applySound(it) } }
                realSound.value = bank.real.toList()
                Log.i("CrystalBells", "sound ready: sample engine, real=${bank.real}")
            }
        }
    }

    /** model.json and the three mallet bursts beside it (assets), read once */
    private fun loadModel(app: Context): Pair<org.json.JSONObject, List<Pair<FloatArray, FloatArray>>> {
        val json = org.json.JSONObject(app.assets.open(spec.model).bufferedReader().readText())
        val dir = spec.model.substringBeforeLast('/')
        val bells = json.getJSONObject("bells")
        val mallets = (1..bells.length()).map { k ->
            val name = bells.getJSONObject("$k").getString("mallet_file")
            val f = File(app.cacheDir, "mallet_$name")
            app.assets.open("$dir/$name").use { i -> f.outputStream().use { o -> i.copyTo(o) } }
            val info = Wav.info(f) ?: error("mallet $name")
            val n = info.frames.toInt()
            val bytes = f.readBytes().copyOfRange(info.dataOffset.toInt(), (info.dataOffset + info.dataBytes).toInt())
            val l = FloatArray(n); val r = FloatArray(n)
            Wav.decode(info, bytes, n, l, r)
            l to r
        }
        return json to mallets
    }

    /**
     * v15, THE SOUND STRIP on PLAY (Marko: "sound controls ... as buttons on the first page"). Each is a real parameter
     * of the engine (com.mantra.player.Param); each default is the approved sound. A tap steps to the next value.
     */
    class SoundControl(val name: String, val param: Int, val labels: List<String>, val values: DoubleArray, val default: Int, val key: String)
    val CONTROLS = listOf(
        SoundControl("MALLET", Param.MALLET, listOf("off", "soft", "medium", "original"), doubleArrayOf(0.0, 0.3162, 0.5623, 1.0), 1, "mallet"),
        SoundControl("HAND", Param.HAND, listOf("1 measured", "2", "3", "4", "5"), doubleArrayOf(1.0, 2.0, 3.0, 4.0, 5.0), 2, "hand_i"),
        SoundControl("RING", Param.RING, listOf("short", "natural", "long"), doubleArrayOf(0.4, 1.0, 1.6), 1, "ring"),
        SoundControl("TONE", Param.TONE, listOf("dark", "natural", "bright"), doubleArrayOf(-0.3, 0.0, 0.3), 1, "tone"),
        SoundControl("BEAT", Param.BEAT, listOf("calm", "natural", "deep"), doubleArrayOf(0.5, 1.0, 1.5), 1, "beat"),
        // v24: DRY and the measured places (com.mantra.player.Spaces); a tap opens the list, a long press the settings.
        // A new key: "space" (v15–v23) meant dry / room / sanctuary
        SoundControl("SPACE", Param.SPACE, listOf("dry") + Spaces.ALL.map { it.name },
            DoubleArray(Spaces.ALL.size + 1) { it.toDouble() }, 0, "space24"),
    )
    /** v24: the space's own settings (a long press on SPACE), after the six of the strip in [sound] */
    val SPACE_SETTINGS = listOf(
        SoundControl("LEVEL", Param.WET, (1..10).map { "${it * 10} %" }, DoubleArray(10) { (it + 1) / 10.0 }, 4, "space_level"),
        SoundControl("PRE-DELAY", Param.PREDELAY, listOf("0 ms", "10 ms", "20 ms", "40 ms", "80 ms"), doubleArrayOf(0.0, 10.0, 20.0, 40.0, 80.0), 0, "space_predelay"),
        SoundControl("LENGTH", Param.LENGTH, listOf("full", "3/4", "1/2", "1/4"), Spaces.LENGTHS, 0, "space_length"),
        SoundControl("COLOUR", Param.COLOUR, listOf("warm", "natural", "airy"), doubleArrayOf(-1.0, 0.0, 1.0), 1, "space_colour"),
    )
    val ALL = CONTROLS + SPACE_SETTINGS
    const val SPACE_INDEX = 5
    val sound = androidx.compose.runtime.mutableStateListOf(*ALL.map { it.default }.toTypedArray())

    /** v20, WAVES: how the sound is drawn, false = NORMAL rings, true = CYMATIC shapes (remembered; not a sound control) */
    val cymatic = mutableStateOf(false)
    fun setWaves(c: Context, on: Boolean) {
        cymatic.value = on
        c.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putBoolean("cymatic", on).apply()
        Log.i("CrystalBells", "waves = ${if (on) "cymatic" else "normal"}")
    }

    private fun loadSound(app: Context) {
        val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
        ALL.forEachIndexed { i, sc -> sound[i] = prefs.getInt(sc.key, -1).let { if (it in sc.values.indices) it else sc.default } }
        // from v10–v14: "hand" was 1…5, "mallet" the index
        if (!prefs.contains("hand_i") && prefs.contains("hand")) sound[1] = (prefs.getInt("hand", 3) - 1).coerceIn(0, 4)
        // v24: v15–v23's ROOM becomes the Lady Chapel (a small stone room, ~2 s), SANCTUARY York Minster (long, soft)
        if (!prefs.contains("space24") && prefs.contains("space")) {
            val id = when (prefs.getInt("space", 0)) { 1 -> "ladychapel"; 2 -> "minster"; else -> null }
            val v = if (id == null) 0 else Spaces.ALL.indexOfFirst { it.id == id } + 1
            sound[SPACE_INDEX] = v.coerceAtLeast(0)
            prefs.edit().putInt("space24", sound[SPACE_INDEX]).apply()
        }
        // without the native convolver (an unknown phone) the spaces cannot sound: DRY
        if (!Spaces.available) sound[SPACE_INDEX] = 0
        ALL.forEachIndexed { i, sc -> engine.params[sc.param] = sc.values[sound[i]] }
    }

    /** the strip's values into a sound core (the live one at start, and the recorder's offline one) */
    fun applySound(core: com.mantra.player.SoundCore) { ALL.forEachIndexed { i, sc -> core.setParam(sc.param, sc.values[sound[i]]) } }

    fun cycleSound(c: Context, i: Int) = setSound(c, i, (sound[i] + 1) % ALL[i].values.size)

    fun setSound(c: Context, i: Int, v: Int) {
        val sc = ALL[i]
        if (v !in sc.values.indices) return
        sound[i] = v
        c.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putInt(sc.key, v).apply()
        Log.i("CrystalBells", "sound ${sc.name} = ${sc.labels[v]} (${sc.values[v]})")
        if (sc.param == Param.SPACE || sc.param == Param.LENGTH) {
            // v24: the space is made ready first (its FFTs take milliseconds, never the audio thread's), then the engine
            // hears of it; the bank does one after the other, so the engine and the bank always agree
            val space = sound[SPACE_INDEX]
            val length = Spaces.lengthIndex(ALL[lengthIndex].values[sound[lengthIndex]])
            val t0 = android.os.SystemClock.elapsedRealtime()
            SpaceBank.prepare(Spaces.key(space, length)) {
                engine.setParam(sc.param, sc.values[v])
                Log.i("CrystalBells", "space ready in ${android.os.SystemClock.elapsedRealtime() - t0} ms")
            }
        } else engine.setParam(sc.param, sc.values[v])
    }
    private val lengthIndex = ALL.indexOfFirst { it.param == Param.LENGTH }

    /** v25: SPACE held: the space is bypassed only while the finger stays (an event, so a take hears it too) */
    val spaceBypassed = mutableStateOf(false)
    fun setBypass(on: Boolean) {
        if (on && sound[SPACE_INDEX] == 0) return                    // dry: nothing to bypass
        if (spaceBypassed.value == on) return
        spaceBypassed.value = on
        engine.setParam(Param.BYPASS, if (on) 1.0 else 0.0)
        Log.i("CrystalBells", "space bypass ${if (on) "on" else "off"}")
    }

    fun resetSound(c: Context) { CONTROLS.forEachIndexed { i, sc -> if (sound[i] != sc.default) setSound(c, i, sc.default) } }
    fun resetSpace(c: Context) { ALL.forEachIndexed { i, sc -> if (i >= CONTROLS.size && sound[i] != sc.default) setSound(c, i, sc.default) } }

    fun refreshTakes() { takes.value = recorder.list() }

    // ---------------------------------------------------------------- recording
    fun startRecording() { recorder.start(); recording.value = true }

    fun stopRecording(done: (Take?) -> Unit) {
        recording.value = false; saving.value = true
        thread(name = "render") {
            val t = runCatching { recorder.stopAndRender() }.getOrNull()
            saving.value = false
            refreshTakes()
            done(t)
        }
    }

    // ---------------------------------------------------------------- takes
    fun playTake(f: File) {
        takePlayer.onEnd = { playingTake.value = null }
        takePlayer.play(f)
        playingTake.value = takePlayer.playing
    }

    fun stopTake() { takePlayer.stop(); playingTake.value = null }

    /** STOP SOUND: hands on every bell, and a recording that is playing tapers away; both are heard fading */
    fun stopSound() {
        engine.stopAll()
        takePlayer.fadeOut()
        tone.value = null
        Log.i("CrystalBells", "STOP SOUND")
    }

    // ---------------------------------------------------------------- the analyzer
    /** ANALYZE turned up: the ring gets exactly what the engine gives the phone (bells and a playing take) */
    fun listen() {
        synchronized(analyzer) { analyzer.reset(engine.rate) }
        engine.tap = { l, r, n -> ring.write(l, r, n) }
    }

    fun stopListening() {
        engine.tap = null
        setTone(null)
    }

    fun setTone(k: Int?) {
        tone.value = k
        engine.tone(if (k == null) 0.0 else com.mantra.analyzer.frequency(k))
    }
}
