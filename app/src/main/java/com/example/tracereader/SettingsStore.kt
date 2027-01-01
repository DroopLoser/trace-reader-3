package com.example.tracereader

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import kotlin.random.Random

enum class HighlightStyle(val label: String) {
    SOLID("Solid"),
    SOLID_FULL("Solid (opaque)"),
    ROUNDED("Rounded"),
    GRADIENT("Gradient"),
    STRIPES("Stripes"),
    DOTS("Dots"),
    NOISE("Noise"),
    GLOW("Glow"),
    UNDERLINE("Underline")
    
}

class SettingsStore(context: Context) {

    companion object {
        const val PREFS = "trace_reader"
        const val KEY_APPS = "reading_apps"
        const val KEY_STYLE = "highlight_style"
        const val KEY_COLOR = "highlight_color"
        const val KEY_RANDOMIZER = "all_randomizer"
        const val KEY_TAPS = "replay_taps"
        const val KEY_SWIPES = "replay_swipes"
        const val KEY_VIBRATE = "vibrate_on_word"
        const val KEY_SOUND = "sound_on_word"
        const val KEY_SOUND_TYPE = "sound_type"
        const val KEY_VIBRATE_CHANCE = "vibrate_chance"
        const val KEY_SOUND_CHANCE = "sound_chance"
        const val KEY_HIGHLIGHT_ABOVE = "highlight_above"
        const val KEY_BTN_X = "button_x_dp"
        const val KEY_BTN_Y = "button_y_dp"

        val DEFAULT_COLOR: Int = 0xFFFFD23F.toInt()

        val DEFAULT_APPS: Set<String> = setOf(
            "com.android.chrome",
            "com.whatsapp",
            "com.google.android.apps.docs",
            "com.adobe.reader",
            "com.amazon.kindle"
        )

        fun randomHighlightColor(): Int {
            val hue = Random.nextFloat() * 360f
            val saturation = 0.65f + Random.nextFloat() * 0.30f
            val value = 0.90f + Random.nextFloat() * 0.10f
            return Color.HSVToColor(floatArrayOf(hue, saturation, value))
        }
    }

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var style: HighlightStyle
        get() = HighlightStyle.values()
            .firstOrNull { it.name == prefs.getString(KEY_STYLE, null) }
            ?: HighlightStyle.ROUNDED
        set(v) {
            prefs.edit().putString(KEY_STYLE, v.name).apply()
        }

    var highlightColor: Int
        get() = prefs.getInt(KEY_COLOR, DEFAULT_COLOR)
        set(v) {
            prefs.edit().putInt(KEY_COLOR, v).apply()
        }

    var allRandomizer: Boolean
        get() = prefs.getBoolean(KEY_RANDOMIZER, false)
        set(v) {
            prefs.edit().putBoolean(KEY_RANDOMIZER, v).apply()
        }

    var replayTaps: Boolean
        get() = prefs.getBoolean(KEY_TAPS, true)
        set(v) {
            prefs.edit().putBoolean(KEY_TAPS, v).apply()
        }

    var replaySwipes: Boolean
        get() = prefs.getBoolean(KEY_SWIPES, true)
        set(v) {
            prefs.edit().putBoolean(KEY_SWIPES, v).apply()
        }

    var readingApps: Set<String>
        get() = prefs.getStringSet(KEY_APPS, DEFAULT_APPS) ?: DEFAULT_APPS
        set(v) {
            prefs.edit().putStringSet(KEY_APPS, HashSet(v)).apply()
        }

    // Button position in dp (x, y). Null means no saved position yet.
    var buttonPosDp: Pair<Float, Float>?
        get() {
            if (!prefs.contains(KEY_BTN_X) || !prefs.contains(KEY_BTN_Y)) return null
            return Pair(prefs.getFloat(KEY_BTN_X, 0f), prefs.getFloat(KEY_BTN_Y, 0f))
        }
        set(v) {
            val editor = prefs.edit()
            if (v == null) {
                editor.remove(KEY_BTN_X)
                editor.remove(KEY_BTN_Y)
            } else {
                editor.putFloat(KEY_BTN_X, v.first)
                editor.putFloat(KEY_BTN_Y, v.second)
            }
            editor.apply()
        }

    var vibrateOnWord: Boolean
        get() = prefs.getBoolean(KEY_VIBRATE, false)
        set(v) {
            prefs.edit().putBoolean(KEY_VIBRATE, v).apply()
        }

    var soundOnWord: Boolean
        get() = prefs.getBoolean(KEY_SOUND, false)
        set(v) {
            prefs.edit().putBoolean(KEY_SOUND, v).apply()
        }
        var soundType: SoundType
        get() = SoundType.values()
            .firstOrNull { it.name == prefs.getString(KEY_SOUND_TYPE, null) }
            ?: SoundType.WOOD
        set(v) {
            prefs.edit().putString(KEY_SOUND_TYPE, v.name).apply()
        }

    // Percent chance (0 to 100) that a vibration happens on each new word
    var vibrateChance: Int
        get() = prefs.getInt(KEY_VIBRATE_CHANCE, 100)
        set(v) {
            prefs.edit().putInt(KEY_VIBRATE_CHANCE, v).apply()
        }

    // Percent chance (0 to 100) that the sound plays on each new word
    var soundChance: Int
        get() = prefs.getInt(KEY_SOUND_CHANCE, 100)
        set(v) {
            prefs.edit().putInt(KEY_SOUND_CHANCE, v).apply()
        }

        // When on, the word on the line above the finger is highlighted instead of the one under it
    var highlightAbove: Boolean
        get() = prefs.getBoolean(KEY_HIGHLIGHT_ABOVE, false)
        set(v) {
            prefs.edit().putBoolean(KEY_HIGHLIGHT_ABOVE, v).apply()
        }

    fun register(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregister(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }
}
