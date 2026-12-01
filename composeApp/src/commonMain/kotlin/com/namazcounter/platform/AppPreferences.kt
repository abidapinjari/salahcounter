package com.namazcounter.platform

/**
 * Multiplatform persistent preferences interface for storing user settings,
 * onboarding flags, and application state across restarts.
 */
expect object AppPreferences {
    fun getBoolean(key: String, defaultValue: Boolean): Boolean
    fun setBoolean(key: String, value: Boolean)
    fun getString(key: String, defaultValue: String): String
    fun setString(key: String, value: String)
}
