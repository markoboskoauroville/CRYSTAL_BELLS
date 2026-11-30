package com.mantra.crystalbells

import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.mantra.theme.HelpKey
import com.mantra.theme.HelpTargets
import com.mantra.theme.LocalHelp
import com.mantra.theme.LocalHelpTargets
import com.mantra.theme.Space
import com.mantra.theme.control
import com.mantra.theme.helpTarget
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.MediaSession
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController

/** v26: the Firefox engine (Mozilla GeckoView, MPL 2.0), one per app process, with its add-ons */
object Gecko {
    private var rt: GeckoRuntime? = null
    fun runtime(c: android.content.Context): GeckoRuntime = rt ?: GeckoRuntime.create(c.applicationContext).also { rt = it }
    /** the one add-on offered by name: never installed unless Marko chooses it */
    const val UBLOCK_NAME = "uBlock Origin"
    const val UBLOCK_XPI = "https://addons.mozilla.org/firefox/downloads/latest/ublock-origin/latest.xpi"
    /** an addons.mozilla.org page (…/addon/<name>/…) or a direct .xpi address, as the address GeckoView installs from */
    fun xpi(address: String): String? {
        val a = address.trim()
        if (a.isEmpty()) return null
        if (a.endsWith(".xpi")) return a
        val slug = Regex("addons\\.mozilla\\.org/(?:[^/]+/)*addon/([^/?#]+)").find(a)?.groupValues?.get(1) ?: return null
        return "https://addons.mozilla.org/firefox/downloads/latest/$slug/latest.xpi"
    }
}

/**
 * v26, THE FILM: a small, calm Firefox-engine browser (GeckoView) that opens a film of VIDEOS and plays it from YouTube.
 * The film comes first; above it only ‹ (back), ↻ (reload), OUTSIDE (the same film in another app), ADD-ONS, ✕ and H; no
 * address bar. Full screen turns it sideways; leaving the app pauses it; closing frees it. While this screen is open the
 * bells' engine is stopped by PLAY's activity (onStop) and starts again when you come back.
 */
class FilmActivity : ComponentActivity() {
    private lateinit var session: GeckoSession
    private var media: MediaSession? = null
    private val full = mutableStateOf(false)
    private val asking = mutableStateOf<AddOnAsk?>(null)

