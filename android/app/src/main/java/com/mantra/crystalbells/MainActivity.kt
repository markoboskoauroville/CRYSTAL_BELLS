package com.mantra.crystalbells

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.mantra.theme.HelpKey
import com.mantra.theme.LocalHelp
import com.mantra.theme.HelpTargets
import com.mantra.theme.LocalHelpTargets
import com.mantra.theme.helpTarget
import androidx.compose.runtime.rememberUpdatedState
import com.mantra.theme.Space
import com.mantra.theme.SpaceBackground
import com.mantra.theme.control
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** the pages of the front of the coin; ANALYZE is its other side, not a page */
enum class Screen(val word: String, val help: HelpKey) {
    PLAY("PLAY", HelpKey.TAB_PLAY), PLAYER("PLAYER", HelpKey.TAB_PLAYER), VIDEOS("VIDEOS", HelpKey.TAB_VIDEOS), ABOUT("ABOUT", HelpKey.TAB_ABOUT)
}

/** For the emulator test and the screenshots: am start … --es screen PLAYER --ei capture 60 --ez flip true --ei page 0 --es crosshair 0.3,0.4 --ez gallery true */
data class Launch(val screen: Screen?, val flip: Boolean, val page: Int, val crosshair: String?, val gallery: Boolean = false)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Studio.init(this)
        val x = intent
        val launch = Launch(
            screen = x.getStringExtra("screen")?.let { s -> Screen.entries.firstOrNull { it.name == s } },
            flip = x.getBooleanExtra("flip", false),
            page = x.getIntExtra("page", 0),
            crosshair = x.getStringExtra("crosshair"),
            gallery = x.getBooleanExtra("gallery", false),
        )
        // a test hook: record what the phone is given (am start … --ei capture 60), into the app's own external folder
        x.getIntExtra("capture", 0).takeIf { it in 1..180 }?.let { Studio.engine.capture(it, java.io.File(getExternalFilesDir(null), "capture.wav")) }
        Studio.engine.silent = x.getBooleanExtra("silent", false)
        if (x.hasExtra("cymatic")) Studio.cymatic.value = x.getBooleanExtra("cymatic", false)
        setContent { App(launch) }
        AppUpdater.wait = { Studio.helping }                    // its question waits while help is on
        AppUpdater.checkAtStart(this)
    }

    override fun onStart() { super.onStart(); Studio.engine.start() }

    override fun onStop() {
        super.onStop()
        Studio.stopTake()
        Studio.setTone(null)
        Studio.engine.stop()
    }

    override fun onResume() { super.onResume(); AppUpdater.resume(this) }
}

@Composable
fun App(launch: Launch) {
    var splash by remember { mutableStateOf(launch.screen == null && !launch.flip) }
    var screen by remember { mutableStateOf(launch.screen ?: Screen.PLAY) }
    var flipped by remember { mutableStateOf(launch.flip) }
    var helping by remember { mutableStateOf(false) }
    var explained by remember { mutableStateOf(HelpKey.HELP) }
    // the help card keeps to the half of the screen the finger is not in
    var fingerLow by remember { mutableStateOf(true) }
    // where every control is, for HELP's sheet
    val targets = remember { HelpTargets() }
    fun setHelp(on: Boolean) { helping = on; Studio.helping = on; explained = HelpKey.HELP; android.util.Log.i("CrystalBells", "help on=$on") }
    val explain = remember { { k: HelpKey -> explained = k; android.util.Log.i("CrystalBells", "help ${k.name}"); Unit } }
    Box(Modifier.fillMaxSize().background(Space.VOID).pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Initial)
                e.changes.firstOrNull { it.changedToDown() }?.let { fingerLow = it.position.y > size.height / 2 }
            }
        }
    }) {
        SpaceBackground()
        if (splash) Splash { splash = false } else
        // margins on all four sides: system bars + the camera hole + 16 dp (android-app.md §3a)
        CompositionLocalProvider(LocalHelp provides (if (helping) explain else null), LocalHelpTargets provides targets) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp)) {
                BackHandler(flipped) { flipped = false }
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    Coin(flipped, back = { AnalyzeScreen(launch) }) {
                        // a screen change drifts: the old one fades out as the new one fades in
                        Crossfade(screen, Modifier.fillMaxSize(), animationSpec = Space.drift(), label = "screen") { sc ->
                            Box(Modifier.fillMaxSize()) { when (sc) {
                                Screen.PLAY -> PlayScreen(launch.gallery)
                                Screen.PLAYER -> PlayerScreen()
                                Screen.VIDEOS -> VideosScreen()
                                Screen.ABOUT -> AboutScreen()
                            } }
                        }
                    }
                }
                BottomBar(screen, flipped, helping,
                    onScreen = { screen = it; flipped = false },
                    onFlip = { flipped = !flipped },
                    onHelp = { setHelp(!helping) })
            }
        }
        if (!splash) StopRippleLayer()
        if (!splash && helping) {
            // v21: HELP'S SHEET, over everything: it takes every touch (tap, hold, drag, a second finger), so nothing
            // under it can act; it only names what lies under the finger. Only H leaves help. Back does nothing here.
            HelpSheet(targets, explain) { setHelp(false) }
            BackHandler { }
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 56.dp)) {
                HelpCard(explained, Modifier.align(if (fingerLow) Alignment.TopCenter else Alignment.BottomCenter))
            }
        }
    }
}

