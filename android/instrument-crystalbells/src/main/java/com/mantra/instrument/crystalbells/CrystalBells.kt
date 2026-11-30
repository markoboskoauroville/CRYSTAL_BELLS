package com.mantra.instrument.crystalbells

import android.content.Context
import com.mantra.player.InstrumentSpec

/**
 * Crystal Bells / Euphony System by Alan Tower (the Euphony Trio, three bells on a wooden bar), for The Resonance
 * Group. Everything about it is data in assets/crystalbells/: instrument.json, instrument.jpg, sounds/, clips/.
 */
object CrystalBells {
    const val SPEC = "crystalbells/instrument.json"
    fun spec(c: Context): InstrumentSpec = InstrumentSpec.load(c, SPEC)
}
