package com.mantra.theme

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier

/**
 * HELP, THE ONE PLACE FOR EVERY TEXT (v16). Each control of the app has one entry here; a control cannot be made
 * clickable through [control] without naming one. While the H key in the bottom bar is on, a press on any control shows
 * its entry instead of doing what the control does.
 */
enum class HelpKey(val title: String, val text: String) {
    // the bottom bar
    HELP("HELP IS ON", "Press anything to read what it does. Nothing is played, changed or moved meanwhile. Only H leaves help."),
    TAB_PLAY("PLAY", "The instrument. Here you play the three bells and record your playing."),
    TAB_PLAYER("PLAYER", "All your recordings. Listen to them, rename them, share them or delete them."),
    TAB_ANALYZE("ANALYZE", "Turns the screen over, like a coin, to show what is sounding: bells and recordings. Press again to turn it back."),
    TAB_VIDEOS("VIDEOS", "Films of The Resonance Group. They play from YouTube and need the internet."),
    TAB_ABOUT("ABOUT", "The Resonance Group, Alan Tower, the instrument and the links."),

    // PLAY
    RECORD("RECORD", "Press to start recording your playing, press again to stop; the dot is red while it records. It keeps the bells exactly as they sounded, not the room. The recording goes to PLAYER."),
    STOP_SOUND("S · STOP SOUND", "Like three hands laid on the glass: every bell and its echo fade away naturally in about a second and a half, while a ripple goes out from S and comes back into it. Strike again whenever you like."),
    FULL_SCREEN("F · FULL SCREEN", "Hides the status bar and the navigation bar of Android, so only Crystal Bells is on the screen. Swipe from the edge to see them for a moment. Press F again to bring them back."),
    BELL_LEFT("LEFT BELL", "The lowest of the three. Tap to strike it: the middle is the fullest, high or low and left or right change its colour. Keep your finger on it to stop its ring."),
    BELL_TOP("TOP BELL", "The middle voice. Tap to strike it: the middle is the fullest, high or low and left or right change its colour. Keep your finger on it to stop its ring."),
    BELL_RIGHT("RIGHT BELL", "The highest of the three. Tap to strike it: the middle is the fullest, high or low and left or right change its colour. Keep your finger on it to stop its ring."),
    HAND_BETWEEN("YOUR HAND", "Touch anywhere between or around the bells and a hand of light moves there, changing the sound of the nearest bells. Tap for a gentle wave, or hold and move."),
    INSTRUMENT("INSTRUMENT", "Pictures of the instrument, from its maker."),
    MALLET("MALLET", "How much of the mallet's knock you hear: off, soft, medium or original. The bell itself does not change."),
    HAND("HAND", "How strongly your hand between the bells changes them. 1 is as measured on the real bells; 2 to 5 are stronger."),
    RING("RING", "How long the bells ring: short, natural (as measured) or long."),
    TONE("TONE", "Where the mallet meets the bell: dark (lower), natural or bright (higher)."),
    BEAT("BEAT", "The slow breathing of each bell's double tone: calm, natural or deep."),
    SPACE("SPACE", "The place around the bells: dry (the bells alone) or a real place, measured there: a mausoleum, cathedrals, a chapel, Neolithic chambers, a cave, a mine. Tap to choose the place; its settings (level, pre-delay, length, colour) are under SETTINGS at the bottom of that list. Hold SPACE to hear the bells without the place: a white outline shows it is bypassed, and the place comes back when you let go."),
    WAVES("WAVES · INTERFERENCE", "How the sound is drawn. The waves of the bells meet and add: crest on crest is brighter, crest on trough goes dark (interference). NORMAL: circles from each bell. CYMATIC: the shapes water would make in each bell, from its own vibrations. Strength, beating and fading are the model's; sizes and speeds are enlarged and slowed for the eye."),
    RESET("RESET", "Puts all six sound controls back to their natural settings."),

    // SPACE's two sheets: the places (a tap on SPACE) and the place's settings (a long press)
    SPACE_CHOICE("A PLACE", "Tap to hear the bells in this place. Each is a real recording of how the place answers a sound (an impulse response), from the OpenAIR library."),
    SPACE_SETTINGS("SETTINGS", "Opens the settings of the space: level, pre-delay, length and colour."),
    SPACE_LEVEL("LEVEL", "How loud the space is beside the bells themselves. Minus and plus change it."),
    SPACE_PREDELAY("PRE-DELAY", "How long the space waits before it answers: 0 is close to the walls, more feels further away."),
    SPACE_LENGTH("LENGTH", "How much of the place's own echo is kept: full, three quarters, half or a quarter."),
    SPACE_COLOUR("COLOUR", "Warm takes the highs out of the echo, airy brings them forward, natural leaves it as measured."),
    SPACE_RESET("RESET THE SPACE", "Puts level, pre-delay, length and colour back to their natural settings. The place stays."),
    SPACE_CLOSE("CLOSE", "Closes this sheet."),

    // PLAYER
    TAKE("RECORDING", "One recording of your playing, with its name and its length."),
    TAKE_PLAY("PLAY OR STOP", "Plays this recording, or stops it. Press ANALYZE while it plays to see its sound."),
    TAKE_RENAME("RENAME", "Gives this recording a new name."),
    TAKE_SHARE("SHARE", "Sends this recording as a sound file to another app or person."),
    TAKE_DELETE("DELETE", "Removes this recording from the phone. You are asked first."),

