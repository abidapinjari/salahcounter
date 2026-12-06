package com.namazcounter.platform

import android.content.Context
import android.content.SharedPreferences

actual object AppPreferences {
    private const val PREFS_NAME = "namaz_counter_prefs"
    private val lock = Any()
    @Volatile
    private var prefs: SharedPreferences? = null
    private val memoryFallback = mutableMapOf<String, Any>()

    fun init(context: Context) {
        if (prefs != null) return
        synchronized(lock) {
            if (prefs == null) {
                prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            }
        }
    }

    actual fun getBoolean(key: String, defaultValue: Boolean): Boolean {
        val p = prefs
        if (p != null) {
            return p.getBoolean(key, defaultValue)
        }
        return synchronized(lock) {
            val initialized = prefs
            if (initialized != null) {
                initialized.getBoolean(key, defaultValue)
            } else {
                (memoryFallback[key] as? Boolean) ?: defaultValue
            }
        }
    }

    actual fun setBoolean(key: String, value: Boolean) {
        val p = prefs
        if (p != null) {
            p.edit().putBoolean(key, value).apply()
            return
        }
        synchronized(lock) {
            val initialized = prefs
            if (initialized != null) {
                initialized.edit().putBoolean(key, value).apply()
            } else {
                memoryFallback[key] = value
            }
        }
    }

    actual fun getString(key: String, defaultValue: String): String {
        val p = prefs
        if (p != null) {
            return p.getString(key, defaultValue) ?: defaultValue
        }
        return synchronized(lock) {
            val initialized = prefs
            if (initialized != null) {
                initialized.getString(key, defaultValue) ?: defaultValue
            } else {
                (memoryFallback[key] as? String) ?: defaultValue
            }
        }
    }

    actual fun setString(key: String, value: String) {
        val p = prefs
        if (p != null) {
            p.edit().putString(key, value).apply()
            return
        }
        synchronized(lock) {
            val initialized = prefs
            if (initialized != null) {
                initialized.edit().putString(key, value).apply()
            } else {
                memoryFallback[key] = value
            }
        }
    }
}
