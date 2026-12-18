package com.tynote.tyboard.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Encrypted key/value storage (AES-256, key held in the Android Keystore) used for the personal
 * dictionary, text shortcuts and clipboard history. If the keystore is unavailable the store falls
 * back to memory only: private data is never written to disk unencrypted.
 */
object SecureStore {
    private const val FILE = "tyboard_secure"
    private const val TAG = "SecureStore"

    @Volatile
    private var prefs: SharedPreferences? = null

    fun get(context: Context): SharedPreferences {
        prefs?.let { return it }
        synchronized(this) {
            prefs?.let { return it }
            val app = context.applicationContext
            val created: SharedPreferences = try {
                val key = MasterKey.Builder(app)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()
                EncryptedSharedPreferences.create(
                    app,
                    FILE,
                    key,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
                )
            } catch (e: Exception) {
                Log.w(TAG, "Encrypted storage unavailable, using memory only", e)
                MemoryPrefs()
            }
            prefs = created
            return created
        }
    }

    /** Wipes everything held in the secure store. */
    fun clearAll(context: Context) {
        get(context).edit().clear().apply()
    }
}

/** Minimal in-memory SharedPreferences used only if encryption cannot be initialised. */
private class MemoryPrefs : SharedPreferences {
    private val map = HashMap<String, Any?>()

    private fun k(key: String?): String = key ?: ""

    override fun getAll(): MutableMap<String, *> = HashMap(map)
    override fun getString(key: String?, defValue: String?): String? = (map[k(key)] as? String) ?: defValue

    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
        (map[k(key)] as? MutableSet<String>) ?: defValues

    override fun getInt(key: String?, defValue: Int): Int = (map[k(key)] as? Int) ?: defValue
    override fun getLong(key: String?, defValue: Long): Long = (map[k(key)] as? Long) ?: defValue
    override fun getFloat(key: String?, defValue: Float): Float = (map[k(key)] as? Float) ?: defValue
    override fun getBoolean(key: String?, defValue: Boolean): Boolean = (map[k(key)] as? Boolean) ?: defValue
    override fun contains(key: String?): Boolean = map.containsKey(k(key))
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

    override fun edit(): SharedPreferences.Editor = MemoryEditor(map)

    private class MemoryEditor(private val target: HashMap<String, Any?>) : SharedPreferences.Editor {
        private val pending = HashMap<String, Any?>()
        private var wipe = false

        override fun putString(key: String?, value: String?): SharedPreferences.Editor {
            pending[key ?: ""] = value
            return this
        }

        override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor {
            pending[key ?: ""] = values
            return this
        }

        override fun putInt(key: String?, value: Int): SharedPreferences.Editor {
            pending[key ?: ""] = value
            return this
        }

        override fun putLong(key: String?, value: Long): SharedPreferences.Editor {
            pending[key ?: ""] = value
            return this
        }

        override fun putFloat(key: String?, value: Float): SharedPreferences.Editor {
            pending[key ?: ""] = value
            return this
        }

        override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor {
            pending[key ?: ""] = value
            return this
        }

        override fun remove(key: String?): SharedPreferences.Editor {
            pending[key ?: ""] = null
            return this
        }

        override fun clear(): SharedPreferences.Editor {
            wipe = true
            return this
        }

        override fun commit(): Boolean {
            synchronized(target) {
                if (wipe) target.clear()
                for ((key, value) in pending) {
                    if (value == null) target.remove(key) else target[key] = value
                }
            }
            return true
        }

        override fun apply() {
            commit()
        }
    }
}
