package com.mantra.player

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.activity.compose.BackHandler
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.mantra.theme.HelpKey
import com.mantra.theme.LocalHelp
import com.mantra.theme.control
import com.mantra.theme.helpTarget
import com.mantra.theme.LocalHelpLayer
import androidx.compose.runtime.CompositionLocalProvider
import org.json.JSONObject

/** One picture (or short muted clip) of the instrument, with its caption. */
class GalleryItem(val path: String, val caption: String) {
    val isVideo get() = path.endsWith(".mp4", true)
}

class Gallery(val items: List<GalleryItem>, val credit: String) {
    companion object {
        /** gallery.json: {"credit": "...", "items": [{"file": "...", "caption": "..."}]}, files beside it */
        fun load(c: Context, path: String): Gallery? = runCatching {
            if (path.isEmpty()) return null
            val j = JSONObject(c.assets.open(path).bufferedReader().readText())
            val dir = path.substringBeforeLast('/', "")
            val a = j.optJSONArray("items") ?: j.optJSONArray("photos") ?: return null
            Gallery((0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                GalleryItem((if (dir.isEmpty()) "" else "$dir/") + o.getString("file"), o.optString("caption"))
            }.filter { InstrumentSpec.assetExists(c, it.path) }, j.optString("credit"))
        }.getOrNull()?.takeIf { it.items.isNotEmpty() }
    }
}

private val SAND = com.mantra.theme.Space.LIGHT
private val GREY = com.mantra.theme.Space.DIM
private fun mono(size: Int, color: Color, bold: Boolean = false): TextStyle = com.mantra.theme.Space.text(size, color, bold)

private fun decode(c: Context, path: String): ImageBitmap? = runCatching {
    c.assets.open(path).use { BitmapFactory.decodeStream(it) }.asImageBitmap()
}.getOrNull()

private fun firstFrame(c: Context, path: String): ImageBitmap? = runCatching {
    val f = java.io.File(c.cacheDir, "gallery_" + path.substringAfterLast('/'))
    if (!f.exists()) c.assets.open(path).use { i -> f.outputStream().use { o -> i.copyTo(o) } }
    val r = android.media.MediaMetadataRetriever(); r.setDataSource(f.path)
    val b = r.getFrameAtTime(0); r.release(); b?.asImageBitmap()
}.getOrNull()

/**
 * THE INSTRUMENT GALLERY, one module for every place that shows it: a row of thumbnails ([GalleryStrip], at the top
 * of ABOUT's instrument block) and the full-screen viewer ([GalleryViewer], opened from PLAY in one tap and from a
 * thumbnail): swipe between pictures, pinch to zoom (up to 2×, the pictures are small), a caption each, the credit.
 */
@Composable
fun GalleryStrip(g: Gallery, modifier: Modifier = Modifier, onOpen: (Int) -> Unit) {
    val c = LocalContext.current
    Column(modifier) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(g.items) { i, it ->
                val img = remember(it.path) { if (it.isVideo) firstFrame(c, it.path) else decode(c, it.path) }
                Box(Modifier.height(110.dp).aspectRatio(0.75f).clip(RoundedCornerShape(8.dp)).background(Color(0xFF15181D))
                    .control(HelpKey.GALLERY_THUMB) { onOpen(i) }, contentAlignment = Alignment.Center) {
                    if (img != null) Image(img, it.caption, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    if (it.isVideo) BasicText("▶", style = mono(20, Color.White, true))
                }
            }
        }
        if (g.credit.isNotEmpty()) BasicText(g.credit, Modifier.padding(top = 6.dp), style = mono(11, GREY))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GalleryViewer(g: Gallery, start: Int = 0, onClose: () -> Unit) {
    // an overlay inside the app's own padded content (not a dialog window, which ran under the navigation bar and hid
    // the caption): the same margins as every screen; Back closes it; nothing behind it can be pressed through it
    BackHandler(onBack = onClose)
    // v21: over the page for HELP too: nothing behind it can be named through it
    CompositionLocalProvider(LocalHelpLayer provides 1) {
    Box(Modifier.fillMaxSize().helpTarget(HelpKey.GALLERY_PICTURE).background(com.mantra.theme.Space.VOID).pointerInput(Unit) {
        awaitEachGesture { awaitFirstDown(requireUnconsumed = false); do { val e = awaitPointerEvent() } while (e.changes.any { it.pressed }) }
    }) {
        val pager = rememberPagerState(initialPage = start.coerceIn(0, g.items.size - 1)) { g.items.size }
        Column(Modifier.fillMaxSize().padding(vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText("${pager.currentPage + 1} / ${g.items.size}", Modifier.weight(1f), style = mono(13, GREY, true))
                BasicText("✕", Modifier.control(HelpKey.GALLERY_CLOSE, onClick = onClose).padding(12.dp), style = mono(18, SAND, true))
            }
            HorizontalPager(pager, Modifier.fillMaxWidth().weight(1f)) { page ->
                val it = g.items[page]
                Box(Modifier.fillMaxSize().then(if (LocalHelp.current != null) Modifier.control(HelpKey.GALLERY_PICTURE) {} else Modifier),
                    contentAlignment = Alignment.Center) {
                    if (it.isVideo) LoopingClip(it.path, page == pager.currentPage) else ZoomImage(it)
                }
            }
            BasicText(g.items[pager.currentPage].caption, Modifier.fillMaxWidth().padding(top = 12.dp),
                style = mono(15, SAND, true).copy(textAlign = TextAlign.Center))
            if (g.credit.isNotEmpty()) BasicText(g.credit, Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp),
                style = mono(11, GREY).copy(textAlign = TextAlign.Center))
        }
    }
    }
}

/** natural size up to the screen's width, never blown up past 2× by the pinch; pans only while zoomed */
@Composable
private fun ZoomImage(item: GalleryItem) {
    val c = LocalContext.current
    val img = remember(item.path) { decode(c, item.path) } ?: return
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Image(img, item.caption, Modifier.fillMaxWidth().aspectRatio(img.width.toFloat() / img.height)
        .pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                do {
                    val e = awaitPointerEvent()
                    val multi = e.changes.count { it.pressed } >= 2
                    if (multi || scale > 1f) {
                        scale = (scale * e.calculateZoom()).coerceIn(1f, 2f)
                        offset = if (scale == 1f) Offset.Zero else offset + e.calculatePan()
                        e.changes.forEach { if (it.positionChanged()) it.consume() }
                    }
                } while (e.changes.any { it.pressed })
            }
        }
        .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
        contentScale = ContentScale.Fit)
}

/** a gallery clip: muted, looping, playing only while its page is shown */
@Composable
private fun LoopingClip(path: String, active: Boolean) {
    val c = LocalContext.current
    val player = remember(path) {
        ExoPlayer.Builder(c).build().apply {
            setMediaItem(MediaItem.fromUri("asset:///$path")); repeatMode = Player.REPEAT_MODE_ONE; volume = 0f; prepare()
        }
    }
    player.playWhenReady = active
    DisposableEffect(player) { onDispose { player.release() } }
    AndroidView({ android.view.TextureView(it).also { v -> player.setVideoTextureView(v) } }, Modifier.fillMaxWidth().aspectRatio(0.75f))
}
