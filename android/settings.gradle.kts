pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // v26: Mozilla GeckoView (the Firefox engine) for the films
        maven { url = uri("https://maven.mozilla.org/maven2/") }
    }
}

rootProject.name = "CrystalBells"
// :analyzer                  the Sound Analyzer, the same in every app of the series (port of Spectral Analyzer (Mantra))
// :player                    the Instrument Player: audio engine, stage, recorder, takes (any instrument)
// :instrument-crystalbells   one instrument, described by data (instrument.json, photo, samples, clips)
include(":app", ":theme", ":analyzer", ":player", ":instrument-crystalbells")
// :theme                     the look of every screen (Space.kt)
