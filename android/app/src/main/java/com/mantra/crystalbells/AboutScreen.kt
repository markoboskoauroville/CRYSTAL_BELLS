package com.mantra.crystalbells

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import com.mantra.player.GalleryStrip
import com.mantra.player.GalleryViewer
import com.mantra.theme.HelpKey
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * ABOUT: The Resonance Group and Alan Tower (brand/ABOUT.md, from their site, quotes exact), the instrument
 * (brand/INSTRUMENT.md, Alan's own words), the links, "Made for The Resonance Group.", the version upper right.
 */
@Composable
fun AboutScreen() {
    val c = LocalContext.current
    fun text(p: String) = runCatching { c.assets.open(p).bufferedReader().readText() }.getOrDefault("")
    val about = remember { text("brand/ABOUT.md") }
    val instrument = remember { text("brand/INSTRUMENT.md") }
    val logo = remember { runCatching { c.assets.open("brand/logo.png").use { android.graphics.BitmapFactory.decodeStream(it) }.asImageBitmap() }.getOrNull() }
    var shown by remember { mutableStateOf<Int?>(null) }
    fun open(u: String) = runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) }
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText("ABOUT", Modifier.weight(1f), style = mono(18, SAND, true))
            // the version, upper right; a tap opens the latest release (app-version-and-parity.md)
            Word("v${BuildConfig.VERSION_NAME}", HelpKey.VERSION, color = GREY) { open("https://github.com/markoboskoauroville/CRYSTAL_BELLS/releases/latest") }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Box(Modifier.fillMaxWidth().padding(vertical = 12.dp).background(PLATE, RoundedCornerShape(12.dp)).padding(24.dp),
                contentAlignment = Alignment.Center) {
                if (logo != null) Image(logo, "The Resonance Group", Modifier.fillMaxWidth(0.7f))
                else BasicText("resonance group", style = mono(22, androidx.compose.ui.graphics.Color(0xFF323232), true))
            }
            Markdown(about)
            // the instrument block: Alan's own pictures first (the same gallery PLAY opens), then his words
            val head = instrument.lineSequence().firstOrNull { it.startsWith("## ") }
            if (head != null) BasicText(head.removePrefix("## ").lowercase(), Modifier.padding(top = 18.dp, bottom = 8.dp), style = mono(16, GOLD, true))
            Studio.gallery?.let { g ->
                GalleryStrip(g, Modifier.padding(bottom = 6.dp)) { shown = it }
            }
            Markdown(if (head != null) instrument.replaceFirst(head, "") else instrument)
            BasicText("links", Modifier.padding(top = 18.dp, bottom = 4.dp), style = mono(16, GOLD, true))
            Word("THE RESONANCE GROUP SITE", HelpKey.LINK_GROUP_SITE, color = SAND, size = 12) { open("https://resonancegroup8.wixsite.com/theresonancegroup") }
            Word("WWW.RESONANCEGROUP.US", HelpKey.LINK_RESONANCE, color = SAND, size = 12) { open("https://www.resonancegroup.us") }
            Word("WWW.INNATO.US", HelpKey.LINK_INNATO, color = SAND, size = 12) { open("https://www.innato.us") }
            Word("INFO@RESONANCEGROUP.US", HelpKey.LINK_MAIL, color = SAND, size = 12) { open("mailto:info@resonancegroup.us") }
            // the controls live on PLAY; here the same texts as H shows (HelpKey, their one place)
            BasicText("sound", Modifier.padding(top = 18.dp, bottom = 6.dp), style = mono(16, GOLD, true))
            listOf(HelpKey.MALLET, HelpKey.HAND, HelpKey.RING, HelpKey.TONE, HelpKey.BEAT, HelpKey.SPACE, HelpKey.WAVES, HelpKey.RESET, HelpKey.STOP_SOUND, HelpKey.FULL_SCREEN)
                .forEach { BasicText("${it.title}  ${it.text}", Modifier.padding(vertical = 3.dp), style = mono(12, GREY)) }
            // v24: the spaces' credits (CC BY 4.0 asks for them) and the convolver's
            BasicText("spaces", Modifier.padding(top = 18.dp, bottom = 6.dp), style = mono(16, GOLD, true))
            BasicText("Each space is a real place, measured: its impulse response from OpenAIR, the Open Acoustic Impulse Response Library of the University of York, licensed CC BY 4.0.",
                Modifier.padding(bottom = 6.dp), style = mono(12, GREY))
            com.mantra.player.Spaces.ALL.forEach { s ->
                BasicText(s.title, Modifier.padding(top = 6.dp), style = mono(12, SAND, true))
                BasicText("${s.place}. ${s.credit}. ${s.licence}. Changes: ${s.changes}.", style = mono(11, GREY))
                Word(s.url.removePrefix("https://"), HelpKey.LINK_SPACE, color = SAND, size = 10) { open(s.url) }
            }
            BasicText("The convolution: FFTConvolver by HiFi-LoFi (MIT licence), its FFT after Takuya Ooura.",
                Modifier.padding(top = 8.dp), style = mono(11, GREY))
            Word("GITHUB.COM/HIFI-LOFI/FFTCONVOLVER", HelpKey.LINK_SPACE, color = SAND, size = 10) { open("https://github.com/HiFi-LoFi/FFTConvolver") }
            // v26: the films' small browser
            BasicText("The films play in Mozilla GeckoView, the Firefox engine, under the Mozilla Public License 2.0; its source is at mozilla.org.",
                Modifier.padding(top = 8.dp), style = mono(11, GREY))
            Word("MOZILLA.ORG/MPL/2.0", HelpKey.LINK_SPACE, color = SAND, size = 10) { open("https://www.mozilla.org/MPL/2.0/") }
            BasicText("Made for The Resonance Group.", Modifier.fillMaxWidth().padding(top = 28.dp),
                style = mono(15, SAND, true).copy(textAlign = TextAlign.Center))
            BasicText("Crystal Bells (Mantra) v${BuildConfig.VERSION_NAME} · Sound Analyzer and Instrument Player",
                Modifier.fillMaxWidth().padding(top = 8.dp), style = mono(11, GREY).copy(textAlign = TextAlign.Center))
            BasicText("© 2026 Mantra Productions", Modifier.fillMaxWidth().padding(vertical = 24.dp),
                style = mono(12, GREY).copy(textAlign = TextAlign.Center))
        }
    }
    // the gallery's viewer over the whole screen (the same module PLAY opens)
    Studio.gallery?.let { g -> shown?.let { i -> GalleryViewer(g, i) { shown = null } } }
    }
}
