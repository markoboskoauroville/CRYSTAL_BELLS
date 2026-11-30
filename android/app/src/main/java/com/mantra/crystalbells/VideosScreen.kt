package com.mantra.crystalbells

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.mantra.theme.HelpKey
import com.mantra.theme.control
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** One film from the Resonance Group's site (assets brand/videos.json, made from the site). */
data class Film(val title: String, val youtubeId: String, val url: String, val duration: String, val thumbs: List<String>)

fun loadFilms(json: String): List<Film> {
    val t = json.trim()
    val arr = if (t.startsWith("[")) JSONArray(t) else JSONObject(t).optJSONArray("videos") ?: JSONArray()
    return (0 until arr.length()).mapNotNull { i ->
        val o = arr.optJSONObject(i) ?: return@mapNotNull null
        val url = o.optString("watch_url").ifEmpty { o.optString("url") }
        val id = o.optString("video_id").ifEmpty { o.optString("youtubeId") }.ifEmpty {
            Regex("(?:v=|youtu\\.be/|embed/)([A-Za-z0-9_-]{11})").find(url)?.groupValues?.get(1).orEmpty()
        }
        val thumbs = listOf(o.optString("thumbnail_url"), o.optString("thumbnail_alt"), if (id.isNotEmpty()) "https://i.ytimg.com/vi/$id/hqdefault.jpg" else "")
            .filter { it.isNotEmpty() }.distinct()
        Film(o.optString("title"), id, url, o.optString("duration"), thumbs)
    }
}

private val thumbCache = HashMap<String, Bitmap>()

/** VIDEOS: every film from the site, with its picture and title; a tap plays it in the official YouTube player. */
@Composable
fun VideosScreen() {
    val c = LocalContext.current
    val films = remember { runCatching { loadFilms(c.assets.open("brand/videos.json").bufferedReader().readText()) }.getOrDefault(emptyList()) }
    var open by remember { mutableStateOf<Film?>(null) }
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText(open?.title ?: "VIDEOS", Modifier.weight(1f), style = mono(18, SAND, true), maxLines = 2)
            if (open != null) Word("✕", HelpKey.VIDEO_CLOSE) { open = null }
        }
        BasicText("films of The Resonance Group", style = mono(12, GREY))
        val f = open
        if (f != null) {
            // v9: the film plays in its own activity (inside the app's drifting layer the WebView's picture stayed black);
            // v26: that activity is a small Firefox-engine browser (GeckoView, FilmActivity.kt)
            LaunchedEffect(f) {
                c.startActivity(android.content.Intent(c, FilmActivity::class.java).putExtra("id", f.youtubeId).putExtra("title", f.title))
                open = null
            }
        } else if (films.isEmpty()) {
            BasicText("The films arrive with the next version.", Modifier.padding(top = 24.dp), style = mono(13, GREY))
        } else {
            LazyColumn(Modifier.fillMaxSize().padding(top = 10.dp)) {
                items(films) { film ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp).control(HelpKey.VIDEO) { open = film }, verticalAlignment = Alignment.CenterVertically) {
                        Thumb(film, Modifier.width(140.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)))
                        Column(Modifier.padding(start = 12.dp).weight(1f)) {
                            BasicText(film.title, style = mono(13, SAND, true), maxLines = 3)
                            BasicText(film.duration, style = mono(12, GREY))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Thumb(f: Film, modifier: Modifier) {
    var bmp by remember(f) { mutableStateOf(f.thumbs.firstNotNullOfOrNull { thumbCache[it] }) }
    LaunchedEffect(f) {
        if (bmp != null) return@LaunchedEffect
        bmp = withContext(Dispatchers.IO) {
            f.thumbs.firstNotNullOfOrNull { u ->
                runCatching {
                    val con = URL(u).openConnection() as HttpURLConnection
                    con.connectTimeout = 8000; con.readTimeout = 8000
                    if (con.responseCode != 200) null else con.inputStream.use { BitmapFactory.decodeStream(it) }?.also { thumbCache[u] = it }
                }.getOrNull()
            }
        }
    }
    Box(modifier.background(Color(0xFF1A1D22)), contentAlignment = Alignment.Center) {
        val b = bmp
        if (b != null) Image(b.asImageBitmap(), f.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else BasicText("▶", style = mono(18, GREY))
    }
}

/** The official YouTube IFrame player in a WebView: nothing is downloaded. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun YouTube(f: Film, modifier: Modifier) {
    val html = """
        <!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1">
        <style>html,body{margin:0;height:100%;background:#000}iframe{position:absolute;inset:0;width:100%;height:100%;border:0}</style></head>
        <body><iframe src="https://www.youtube.com/embed/${f.youtubeId}?playsinline=1&autoplay=1&rel=0&modestbranding=1"
        allow="autoplay; encrypted-media; picture-in-picture; fullscreen" allowfullscreen
        referrerpolicy="strict-origin-when-cross-origin"></iframe></body></html>
    """.trimIndent()
    var view by remember { mutableStateOf<WebView?>(null) }
    DisposableEffect(f) { onDispose { view?.destroy() } }
    AndroidView({ ctx ->
        WebView(ctx).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            webChromeClient = WebChromeClient()
            setBackgroundColor(android.graphics.Color.BLACK)
            loadDataWithBaseURL("https://com.mantra.crystalbells", html, "text/html", "utf-8", null)
            view = this
        }
    }, modifier.background(Color.Black))
}
