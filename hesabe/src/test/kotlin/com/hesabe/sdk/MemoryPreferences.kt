package com.hesabe.sdk

import android.content.SharedPreferences

/**
 * A preferences file that lives in memory, so the pending-payment tests run without a
 * device. Only strings are kept: the SDK stores nothing else.
 */
class MemoryPreferences : SharedPreferences {
    private val values = mutableMapOf<String, String>()

    override fun getString(key: String, defaultValue: String?): String? = values[key] ?: defaultValue

    override fun contains(key: String): Boolean = key in values

    override fun getAll(): Map<String, *> = values.toMap()

    override fun edit(): SharedPreferences.Editor = Editor()

    private inner class Editor : SharedPreferences.Editor {
        private val changes = mutableMapOf<String, String?>()
        private var clears = false

        override fun putString(key: String, value: String?): SharedPreferences.Editor = apply { changes[key] = value }

        override fun remove(key: String): SharedPreferences.Editor = apply { changes[key] = null }

        override fun clear(): SharedPreferences.Editor = apply { clears = true }

        override fun commit(): Boolean {
            if (clears) values.clear()
            for ((key, value) in changes) {
                if (value == null) values.remove(key) else values[key] = value
            }
            return true
        }

        override fun apply() {
            commit()
        }

        override fun putStringSet(key: String, values: Set<String>?) = unsupported()
        override fun putInt(key: String, value: Int) = unsupported()
        override fun putLong(key: String, value: Long) = unsupported()
        override fun putFloat(key: String, value: Float) = unsupported()
        override fun putBoolean(key: String, value: Boolean) = unsupported()
    }

    override fun getStringSet(key: String, defaultValues: Set<String>?) = unsupported()
    override fun getInt(key: String, defaultValue: Int) = unsupported()
    override fun getLong(key: String, defaultValue: Long) = unsupported()
    override fun getFloat(key: String, defaultValue: Float) = unsupported()
    override fun getBoolean(key: String, defaultValue: Boolean) = unsupported()

    override fun registerOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener,
    ) = unsupported()

    override fun unregisterOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener,
    ) = unsupported()

    private fun unsupported(): Nothing = throw UnsupportedOperationException("the SDK stores strings only")
}
