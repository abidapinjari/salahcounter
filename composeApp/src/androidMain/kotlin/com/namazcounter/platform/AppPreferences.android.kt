package com.namazcounter.platform

import android.content.Context
import android.content.SharedPreferences

object AppPreferences {
    private const val PREFS_NAME = "namaz_counter_prefs"
    private var prefs: SharedPreferences? = null
    private val memoryFallback = mutableMapOf<String, Any>()

    fun init(context: Context) {
        if (prefs == null) {
            prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }
    }

    fun getBoolean(key: String, defaultValue: Boolean): Boolean {
        val p = prefs
        return if (p != null) {
            p.getBoolean(key, defaultValue)
        } else {
            (memoryFallback[key] as? Boolean) ?: defaultValue
        }
    }

    fun setBoolean(key: String, value: Boolean) {
        val p = prefs
        if (p != null) {
            p.edit().putBoolean(key, value).apply()
        } else {
            memoryFallback[key] = value
        }
    }

    fun getString(key: String, defaultValue: String): String {
        val p = prefs
        return if (p != null) {
            p.getString(key, defaultValue) ?: defaultValue
        } else {
            (memoryFallback[key] as? String) ?: defaultValue
        }
    }

    fun setString(key: String, value: String) {
        val p = prefs
        if (p != null) {
            p.edit().putString(key, value).apply()
        } else {
            memoryFallback[key] = value
        }
    }
}