    // ANALYZE, the other side of the coin
    STRIKE("STRIKE", "Strikes this bell from here, so you can watch its sound."),
    SPECTRUM_TAB("SPECTRUM", "Shows which pitches are sounding right now, low on the left, high on the right."),
    SPECTROGRAM_TAB("SPECTROGRAM", "Shows the sound over the last seconds: time runs sideways, pitch upwards, brighter is louder."),
    LEVELS_TAB("LEVELS", "Shows how loud the signal is on the left and right channel."),
    LOUDNESS_TAB("LOUDNESS", "Shows the loudness as the ear hears it, now and over time."),
    SPECTRUM_GRAPH("SPECTRUM PICTURE", "Touch it to read the pitch and the level under your finger."),
    SPECTROGRAM_GRAPH("SPECTROGRAM PICTURE", "Touch it to read how long ago and which pitch is under your finger."),
    LEVELS_GRAPH("LEVEL BARS", "Peak, average (RMS) and true peak, left and right. Amber means close to the limit. Touch to read a value."),
    LOUDNESS_GRAPH("LOUDNESS HISTORY", "The last 60 seconds of loudness. Touch to read a moment."),
    PIANO("PIANO", "The green key is the note sounding now. Press a key to hear a pure tone of that note; press it again to stop."),
    TAKE_STOP("STOP THE RECORDING", "Stops the recording that is playing."),

    // pictures, films, links
    GALLERY_PICTURE("PICTURE", "Swipe for the next picture. Pinch to look closer."),
    GALLERY_CLOSE("CLOSE", "Closes the pictures."),
    GALLERY_THUMB("PICTURE", "Opens this picture of the instrument large."),
    VIDEO("FILM", "Plays this film from YouTube. It needs the internet."),
    VIDEO_CLOSE("CLOSE", "Closes the film and its small browser; the bells come back."),
    // v26: the film's small browser (the Firefox engine)
    FILM_PAGE("THE FILM", "The film from YouTube, in a small browser with the Firefox engine. Tap it to play or pause; the full-screen button of the player turns it sideways."),
    FILM_BACK("BACK", "Goes back to the page before, inside this small browser."),
    FILM_RELOAD("RELOAD", "Loads the page again."),
    FILM_OUTSIDE("OUTSIDE", "Opens the same film in the YouTube app or your own browser."),
    FILM_ADDONS("ADD-ONS", "Firefox add-ons for this small browser: see what is installed, turn each on or off, remove it, or add one (uBlock Origin is offered, never installed by itself)."),
    ADDON_TOGGLE("TURN ON OR OFF", "Turns this add-on on or off. It stays installed."),
    ADDON_REMOVE("REMOVE", "Removes this add-on from the small browser."),
    ADDON_UBLOCK("INSTALL", "Installs the add-on from addons.mozilla.org. Firefox first shows what it asks to do; nothing is installed until you say ADD."),
    ADDON_ADDRESS("ADD-ON ADDRESS", "Paste the address of an add-on's page on addons.mozilla.org (or of its .xpi file), then install it."),
    ADDON_CLOSE("CLOSE OR CANCEL", "Closes the add-ons, or says no to an add-on's question."),
    VERSION("VERSION", "The version of this app. Opens its newest release page."),
    LINK_GROUP_SITE("THE RESONANCE GROUP", "Opens the Group's website in your browser."),
    LINK_RESONANCE("RESONANCEGROUP.US", "Opens this website in your browser."),
    LINK_INNATO("INNATO.US", "Opens this website in your browser."),
    LINK_MAIL("E-MAIL", "Writes an e-mail to The Resonance Group."),
    LINK_SPACE("LINK", "Opens this page in your browser: where the space or the convolution comes from."),
}

/** null: help is off and the controls act. Not null: help is on, and a press reports the control's entry here. */
val LocalHelp = compositionLocalOf<((HelpKey) -> Unit)?> { null }

/**
 * v25: a control with a tap and a hold: [onHold] when the press becomes long, [onRelease] when that finger lifts, slides
 * away or the touch is cancelled (always, so a hold never sticks); a hold never also taps. With help on, both only explain.
 */
@Composable
fun Modifier.holdControl(key: HelpKey, onHold: () -> Unit, onRelease: () -> Unit, onClick: () -> Unit): Modifier {
    val help = LocalHelp.current
    val hold by rememberUpdatedState(onHold); val release by rememberUpdatedState(onRelease); val click by rememberUpdatedState(onClick)
    return helpTarget(key).pointerInput(help) {
        detectTapGestures(
            onPress = { try { tryAwaitRelease() } finally { release() } },
            onLongPress = { if (help != null) help(key) else hold() },
            onTap = { if (help != null) help(key) else click() })
    }
}

/** every control's click: what it does, or (help on) what it says about itself */
@Composable
fun Modifier.control(key: HelpKey, enabled: Boolean = true, onClick: () -> Unit): Modifier {
    val help = LocalHelp.current
    // entered for HELP's sheet, which takes the touches while help is on; a click that arrives another way (an
    // accessibility service) still only explains
    return helpTarget(key).clickable(enabled = enabled || help != null) { if (help != null) help(key) else onClick() }
}
