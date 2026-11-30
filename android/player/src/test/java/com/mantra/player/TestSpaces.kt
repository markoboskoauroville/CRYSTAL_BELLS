package com.mantra.player

import java.io.File

/** v24: the tests read the spaces straight from the player's assets (Gradle runs them in the module's folder) */
object TestSpaces {
    fun init() {
        Spaces.init { name -> File("src/main/assets/player/spaces/$name").readBytes() }
        check(Spaces.available) { "the native convolver for the tests is missing (the workflow builds it into native-host/)" }
    }
}
