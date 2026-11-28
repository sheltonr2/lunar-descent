package com.lunardescent.game

import android.content.SharedPreferences

/** Persistent player settings and the high score. */
class Settings(private val prefs: SharedPreferences) {
    var style: VisualStyle =
        VisualStyle.entries[prefs.getInt("style", 0).coerceIn(0, VisualStyle.entries.size - 1)]
    var tilt: Boolean = prefs.getBoolean("tilt", false)
    var sound: Boolean = prefs.getBoolean("sound", true)
    var vibration: Boolean = prefs.getBoolean("vibration", true)
    var scanlines: Boolean = prefs.getBoolean("scanlines", true)
    var highScore: Int = prefs.getInt("highScore", 0)

    fun save() {
        prefs.edit()
            .putInt("style", style.ordinal)
            .putBoolean("tilt", tilt)
            .putBoolean("sound", sound)
            .putBoolean("vibration", vibration)
            .putBoolean("scanlines", scanlines)
            .putInt("highScore", highScore)
            .apply()
    }
}
