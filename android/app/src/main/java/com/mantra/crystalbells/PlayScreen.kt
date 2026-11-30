package com.mantra.crystalbells

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mantra.player.GalleryViewer
import com.mantra.player.InstrumentStage
import com.mantra.player.VideoStage
import com.mantra.theme.HelpKey
import com.mantra.theme.Space
import com.mantra.theme.control
import com.mantra.theme.holdControl

/**
 * PLAY, the home. From top to bottom, nothing lying over anything: the name and RECORD; the instrument; STOP SOUND;
 * the six sound controls, on as many lines as they need.
 */
@Composable
fun PlayScreen(launchGallery: Boolean = false) {
    val c = LocalContext.current
    val video = remember { VideoStage.create(c, Studio.spec) }
    DisposableEffect(video) { onDispose { video?.release() } }
    val real by Studio.realSound
    // the two first-run lines: shown until the first strike and the first hand, then gone (H explains everything)
    val prefs = remember { c.getSharedPreferences("help", android.content.Context.MODE_PRIVATE) }
    var struck by remember { mutableStateOf(prefs.getBoolean("struck", false)) }
    var handed by remember { mutableStateOf(prefs.getBoolean("handed", false)) }
    var gallery by remember { mutableStateOf(false) }
    // v24: SPACE's sheets: 1 the places (tap on SPACE), 2 the settings (SETTINGS in the places' sheet, v25)
    var sheet by remember { mutableStateOf(0) }
    val strikeHelp by animateFloatAsState(if (struck) 0f else 1f, tween(1200), label = "h1")
    val handHelp by animateFloatAsState(if (handed) 0f else 1f, tween(1200), label = "h2")
    LaunchedEffect(Unit) { if (launchGallery) gallery = true }
    Box(Modifier.fillMaxSize()) {
        Capped {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        BasicText(Studio.spec.title, style = mono(18, SAND, true))
                        BasicText("${Studio.spec.subtitle} · ${Studio.spec.maker}", style = mono(11, GREY))
                        // one tap to the instrument's own pictures
                        if (Studio.gallery != null) Word("INSTRUMENT ›", HelpKey.INSTRUMENT, color = GOLD, size = 12) { gallery = true }
                    }
                    RecordKey()
                }
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                    // on a short stage the two first-run lines would lie on the bells: there H alone explains
                    val room = maxHeight >= 360.dp
                    InstrumentStage(Studio.spec, Studio.photo, Studio.engine, Modifier.fillMaxSize(), video,
                        onStrike = { if (!struck) { struck = true; prefs.edit().putBoolean("struck", true).apply() } },
                        onHand = { if (!handed) { handed = true; prefs.edit().putBoolean("handed", true).apply() } },
                        cymatic = Studio.cymatic.value)
                    Column(Modifier.align(Alignment.BottomCenter), horizontalAlignment = Alignment.CenterHorizontally) {
                        val centred = mono(11, SAND).copy(textAlign = TextAlign.Center)
                        if (room && strikeHelp > 0f) BasicText("Tap a bell to play it.", Modifier.alpha(strikeHelp), style = centred)
                        if (room && handHelp > 0f) BasicText("Touch between the bells to move your hand.", Modifier.alpha(handHelp), style = centred)
                        if (real.isNotEmpty() && real.any { !it })
                            BasicText("placeholder tones: the bells' recordings could not be read", style = mono(10, GREY))
                    }
                }
                StopSoundKey(Modifier.padding(bottom = 2.dp))
                // v15, THE SOUND controls: a tap steps a control to its next value
                SoundControls(Modifier.fillMaxWidth().padding(bottom = 2.dp), onSpaces = { sheet = 1 })
            }
        }
        Studio.gallery?.let { g -> if (gallery) GalleryViewer(g, 0) { gallery = false } }
        when (sheet) {
            1 -> SpacePicker(onSettings = { sheet = 2 }) { sheet = 0 }
            2 -> SpaceSettings { sheet = 0 }
        }
    }
}

private val SOUND_KEYS = listOf(HelpKey.MALLET, HelpKey.HAND, HelpKey.RING, HelpKey.TONE, HelpKey.BEAT, HelpKey.SPACE)

/**
 * v17: every control wholly on the screen: as many to a line as the longest word allows (measured, so large letters
 * and narrow phones take more lines), sharing each line's width.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SoundControls(modifier: Modifier = Modifier, onSpaces: () -> Unit) {
    val c = LocalContext.current
    val shape = RoundedCornerShape(10.dp)
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val d = LocalDensity.current
        val widest = (Studio.CONTROLS.flatMap { sc -> sc.labels.flatMap { it.split(' ') } + sc.name } + "cymatic")
            .maxOf { measurer.measure(it, mono(12, SAND)).size.width }
        val gap = with(d) { 6.dp.toPx() }
        val perLine = ((constraints.maxWidth + gap) / (widest + with(d) { 18.dp.toPx() } + gap)).toInt().coerceIn(1, 4)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
            maxItemsInEachRow = perLine) {
            Studio.CONTROLS.forEachIndexed { i, sc ->
                val v = Studio.sound[i]
                val natural = v == sc.default
                // v24: SPACE: a tap opens the places; v25: held, the space is bypassed until the finger lifts (a white
                // outline says so); the others step on a tap
                val space = i == Studio.SPACE_INDEX
                val held = space && Studio.spaceBypassed.value
                val act = if (space) Modifier.holdControl(SOUND_KEYS[i], onHold = { Studio.setBypass(true) }, onRelease = { Studio.setBypass(false) }, onClick = onSpaces)
                          else Modifier.control(SOUND_KEYS[i]) { Studio.cycleSound(c, i) }
                Column(Modifier.weight(1f).heightIn(min = 48.dp).clip(shape)
                    .border(if (held) 2.dp else 1.dp, if (held) androidx.compose.ui.graphics.Color.White else Space.GLASS_EDGE, shape)
                    .then(act).padding(horizontal = 8.dp, vertical = 5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    BasicText(sc.name, style = mono(10, GREY, true), softWrap = false)
                    BasicText(if (held) "bypassed" else sc.labels[v], style = mono(12, if (held) GREY else if (natural) SAND else AMBER).copy(textAlign = TextAlign.Center))
                }
            }
            // v20: WAVES, how the sound is drawn
            val water = Studio.cymatic.value
            Column(Modifier.weight(1f).heightIn(min = 48.dp).clip(shape).border(1.dp, Space.GLASS_EDGE, shape)
                .control(HelpKey.WAVES) { Studio.setWaves(c, !water) }.padding(horizontal = 8.dp, vertical = 5.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                BasicText("WAVES", style = mono(10, GREY, true), softWrap = false)
                BasicText(if (water) "cymatic" else "normal", style = mono(12, if (water) AMBER else SAND), softWrap = false)
            }
            Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(shape).border(1.dp, Space.GLASS_EDGE, shape)
                .control(HelpKey.RESET) { Studio.resetSound(c) }.padding(horizontal = 8.dp, vertical = 5.dp), contentAlignment = Alignment.Center) {
                BasicText("RESET", style = mono(11, GREY, true), softWrap = false)
            }
        }
    }
}
