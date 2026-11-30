package com.mantra.crystalbells

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.mantra.player.Spaces
import com.mantra.theme.HelpKey
import com.mantra.theme.LocalHelpLayer
import com.mantra.theme.Space
import com.mantra.theme.control
import com.mantra.theme.helpTarget
import kotlin.math.roundToInt

/**
 * v24, SPACE's two sheets, over PLAY inside its own margins (like the gallery's viewer): Back or ✕ closes them, nothing
 * behind can be pressed through them, and with H on they only name what is pressed.
 */
@Composable
private fun Sheet(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onClose)
    CompositionLocalProvider(LocalHelpLayer provides 1) {
        Box(Modifier.fillMaxSize().helpTarget(HelpKey.SPACE).background(Space.VOID).pointerInput(Unit) {
            awaitEachGesture { awaitFirstDown(requireUnconsumed = false); do { val e = awaitPointerEvent() } while (e.changes.any { it.pressed }) }
        }) {
            Column(Modifier.fillMaxSize().padding(vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText(title, Modifier.weight(1f), style = mono(16, SAND, true))
                    BasicText("✕", Modifier.control(HelpKey.SPACE_CLOSE, onClick = onClose).padding(12.dp), style = mono(18, SAND, true))
                }
                content()
            }
        }
    }
}

/** a tap on SPACE: DRY and the places, one tap chooses and closes */
@Composable
fun SpacePicker(onSettings: () -> Unit, onClose: () -> Unit) {
    val c = LocalContext.current
    Sheet("SPACE", onClose) {
        BasicText("Tap a place to hear the bells there. Its settings: SETTINGS, below.", Modifier.padding(bottom = 8.dp), style = mono(11, GREY))
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val now = Studio.sound[Studio.SPACE_INDEX]
            for (k in 0..Spaces.ALL.size) {
                val info = Spaces.ALL.getOrNull(k - 1)
                val chosen = k == now
                val enabled = k == 0 || Spaces.available
                val shape = RoundedCornerShape(10.dp)
                Column(Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.35f).clip(shape)
                    .border(1.dp, if (chosen) GOLD else Space.GLASS_EDGE, shape)
                    .control(HelpKey.SPACE_CHOICE, enabled) { Studio.setSound(c, Studio.SPACE_INDEX, k); onClose() }
                    .padding(horizontal = 12.dp, vertical = 8.dp)) {
                    BasicText(info?.title ?: "Dry", style = mono(14, if (chosen) GOLD else SAND, true))
                    BasicText(if (info == null) "the bells alone, as measured" else "${info.place} · ${maxOf(1, info.seconds.roundToInt())} s",
                        style = mono(11, GREY))
                    if (info != null) BasicText(info.about, Modifier.padding(top = 2.dp), style = mono(11, GREY))
                }
            }
            BasicText("Impulse responses from OpenAIR, University of York (CC BY 4.0). Credits in ABOUT.",
                Modifier.padding(top = 6.dp), style = mono(10, GREY))
        }
        Word("SETTINGS ›", HelpKey.SPACE_SETTINGS, color = GOLD, size = 12, onClick = onSettings)
    }
}

/** SETTINGS in the places' sheet (v25; a long press in v24): the place's level, pre-delay, length and colour */
@Composable
fun SpaceSettings(onClose: () -> Unit) {
    val c = LocalContext.current
    val keys = listOf(HelpKey.SPACE_LEVEL, HelpKey.SPACE_PREDELAY, HelpKey.SPACE_LENGTH, HelpKey.SPACE_COLOUR)
    Sheet("SPACE SETTINGS", onClose) {
        val space = Spaces.ALL.getOrNull(Studio.sound[Studio.SPACE_INDEX] - 1)
        BasicText(space?.title ?: "Dry: choose a place (tap SPACE) to hear these.", Modifier.padding(bottom = 10.dp),
            style = mono(12, if (space == null) GREY else GOLD, space != null))
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Studio.SPACE_SETTINGS.forEachIndexed { j, sc ->
                val i = Studio.CONTROLS.size + j
                val v = Studio.sound[i]
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).helpTarget(keys[j])) {
                        BasicText(sc.name, style = mono(10, GREY, true), softWrap = false)
                        BasicText(sc.labels[v], style = mono(15, if (v == sc.default) SAND else AMBER))
                    }
                    Step("−", keys[j], v > 0) { Studio.setSound(c, i, v - 1) }
                    Step("+", keys[j], v < sc.values.size - 1) { Studio.setSound(c, i, v + 1) }
                }
            }
        }
        Word("RESET", HelpKey.SPACE_RESET, color = GREY, size = 12) { Studio.resetSpace(c) }
    }
}

@Composable
private fun Step(sign: String, key: HelpKey, enabled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Box(Modifier.padding(start = 8.dp).size(48.dp).alpha(if (enabled) 1f else 0.35f).clip(shape).border(1.dp, Space.GLASS_EDGE, shape)
        .control(key, enabled, onClick), contentAlignment = Alignment.Center) {
        BasicText(sign, style = mono(18, SAND, true))
    }
}
