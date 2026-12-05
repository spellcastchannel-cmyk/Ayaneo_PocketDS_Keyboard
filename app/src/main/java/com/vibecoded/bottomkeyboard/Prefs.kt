package com.vibecoded.bottomkeyboard

import android.content.Context

/** Tiny SharedPreferences wrapper. The service and the settings screen share one process. */
class Prefs(context: Context) {

    private val sp = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** [TARGET_AUTO], [TARGET_INLINE], or a display id as a string. */
    var targetDisplay: String
        get() = sp.getString(KEY_TARGET, TARGET_AUTO) ?: TARGET_AUTO
        set(value) = sp.edit().putString(KEY_TARGET, value).apply()

    /** "system", "light" or "dark". */
    var theme: String
        get() = sp.getString(KEY_THEME, THEME_SYSTEM) ?: THEME_SYSTEM
        set(value) = sp.edit().putString(KEY_THEME, value).apply()

    var haptics: Boolean
        get() = sp.getBoolean(KEY_HAPTICS, true)
        set(value) = sp.edit().putBoolean(KEY_HAPTICS, value).apply()

    var keyPreview: Boolean
        get() = sp.getBoolean(KEY_PREVIEW, true)
        set(value) = sp.edit().putBoolean(KEY_PREVIEW, value).apply()

    /** Keyboard height (percent of screen) when it has to share a screen with the app. */
    var inlineHeightPercent: Int
        get() = sp.getInt(KEY_INLINE_HEIGHT, 35)
        set(value) = sp.edit().putInt(KEY_INLINE_HEIGHT, value).apply()

    /** Human-readable note from the service about what it last did; shown in settings. */
    var status: String
        get() = sp.getString(KEY_STATUS, "Keyboard hasn't been shown yet.") ?: ""
        set(value) = sp.edit().putString(KEY_STATUS, value).apply()

    companion object {
        const val TARGET_AUTO = "auto"
        const val TARGET_INLINE = "inline"
        const val THEME_SYSTEM = "system"
        const val THEME_LIGHT = "light"
        const val THEME_DARK = "dark"

        private const val FILE = "bottom_keyboard"
        private const val KEY_TARGET = "target_display"
        private const val KEY_THEME = "theme"
        private const val KEY_HAPTICS = "haptics"
        private const val KEY_PREVIEW = "key_preview"
        private const val KEY_INLINE_HEIGHT = "inline_height"
        private const val KEY_STATUS = "status"
    }
}
