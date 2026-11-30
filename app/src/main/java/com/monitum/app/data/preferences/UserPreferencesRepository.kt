package com.monitum.app.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.monitumDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "monitum_user_preferences"
)

enum class TerminologyMode {
    GENERAL,
    LEGAL
}

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK
}

enum class AppLanguage(val tag: String) {
    ZH_CN("zh-CN"),
    EN("en"),
    SYSTEM("")
}

data class UserPreferences(
    val hasCompletedOnboarding: Boolean = false,
    val terminologyMode: TerminologyMode = TerminologyMode.GENERAL,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val useDynamicColor: Boolean = false,
    val appLanguage: AppLanguage = AppLanguage.ZH_CN,
    val dueDateReminderEnabled: Boolean = true,
    val dueDateReminderHour: Int = 9,
    val dueDateReminderMinute: Int = 0,
    val snoozeMinutes: Int = 15,
    val lastQuickAddGroupId: String? = null,
    val lastQuickAddListId: String? = null
)

class UserPreferencesRepository(
    private val dataStore: DataStore<Preferences>
) {
    constructor(context: Context) : this(context.monitumDataStore)

    private object Keys {
        val HAS_COMPLETED_ONBOARDING = booleanPreferencesKey("has_completed_onboarding")
        val TERMINOLOGY_MODE = stringPreferencesKey("terminology_mode")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val USE_DYNAMIC_COLOR = booleanPreferencesKey("use_dynamic_color")
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val DUE_DATE_REMINDER_ENABLED = booleanPreferencesKey("due_date_reminder_enabled")
        val DUE_DATE_REMINDER_HOUR = intPreferencesKey("due_date_reminder_hour")
        val DUE_DATE_REMINDER_MINUTE = intPreferencesKey("due_date_reminder_minute")
        val SNOOZE_MINUTES = intPreferencesKey("snooze_minutes")
        val LAST_QUICK_ADD_GROUP_ID = stringPreferencesKey("last_quick_add_group_id")
        val LAST_QUICK_ADD_LIST_ID = stringPreferencesKey("last_quick_add_list_id")
    }

    val preferences: Flow<UserPreferences> = dataStore.data.map { prefs ->
        UserPreferences(
            hasCompletedOnboarding = prefs[Keys.HAS_COMPLETED_ONBOARDING] ?: false,
            terminologyMode = prefs[Keys.TERMINOLOGY_MODE]
                ?.let { runCatching { TerminologyMode.valueOf(it) }.getOrNull() }
                ?: TerminologyMode.GENERAL,
            themeMode = prefs[Keys.THEME_MODE]
                ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                ?: ThemeMode.SYSTEM,
            useDynamicColor = prefs[Keys.USE_DYNAMIC_COLOR] ?: false,
            appLanguage = prefs[Keys.APP_LANGUAGE]
                ?.let { runCatching { AppLanguage.valueOf(it) }.getOrNull() }
                ?: AppLanguage.ZH_CN,
            dueDateReminderEnabled = prefs[Keys.DUE_DATE_REMINDER_ENABLED] ?: true,
            dueDateReminderHour = (prefs[Keys.DUE_DATE_REMINDER_HOUR] ?: 9).coerceIn(0, 23),
            dueDateReminderMinute = (prefs[Keys.DUE_DATE_REMINDER_MINUTE] ?: 0).coerceIn(0, 59),
            snoozeMinutes = prefs[Keys.SNOOZE_MINUTES] ?: 15,
            lastQuickAddGroupId = prefs[Keys.LAST_QUICK_ADD_GROUP_ID],
            lastQuickAddListId = prefs[Keys.LAST_QUICK_ADD_LIST_ID]
        )
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        dataStore.edit { it[Keys.HAS_COMPLETED_ONBOARDING] = completed }
    }

    suspend fun setTerminologyMode(mode: TerminologyMode) {
        dataStore.edit { it[Keys.TERMINOLOGY_MODE] = mode.name }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setUseDynamicColor(enabled: Boolean) {
        dataStore.edit { it[Keys.USE_DYNAMIC_COLOR] = enabled }
    }

    suspend fun setAppLanguage(language: AppLanguage) {
        dataStore.edit { it[Keys.APP_LANGUAGE] = language.name }
    }

    suspend fun setDueDateReminder(enabled: Boolean, hour: Int, minute: Int) {
        dataStore.edit {
            it[Keys.DUE_DATE_REMINDER_ENABLED] = enabled
            it[Keys.DUE_DATE_REMINDER_HOUR] = hour.coerceIn(0, 23)
            it[Keys.DUE_DATE_REMINDER_MINUTE] = minute.coerceIn(0, 59)
        }
    }

    suspend fun setSnoozeMinutes(minutes: Int) {
        dataStore.edit { it[Keys.SNOOZE_MINUTES] = minutes.coerceIn(5, 180) }
    }

    suspend fun setLastQuickAddDestination(groupId: String, listId: String) {
        dataStore.edit {
            it[Keys.LAST_QUICK_ADD_GROUP_ID] = groupId
            it[Keys.LAST_QUICK_ADD_LIST_ID] = listId
        }
    }
}
