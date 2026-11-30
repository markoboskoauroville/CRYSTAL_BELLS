package com.mantra.theme

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned

/**
 * WHERE EVERY CONTROL IS (v21). While H is on, one sheet lies over the whole app and takes every touch, so nothing under
 * it can act, whatever kind of touch it is; to say what was pressed it asks here which control lies under the finger.
 * [control] enters every control by itself; something drawn (the instrument, the piano) enters itself with
 * [helpTarget]. A control that is not entered is still blocked: the sheet blocks first and asks afterwards.
 */
class HelpTargets {
    private class Target(var key: HelpKey, var area: Rect, var layer: Int, var at: ((Offset) -> HelpKey)?)
    private val targets = LinkedHashMap<Any, Target>()

    fun put(id: Any, key: HelpKey, area: Rect, layer: Int = 0, at: ((Offset) -> HelpKey)? = null) {
        targets[id] = Target(key, area, layer, at)
    }
    fun remove(id: Any) { targets.remove(id) }

    /** the control at [p]: the highest layer first (a viewer lies over the page), then the smallest area */
    fun find(p: Offset): HelpKey? {
        var best: Target? = null
        for (t in targets.values) {
            if (t.area.width <= 0f || t.area.height <= 0f || !t.area.contains(p)) continue
            val b = best
            if (b == null || t.layer > b.layer || (t.layer == b.layer && t.area.width * t.area.height < b.area.width * b.area.height)) best = t
        }
        val b = best ?: return null
        return b.at?.invoke(p - b.area.topLeft) ?: b.key
    }
}

val LocalHelpTargets = staticCompositionLocalOf<HelpTargets?> { null }
/** 1 inside a viewer that covers the page */
val LocalHelpLayer = compositionLocalOf { 0 }

/** enters this piece of the screen for HELP; [at] names it by the place inside (the bells on the instrument) */
fun Modifier.helpTarget(key: HelpKey, at: ((Offset) -> HelpKey)? = null): Modifier = composed {
    val targets = LocalHelpTargets.current ?: return@composed Modifier
    val layer = LocalHelpLayer.current
    val id = remember { Any() }
    val place by rememberUpdatedState(at)
    DisposableEffect(id) { onDispose { targets.remove(id) } }
    Modifier.onGloballyPositioned { c ->
        targets.put(id, key, c.boundsInRoot(), layer, if (at == null) null else { p -> place!!.invoke(p) })
    }
}
