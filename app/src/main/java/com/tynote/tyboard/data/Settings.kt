package com.tynote.tyboard.data

import android.content.Context
import android.content.SharedPreferences
import androidx.preference.PreferenceManager

/** Typed access to the default SharedPreferences, with defaults taken from [SettingsRegistry]. */
class Settings private constructor(val context: Context, val sp: SharedPreferences) {

    fun bool(key: String): Boolean {
        val def = SettingsRegistry.byKey[key]?.defBool ?: false
        return sp.getBoolean(key, def)
    }

    fun bool(key: String, def: Boolean): Boolean = sp.getBoolean(key, def)

    fun int(key: String): Int {
        val def = SettingsRegistry.byKey[key]?.defInt ?: 0
        return try {
            sp.getInt(key, def)
        } catch (e: ClassCastException) {
            def
        }
    }

    fun int(key: String, def: Int): Int = try {
        sp.getInt(key, def)
    } catch (e: ClassCastException) {
        def
    }

    /** API keys live in the encrypted store, never in the plain preferences file. */
    private fun isSecret(key: String) = key in SECRET_KEYS

    private fun secure(): SharedPreferences = SecureStore.get(context)

    fun str(key: String): String {
        val def = SettingsRegistry.byKey[key]?.defStr ?: ""
        return str(key, def)
    }

    fun str(key: String, def: String): String {
        if (!isSecret(key)) return sp.getString(key, def) ?: def
        val enc = secure()
        enc.getString(key, null)?.let { return it }
        // One-time migration of a key saved in plain preferences by an older version.
        val legacy = sp.getString(key, null)
        if (legacy != null) {
            enc.edit().putString(key, legacy).apply()
            sp.edit().remove(key).apply()
            return legacy
        }
        return def
    }

    fun putBool(key: String, v: Boolean) = sp.edit().putBoolean(key, v).apply()
    fun putInt(key: String, v: Int) = sp.edit().putInt(key, v).apply()
    fun putStr(key: String, v: String) {
        if (isSecret(key)) {
            secure().edit().putString(key, v).apply()
            sp.edit().remove(key).apply()
        } else sp.edit().putString(key, v).apply()
    }

    fun remove(key: String) {
        sp.edit().remove(key).apply()
        if (isSecret(key)) secure().edit().remove(key).apply()
    }

    fun csv(key: String, def: String): List<String> =
        str(key, def).split(",").map { it.trim() }.filter { it.isNotEmpty() }

    /** Push a value to the front of a bounded, de-duplicated CSV list (recents). */
    fun pushRecent(key: String, value: String, max: Int = 6) {
        val list = csv(key, "").toMutableList()
        list.remove(value)
        list.add(0, value)
        putStr(key, list.take(max).joinToString(","))
    }

    /** Restores every setting to its default (personal data such as the dictionary is not touched). */
    fun resetAll() {
        val e = sp.edit()
        for (k in sp.all.keys.toList()) e.remove(k)
        e.apply()
        for (k in SECRET_KEYS) secure().edit().remove(k).apply()
        com.tynote.tyboard.ime.BackgroundImage.delete(context)
    }

    val incognito: Boolean get() = bool(K.INCOGNITO)

    fun register(l: SharedPreferences.OnSharedPreferenceChangeListener) = sp.registerOnSharedPreferenceChangeListener(l)
    fun unregister(l: SharedPreferences.OnSharedPreferenceChangeListener) = sp.unregisterOnSharedPreferenceChangeListener(l)

    companion object {
        @Volatile
        private var instance: Settings? = null

        fun get(context: Context): Settings {
            val app = context.applicationContext
            return instance ?: synchronized(this) {
                instance ?: Settings(app, PreferenceManager.getDefaultSharedPreferences(app)).also {
                    instance = it
                    try {
                        com.tynote.tyboard.store.PackStore.load(app)
                    } catch (e: Exception) {
                    }
                }
            }
        }

        val SECRET_KEYS = setOf(K.GIPHY_KEY, K.TR_LIBRE_KEY)

        const val DEFAULT_TOOLBAR = "clipboard,translate,settings,voice"
    }
}
