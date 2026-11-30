package com.mantra.theme

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v21: what HELP names under a finger, and that every control has its words */
class HelpTargetsTest {
    @Test fun theSmallestControlUnderTheFinger() {
        val t = HelpTargets()
        t.put("row", HelpKey.TAKE, Rect(0f, 0f, 100f, 50f))
        t.put("play", HelpKey.TAKE_PLAY, Rect(10f, 10f, 30f, 30f))
        assertEquals(HelpKey.TAKE_PLAY, t.find(Offset(20f, 20f)))
        assertEquals(HelpKey.TAKE, t.find(Offset(60f, 20f)))
        assertNull(t.find(Offset(200f, 20f)))
        t.remove("play"); assertEquals(HelpKey.TAKE, t.find(Offset(20f, 20f)))
    }

    @Test fun aViewerOverThePageWinsAndADrawingNamesItsParts() {
        val t = HelpTargets()
        t.put("record", HelpKey.RECORD, Rect(0f, 0f, 20f, 20f))
        t.put("viewer", HelpKey.GALLERY_PICTURE, Rect(0f, 0f, 500f, 500f), layer = 1)
        assertEquals(HelpKey.GALLERY_PICTURE, t.find(Offset(5f, 5f)))
        t.remove("viewer")
        t.put("stage", HelpKey.HAND_BETWEEN, Rect(0f, 100f, 400f, 500f)) { p -> if (p.x < 100f) HelpKey.BELL_LEFT else HelpKey.HAND_BETWEEN }
        assertEquals(HelpKey.BELL_LEFT, t.find(Offset(50f, 300f)))
        assertEquals(HelpKey.HAND_BETWEEN, t.find(Offset(300f, 300f)))
    }

    @Test fun everyControlHasItsWords() {
        for (k in HelpKey.entries) assertTrue(k.name, k.title.isNotBlank() && k.text.length > 15)
    }
}
