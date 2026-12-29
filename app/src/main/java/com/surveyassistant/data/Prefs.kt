package com.surveyassistant.data

import android.content.Context

/** Settings only. Survey text is never written here. */
class Prefs(context: Context) {
    private val p = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var backendUrl: String
        get() = p.getString("url", "") ?: ""
        set(v) { p.edit().putString("url", v.trim().trimEnd('/')).apply() }

    var token: String
        get() = p.getString("token", "") ?: ""
        set(v) { p.edit().putString("token", v.trim()).apply() }

    var pauseOnLowOcr: Boolean
        get() = p.getBoolean("lowOcr", true)
        set(v) { p.edit().putBoolean("lowOcr", v).apply() }
}