    /** an add-on's own question (its permissions), answered by ADD or CANCEL */
    class AddOnAsk(val name: String, val permissions: List<String>, val answer: (Boolean) -> Unit)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val id = intent.getStringExtra("id").orEmpty()
        val title = intent.getStringExtra("title").orEmpty()
        val rt = Gecko.runtime(this)
        rt.webExtensionController.setPromptDelegate(object : WebExtensionController.PromptDelegate {
            override fun onInstallPromptRequest(extension: WebExtension, permissions: Array<String>, origins: Array<String>,
                                                dataCollectionPermissions: Array<String>): GeckoResult<WebExtension.PermissionPromptResponse> {
                val r = GeckoResult<WebExtension.PermissionPromptResponse>()
                runOnUiThread {
                    asking.value = AddOnAsk(extension.metaData.name ?: "add-on", (permissions.toList() + origins.toList() + dataCollectionPermissions.toList())) { yes ->
                        asking.value = null
                        r.complete(WebExtension.PermissionPromptResponse(yes, false, false))
                    }
                }
                return r
            }
        })
        session = GeckoSession()
        session.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) { setFull(fullScreen) }
        }
        session.mediaSessionDelegate = object : MediaSession.Delegate {
            override fun onActivated(session: GeckoSession, mediaSession: MediaSession) { media = mediaSession }
            override fun onDeactivated(session: GeckoSession, mediaSession: MediaSession) { if (media == mediaSession) media = null }
        }
        session.open(rt)
        val watch = "https://m.youtube.com/watch?v=$id"
        session.loadUri(watch)
        Log.i("CrystalBells", "film: $watch in GeckoView")
        setContent { Film(title, watch) }
    }

    private fun setFull(on: Boolean) {
        full.value = on
        val ctl = WindowInsetsControllerCompat(window, window.decorView)
        if (on) {
            ctl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            ctl.hide(WindowInsetsCompat.Type.systemBars())
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ctl.show(WindowInsetsCompat.Type.systemBars())
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        Log.i("CrystalBells", "film full screen $on")
    }

    @Composable
    private fun Film(title: String, watch: String) {
        var helping by remember { mutableStateOf(false) }
        var explained by remember { mutableStateOf(HelpKey.HELP) }
        var addons by remember { mutableStateOf(false) }
        var fingerLow by remember { mutableStateOf(true) }
        val targets = remember { HelpTargets() }
        val isFull by full
        val explain = remember { { k: HelpKey -> explained = k; Log.i("CrystalBells", "help ${k.name}"); Unit } }
        BackHandler {
            when {
                helping -> {}                                           // only H leaves help
                isFull -> session.exitFullScreen()
                addons -> addons = false
                else -> finish()
            }
        }
        Box(Modifier.fillMaxSize().background(if (isFull) Color.Black else Space.VOID).pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    e.changes.firstOrNull { it.pressed && !it.previousPressed }?.let { fingerLow = it.position.y > size.height / 2 }
                }
            }
        }) {
            CompositionLocalProvider(LocalHelp provides (if (helping) explain else null), LocalHelpTargets provides targets) {
                Column(Modifier.fillMaxSize().then(if (isFull) Modifier else Modifier
                    .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp))) {
                    if (!isFull) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Key("‹", HelpKey.FILM_BACK) { if (!session.isOpen) return@Key; session.goBack() }
                            Key("↻", HelpKey.FILM_RELOAD) { session.reload() }
                            Key("OUTSIDE", HelpKey.FILM_OUTSIDE) {
                                runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(watch.replace("m.youtube.com", "www.youtube.com")))) }
                            }
                            Key("ADD-ONS", HelpKey.FILM_ADDONS) { addons = true }
                            Key("✕", HelpKey.VIDEO_CLOSE) { finish() }
                            HKey(helping) { helping = !helping; explained = HelpKey.HELP }
                        }
                        BasicText(title, Modifier.padding(vertical = 6.dp), style = mono(12, GREY), maxLines = 1)
                    }
                    // the film: the Firefox engine's own view
                    AndroidView({ c -> GeckoView(c).also { it.setSession(session) } },
                        Modifier.fillMaxWidth().weight(1f).helpTarget(HelpKey.FILM_PAGE).clip(RoundedCornerShape(if (isFull) 0.dp else 8.dp)))
                }
                if (addons && !isFull) AddOns { addons = false }
                asking.value?.let { AskAddOn(it) }
            }
            if (helping) {
                HelpSheet(targets, explain) { helping = false }
                Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp)) {
                    HelpCard(explained, Modifier.align(if (fingerLow) Alignment.TopCenter else Alignment.BottomCenter))
                }
            }
        }
    }

    @Composable
    private fun Key(word: String, key: HelpKey, onClick: () -> Unit) {
        Box(Modifier.heightIn(min = 44.dp).widthIn(min = 40.dp).control(key, onClick = onClick).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
            BasicText(word, style = mono(if (word.length == 1) 18 else 12, SAND, true), softWrap = false)
        }
    }

    /** H, as in the app: the one key that always acts */
    @Composable
    private fun HKey(on: Boolean, onClick: () -> Unit) {
        val shape = RoundedCornerShape(8.dp)
        Box(Modifier.heightIn(min = 44.dp).widthIn(min = 40.dp).helpTarget(HelpKey.HELP).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
            Box(Modifier.widthIn(min = 34.dp).heightIn(min = 34.dp).clip(shape).background(if (on) AMBER else Color.Transparent, shape)
                .border(1.dp, if (on) AMBER else GREY, shape), contentAlignment = Alignment.Center) {
                BasicText("H", style = mono(15, if (on) Space.VOID else SAND, true))
            }
        }
    }

    /** ADD-ONS: what is installed (on/off, remove), uBlock Origin offered by name, any other by its address */
    @Composable
    private fun AddOns(onClose: () -> Unit) {
        val ctl = Gecko.runtime(this).webExtensionController
        var list by remember { mutableStateOf<List<WebExtension>>(emptyList()) }
        var tick by remember { mutableStateOf(0) }
        var address by remember { mutableStateOf("") }
        var note by remember { mutableStateOf("") }
        LaunchedEffect(tick) { ctl.list().accept({ l -> list = l ?: emptyList() }, { list = emptyList() }) }
        fun install(u: String, name: String) {
            note = "Installing $name…"
            ctl.install(u).accept({ e -> note = "${e?.metaData?.name ?: name} is on."; tick++ }, { t -> note = "Not installed: ${t?.message ?: "refused"}"; tick++ })
        }
        Box(Modifier.fillMaxSize().helpTarget(HelpKey.FILM_ADDONS).background(Space.VOID).pointerInput(Unit) {
            awaitPointerEventScope { while (true) { awaitPointerEvent().changes.forEach { it.consume() } } }
        }.windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout)).padding(16.dp)) {
            Column(Modifier.fillMaxSize()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText("FIREFOX ADD-ONS", Modifier.weight(1f), style = mono(16, SAND, true))
                    Key("✕", HelpKey.ADDON_CLOSE, onClose)
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    BasicText("Add-ons from addons.mozilla.org that work in the Firefox engine: blockers and page changers work; " +
                        "toolbar buttons, popups and settings pages of an add-on are not shown here. Nothing is installed until you choose it.",
                        style = mono(11, GREY))
                    if (list.isEmpty()) BasicText("No add-on installed.", style = mono(13, SAND))
                    list.forEach { e ->
                        val on = e.metaData.enabled
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                BasicText(e.metaData.name ?: e.id, style = mono(13, if (on) SAND else GREY, true))
                                BasicText(if (on) "on" else "off", style = mono(11, if (on) GOLD else GREY))
                            }
                            Key(if (on) "TURN OFF" else "TURN ON", HelpKey.ADDON_TOGGLE) {
                                (if (on) ctl.disable(e, WebExtensionController.EnableSource.USER) else ctl.enable(e, WebExtensionController.EnableSource.USER))
                                    .accept({ tick++ }, { tick++ })
                            }
                            Key("REMOVE", HelpKey.ADDON_REMOVE) { ctl.uninstall(e).accept({ tick++ }, { tick++ }) }
                        }
                    }
                    if (list.none { (it.metaData.name ?: "").contains("uBlock", true) }) {
                        BasicText("${Gecko.UBLOCK_NAME}: a light, open-source ad blocker (GPLv3, by Raymond Hill), recommended for YouTube. Not installed.",
                            Modifier.padding(top = 8.dp), style = mono(12, SAND))
                        Key("INSTALL ${Gecko.UBLOCK_NAME.uppercase()}", HelpKey.ADDON_UBLOCK) { install(Gecko.UBLOCK_XPI, Gecko.UBLOCK_NAME) }
                    }
                    BasicText("Another add-on: paste its addons.mozilla.org address (or an .xpi address).", Modifier.padding(top = 8.dp), style = mono(12, SAND))
                    val shape = RoundedCornerShape(8.dp)
                    BasicTextField(address, { address = it }, Modifier.fillMaxWidth().border(1.dp, Space.GLASS_EDGE, shape).padding(10.dp).helpTarget(HelpKey.ADDON_ADDRESS),
                        textStyle = mono(12, SAND), singleLine = true, cursorBrush = SolidColor(SAND))
                    Key("INSTALL FROM ADDRESS", HelpKey.ADDON_ADDRESS) {
                        val u = Gecko.xpi(address)
                        if (u == null) note = "That is not an addons.mozilla.org add-on address." else install(u, "the add-on")
                    }
                    if (note.isNotEmpty()) BasicText(note, style = mono(12, GOLD))
                    BasicText("The Firefox engine: Mozilla GeckoView, MPL 2.0.", Modifier.padding(top = 12.dp), style = mono(10, GREY))
                }
            }
        }
    }

    /** the add-on's permissions, before it is installed */
    @Composable
    private fun AskAddOn(a: AddOnAsk) {
        val shape = RoundedCornerShape(16.dp)
        Box(Modifier.fillMaxSize().background(Color(0xCC000000)).pointerInput(Unit) {
            awaitPointerEventScope { while (true) { awaitPointerEvent().changes.forEach { it.consume() } } }
        }, contentAlignment = Alignment.Center) {
            Column(Modifier.padding(24.dp).fillMaxWidth().background(Color(0xF2121722), shape).border(1.dp, Space.GLASS_EDGE, shape).padding(18.dp)) {
                BasicText("Add ${a.name}?", style = mono(15, SAND, true))
                BasicText("It asks to:", Modifier.padding(top = 8.dp), style = mono(12, GREY))
                (if (a.permissions.isEmpty()) listOf("nothing special") else a.permissions).take(12).forEach { BasicText("· $it", style = mono(11, SAND)) }
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.End) {
                    Key("CANCEL", HelpKey.ADDON_CLOSE) { a.answer(false) }
                    Key("ADD", HelpKey.ADDON_UBLOCK) { a.answer(true) }
                }
            }
        }
    }

    override fun onStart() { super.onStart(); if (::session.isInitialized) session.setActive(true) }

    // leaving the app (home, another app, the screen off) pauses the film
    override fun onStop() {
        runCatching { media?.pause() }
        if (::session.isInitialized) session.setActive(false)
        super.onStop()
    }

    override fun onDestroy() {
        if (::session.isInitialized) runCatching { session.close() }
        Log.i("CrystalBells", "film closed")
        super.onDestroy()
    }

    @Suppress("unused") private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
