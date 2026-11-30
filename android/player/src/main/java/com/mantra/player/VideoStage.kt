package com.mantra.player

import android.content.Context
import android.view.TextureView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer

/**
 * Layer (b): the instrument as video, used only when its clips are in the instrument's assets: idle_loop.mp4 loops,
 * and a strike plays strike_N.mp4 over it from the start, then hands back to the loop. The clips have the photo's
 * framing, so the hit regions and the procedural shimmer stay where they are.
 */
class VideoStage private constructor(c: Context, spec: InstrumentSpec) {
    private val idle = ExoPlayer.Builder(c).build().apply {
        setMediaItem(MediaItem.fromUri("asset:///${spec.idleClip}")); repeatMode = Player.REPEAT_MODE_ONE
        volume = 0f; prepare(); playWhenReady = true
    }
    private val strikes = spec.bells.map { b ->
        if (InstrumentSpec.assetExists(c, b.clip)) ExoPlayer.Builder(c).build().apply {
            setMediaItem(MediaItem.fromUri("asset:///${b.clip}")); volume = 0f; prepare()
        } else null
    }
    private var showing by mutableIntStateOf(-1)

    init {
        strikes.forEachIndexed { i, p ->
            p?.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_ENDED && showing == i) showing = -1
                }
            })
        }
    }

    fun strike(i: Int) {
        val p = strikes.getOrNull(i) ?: return
        p.seekTo(0); p.playWhenReady = true
        showing = i
    }

    @Composable
    fun Surface(r: Rect) {
        val d = LocalDensity.current
        val sz = Modifier.offset { IntOffset(r.left.toInt(), r.top.toInt()) }
            .size(with(d) { r.width.toDp() }, with(d) { r.height.toDp() })
        Box(sz) {
            AndroidView({ TextureView(it).also { v -> idle.setVideoTextureView(v) } }, Modifier.matchParentSize())
            strikes.forEachIndexed { i, p ->
                if (p != null) AndroidView({ TextureView(it).also { v -> p.setVideoTextureView(v) } },
                    Modifier.matchParentSize().alpha(if (showing == i) 1f else 0f))
            }
        }
    }

    fun release() { idle.release(); strikes.forEach { it?.release() } }

    companion object {
        /** the video stage, or null when the instrument has no idle clip in its assets (then the photo is used) */
        fun create(c: Context, spec: InstrumentSpec): VideoStage? =
            if (InstrumentSpec.assetExists(c, spec.idleClip)) VideoStage(c, spec) else null
    }
}
