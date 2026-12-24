package com.example.yomu.data

import android.content.Context
import android.content.SharedPreferences

class PreferencesManager(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("yomu_prefs", Context.MODE_PRIVATE)

    var isMangaDexEnabled: Boolean
        get() = prefs.getBoolean(KEY_MANGADEX_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_MANGADEX_ENABLED, value).apply()

    var isWeebCentralEnabled: Boolean
        get() = prefs.getBoolean(KEY_WEEBCENTRAL_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_WEEBCENTRAL_ENABLED, value).apply()

    private val _titleLanguageFlow = kotlinx.coroutines.flow.MutableStateFlow(prefs.getString(KEY_TITLE_LANGUAGE, "English") ?: "English")
    val titleLanguageFlow: kotlinx.coroutines.flow.StateFlow<String> = _titleLanguageFlow

    var titleLanguage: String
        get() = prefs.getString(KEY_TITLE_LANGUAGE, "English") ?: "English"
        set(value) {
            prefs.edit().putString(KEY_TITLE_LANGUAGE, value).apply()
            _titleLanguageFlow.value = value
        }

    var showAdultContent: Boolean
        get() = prefs.getBoolean(KEY_SHOW_ADULT_CONTENT, false)
        set(value) = prefs.edit().putBoolean(KEY_SHOW_ADULT_CONTENT, value).apply()

    var areNotificationsEnabled: Boolean
        get() = prefs.getBoolean(KEY_NOTIFICATIONS_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_NOTIFICATIONS_ENABLED, value).apply()

    var areUnreadRemindersEnabled: Boolean
        get() = prefs.getBoolean(KEY_UNREAD_REMINDERS_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_UNREAD_REMINDERS_ENABLED, value).apply()

    var reminderFrequencyHours: Int
        get() = prefs.getInt(KEY_REMINDER_FREQUENCY_HOURS, 4)
        set(value) = prefs.edit().putInt(KEY_REMINDER_FREQUENCY_HOURS, value).apply()

    companion object {
        private const val KEY_MANGADEX_ENABLED = "mangadex_enabled"
        private const val KEY_WEEBCENTRAL_ENABLED = "weebcentral_enabled"
        private const val KEY_TITLE_LANGUAGE = "title_language"
        private const val KEY_SHOW_ADULT_CONTENT = "show_adult_content"
        private const val KEY_NOTIFICATIONS_ENABLED = "notifications_enabled"
        private const val KEY_UNREAD_REMINDERS_ENABLED = "unread_reminders_enabled"
        private const val KEY_REMINDER_FREQUENCY_HOURS = "reminder_frequency_hours"
    }
}
