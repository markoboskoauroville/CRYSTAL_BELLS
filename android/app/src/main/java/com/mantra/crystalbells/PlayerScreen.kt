package com.mantra.crystalbells

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.mantra.player.Take
import com.mantra.theme.HelpKey
import com.mantra.theme.control

/** PLAYER: every recording of the playing, newest first: play, rename, share, delete. Recording itself is on PLAY. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlayerScreen() {
    val c = LocalContext.current
    val takes by Studio.takes
    val recording by Studio.recording
    val saving by Studio.saving
    val playing by Studio.playingTake
    var renaming by remember { mutableStateOf<Take?>(null) }
    var deleting by remember { mutableStateOf<Take?>(null) }
    Column(Modifier.fillMaxSize()) {
        BasicText("PLAYER", style = mono(18, SAND, true))
        BasicText("your recordings, exactly as they sounded", style = mono(12, GREY))
        if (recording || saving) BasicText(if (saving) "SAVING…" else "● recording now: stop it on PLAY",
            Modifier.padding(top = 8.dp), style = mono(12, if (saving) AMBER else SAND, true))
        BasicText("RECORDINGS  ${takes.size}", Modifier.padding(top = 18.dp, bottom = 6.dp), style = mono(12, GREY, true))
        if (takes.isEmpty()) BasicText("No recordings yet. Press RECORD at the top of PLAY.", Modifier.padding(vertical = 12.dp), style = mono(13, GREY))
        LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
            items(takes, key = { it.file.path }) { t ->
                val on = playing == t.file
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)
                    .background(Color(0xFF14171C), RoundedCornerShape(10.dp)).padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Row(Modifier.fillMaxWidth().control(HelpKey.TAKE) { }, verticalAlignment = Alignment.CenterVertically) {
                        BasicText(t.name, Modifier.weight(1f).padding(end = 8.dp), style = mono(14, if (on) AMBER else SAND, true))
                        BasicText(clock(t.seconds), style = mono(13, GREY))
                    }
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Word(if (on) "STOP" else "PLAY", HelpKey.TAKE_PLAY, color = if (on) AMBER else SAND, size = 12) {
                            if (on) Studio.stopTake() else Studio.playTake(t.file)
                        }
                        Word("RENAME", HelpKey.TAKE_RENAME, size = 12) { renaming = t }
                        Word("SHARE", HelpKey.TAKE_SHARE, size = 12) {
                            val uri = FileProvider.getUriForFile(c, c.packageName + ".files", t.file)
                            val send = Intent(Intent.ACTION_SEND).setType("audio/wav").putExtra(Intent.EXTRA_STREAM, uri)
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            c.startActivity(Intent.createChooser(send, t.name))
                        }
                        Word("DELETE", HelpKey.TAKE_DELETE, color = GREY, size = 12) { deleting = t }
                    }
                }
            }
        }
    }
    renaming?.let { t ->
        var name by remember(t) { mutableStateOf(t.name) }
        Ask("RENAME", { renaming = null }, actions = {
            Word("CANCEL", HelpKey.TAKE_RENAME, color = GREY) { renaming = null }
            Word("SAVE", HelpKey.TAKE_RENAME) { if (Studio.recorder.rename(t, name)) Studio.refreshTakes(); renaming = null }
        }) {
            BasicTextField(name, { name = it }, Modifier.fillMaxWidth().background(Color(0xFF0B0D10), RoundedCornerShape(6.dp)).padding(12.dp),
                textStyle = mono(14, SAND), singleLine = true, cursorBrush = SolidColor(SAND))
        }
    }
    deleting?.let { t ->
        Ask("DELETE ${t.name}?", { deleting = null }, actions = {
            Word("CANCEL", HelpKey.TAKE_DELETE, color = GREY) { deleting = null }
            Word("DELETE", HelpKey.TAKE_DELETE, color = AMBER) { if (playing == t.file) Studio.stopTake(); Studio.recorder.delete(t); Studio.refreshTakes(); deleting = null }
        })
    }
}
