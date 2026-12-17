package com.aiagent.os.data

import android.content.Context

class AgentPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("ai_agent_prefs", Context.MODE_PRIVATE)

    var apiKey: String
        get() = prefs.getString("gemini_api_key", "") ?: ""
        set(value) = prefs.edit().putString("gemini_api_key", value.trim()).apply()

    var speechLanguage: String
        get() = prefs.getString("speech_language", "ar-IQ") ?: "ar-IQ"
        set(value) = prefs.edit().putString("speech_language", value).apply()

    var modelName: String
        get() = prefs.getString("gemini_model", "gemini-2.5-flash") ?: "gemini-2.5-flash"
        set(value) = prefs.edit().putString("gemini_model", value).apply()
}