/** the sheet that lies over the app while help is on; it consumes everything */
@Composable
internal fun HelpSheet(targets: HelpTargets, explain: (HelpKey) -> Unit, leave: () -> Unit) {
    val leaveNow by rememberUpdatedState(leave)
    Box(Modifier.fillMaxSize().pointerInput(Unit) {
        awaitPointerEventScope {
            val onH = HashSet<Long>()                           // fingers that went down on H
            while (true) {
                val e = awaitPointerEvent()
                for (c in e.changes) {
                    if (c.changedToDown()) {
                        val k = targets.find(c.position)
                        if (k == HelpKey.HELP) onH.add(c.id.value) else if (k != null) explain(k)
                    } else if (!c.pressed && onH.remove(c.id.value) && targets.find(c.position) == HelpKey.HELP) leaveNow()
                    c.consume()
                }
            }
        }
    })
}

/**
 * THE COIN: the front and the back of the main screen. [flipped] turns it over in 3D; only the side that faces the eye
 * is composed, so the hidden one costs nothing and hears no touch.
 */
@Composable
private fun Coin(flipped: Boolean, back: @Composable () -> Unit, front: @Composable () -> Unit) {
    val angle = animateFloatAsState(if (flipped) 180f else 0f, tween(750, easing = FastOutSlowInEasing), label = "coin")
    val showBack by remember { derivedStateOf { angle.value > 90f } }
    val turning by remember { derivedStateOf { angle.value > 0.5f && angle.value < 179.5f } }
    val shape = RoundedCornerShape(18.dp)
    Box(Modifier.fillMaxSize().graphicsLayer {
        val a = angle.value
        rotationY = if (a <= 90f) a else a - 180f
        cameraDistance = 14f * density
        val s = 1f - 0.10f * abs(sin(a * PI.toFloat() / 180f))
        scaleX = s; scaleY = s
    }.then(if (turning) Modifier.background(Color(0xFF0B0F18), shape).border(1.dp, GOLD.copy(alpha = 0.7f), shape) else Modifier)) {
        if (showBack) back() else front()
    }
}

/** PLAY · PLAYER · ANALYZE (turns the coin) · VIDEOS · ABOUT · H (help), always on one line */
@Composable
private fun BottomBar(screen: Screen, flipped: Boolean, helping: Boolean, onScreen: (Screen) -> Unit, onFlip: () -> Unit, onHelp: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val d = LocalDensity.current
        // 29 monospace letters of 12 sp and the spaces around six keys must fit the width
        val fit = ((maxWidth.value - 60f) / (29 * 12 * 0.63f)).coerceAtLeast(0.8f)
        CompositionLocalProvider(LocalDensity provides Density(d.density, minOf(d.fontScale, fit, 1.35f))) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                @Composable fun tab(word: String, help: HelpKey, on: Boolean, act: () -> Unit) {
                    Box(Modifier.heightIn(min = 44.dp).control(help, onClick = act).padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
                        BasicText(word, style = mono(12, if (on) SAND else GREY, true), softWrap = false)
                    }
                }
                tab(Screen.PLAY.word, Screen.PLAY.help, !flipped && screen == Screen.PLAY) { onScreen(Screen.PLAY) }
                tab(Screen.PLAYER.word, Screen.PLAYER.help, !flipped && screen == Screen.PLAYER) { onScreen(Screen.PLAYER) }
                Box(Modifier.heightIn(min = 44.dp).control(HelpKey.TAB_ANALYZE, onClick = onFlip).padding(horizontal = 1.dp), contentAlignment = Alignment.Center) {
                    val shape = RoundedCornerShape(8.dp)
                    BasicText("ANALYZE", Modifier.border(1.dp, if (flipped) GOLD else Space.GLASS_EDGE, shape).padding(horizontal = 4.dp, vertical = 3.dp),
                        style = mono(12, if (flipped) GOLD else GREY, true), softWrap = false)
                }
                tab(Screen.VIDEOS.word, Screen.VIDEOS.help, !flipped && screen == Screen.VIDEOS) { onScreen(Screen.VIDEOS) }
                tab(Screen.ABOUT.word, Screen.ABOUT.help, !flipped && screen == Screen.ABOUT) { onScreen(Screen.ABOUT) }
                // H: the one key that always acts; filled while help is on
                Box(Modifier.heightIn(min = 44.dp).widthIn(min = 40.dp).helpTarget(HelpKey.HELP).clickable(onClick = onHelp), contentAlignment = Alignment.CenterEnd) {
                    val shape = RoundedCornerShape(8.dp)
                    Box(Modifier.widthIn(min = 34.dp).heightIn(min = 34.dp).clip(shape)
                        .background(if (helping) AMBER else Color.Transparent, shape).border(1.dp, if (helping) AMBER else GREY, shape),
                        contentAlignment = Alignment.Center) {
                        BasicText("H", style = mono(15, if (helping) Space.VOID else SAND, true))
                    }
                }
            }
        }
    }
}

/** The explanation, on the screen while H is on. It takes no touches: whatever lies under it can still be pressed. */
@Composable
internal fun HelpCard(k: HelpKey, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(16.dp)
    Capped(1.5f) {
        Column(modifier.fillMaxWidth().background(Color(0xF2121722), shape).border(2.dp, AMBER, shape).padding(16.dp)) {
            BasicText(k.title, style = mono(15, AMBER, true))
            BasicText(k.text, Modifier.padding(top = 6.dp), style = mono(13, SAND))
            if (k != HelpKey.HELP) BasicText("Press anything else, or H to leave.", Modifier.padding(top = 8.dp), style = mono(11, GREY))
        }
    }
}
