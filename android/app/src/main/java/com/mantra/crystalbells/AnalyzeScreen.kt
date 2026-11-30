package com.mantra.crystalbells

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import com.mantra.analyzer.Snap
import com.mantra.analyzer.ui.AnalyzerMeters
import com.mantra.theme.HelpKey
import com.mantra.theme.control
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * ANALYZE, the other side of the coin: the Sound Analyzer on what the app plays, the bells as they are struck and a
 * recording as it plays. On top the three bells to strike (and the recording playing, with its STOP); under them one
 * meter fills the screen (the tabs or a swipe change it); the S key (stop sound) stays at the bottom.
 */
@Composable
fun AnalyzeScreen(launch: Launch) {
    val playing by Studio.playingTake
    val recording by Studio.recording
    val saving by Studio.saving
    val tone by Studio.tone
    var snap by remember { mutableStateOf(Snap()) }
    DisposableEffect(Unit) {
        Studio.listen()
        onDispose { Studio.stopListening() }
    }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.Default) {
            while (isActive) {
                snap = synchronized(Studio.analyzer) { Studio.analyzer.tick() }
                delay(33)
            }
        }
    }
    val demo = launch.crosshair?.split(",")?.mapNotNull { it.toFloatOrNull() }?.takeIf { it.size == 2 }?.let { Offset(it[0], it[1]) }
    Capped {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    BasicText("ANALYZE", style = mono(18, SAND, true))
                    BasicText("what the app is playing", style = mono(11, GREY))
                }
                if (recording || saving) RecordKey()
            }
            Row(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicText("STRIKE", style = mono(12, GREY, true))
                Studio.spec.bells.forEachIndexed { i, b ->
                    Box(Modifier.size(48.dp).clip(CircleShape).border(2.dp, SAND.copy(alpha = 0.7f), CircleShape)
                        .control(HelpKey.STRIKE) { Studio.engine.strike(i, 0.9f) }, contentAlignment = Alignment.Center) {
                        BasicText("${b.n}", style = mono(16, SAND, true))
                    }
                }
            }
            playing?.let { f ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    BasicText("▶ ${f.nameWithoutExtension}", Modifier.weight(1f), style = mono(12, AMBER), maxLines = 1)
                    Word("■ STOP", HelpKey.TAKE_STOP, color = AMBER, size = 12) { Studio.stopTake() }
                }
            }
            AnalyzerMeters(snap, Studio.analyzer, Modifier.fillMaxWidth().weight(1f),
                tone = tone, onKey = { k -> Studio.setTone(if (tone == k) null else k) }, initialPage = launch.page, demo = demo)
            StopSoundKey(Modifier.padding(vertical = 2.dp))
        }
    }
}
