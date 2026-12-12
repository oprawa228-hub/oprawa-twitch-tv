package com.oprawa.twitchhome.settings

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class SettingsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val mutable = MutableStateFlow(SettingsCodec.decode(prefs.all))
    val state = mutable.asStateFlow()

    fun save(value: AppSettings) {
        val safe = value.normalized()
        prefs.edit {
            SettingsCodec.encode(safe).forEach { (key, stored) ->
                when (stored) {
                    is String -> putString(key, stored)
                    is Int -> putInt(key, stored)
                    is Float -> putFloat(key, stored)
                    is Boolean -> putBoolean(key, stored)
                    else -> error("Unsupported settings value")
                }
            }
        }
        mutable.value = safe
    }
}
