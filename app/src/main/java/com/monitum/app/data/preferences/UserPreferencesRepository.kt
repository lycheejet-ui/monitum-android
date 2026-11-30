package com.monitum.app.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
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

enum class ColorThemePalette {
    SAGE_FOCUS,
    MIST_SLATE,
    MINERAL_STONE,
    DUSTY_MAUVE,
    GRAPHITE
}

enum class AppLanguage(val tag: String) {
    ZH_CN("zh-CN"),
    EN("en"),
    SYSTEM("")
}

enum class DriveAuthState {
    ACCOUNT_NOT_SELECTED,
    AUTH_CANCELED,
    DRIVE_AUTH_PENDING,
    DRIVE_AUTH_CANCELED,
    DRIVE_AUTH_DENIED,
    AUTHORIZED,
    TOKEN_EXPIRED,
    AUTH_REVOKED,
    NETWORK_UNAVAILABLE,
    DRIVE_API_UNAVAILABLE
}

enum class DriveBackupStatus {
    NEVER_BACKED_UP,
    IN_PROGRESS,
    SUCCESS,
    FAILED,
    ACCOUNT_DISCONNECTED
}

enum class DriveBackupFrequency {
    DAILY,
    WEEKLY
}

enum class AppLockTimeout(
    val millis: Long,
    val labelZh: String,
    val labelEn: String
) {
    IMMEDIATE(0L, "立即锁定", "Immediately"),
    ONE_MINUTE(60_000L, "1 分钟", "1 minute"),
    FIVE_MINUTES(300_000L, "5 分钟", "5 minutes"),
    FIFTEEN_MINUTES(900_000L, "15 分钟", "15 minutes"),
    THIRTY_MINUTES(1_800_000L, "30 分钟", "30 minutes")
}

data class UserPreferences(
    val hasCompletedOnboarding: Boolean = false,
    val terminologyMode: TerminologyMode = TerminologyMode.GENERAL,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val colorTheme: ColorThemePalette = ColorThemePalette.SAGE_FOCUS,
    val useDynamicColor: Boolean = false,
    val appLanguage: AppLanguage = AppLanguage.ZH_CN,
    val dueDateReminderEnabled: Boolean = true,
    val dueDateReminderHour: Int = 9,
    val dueDateReminderMinute: Int = 0,
    val snoozeMinutes: Int = 15,
    val lastQuickAddGroupId: String? = null,
    val lastQuickAddListId: String? = null,
    val driveAccountEmail: String? = null,
    val driveBackupFolderId: String? = null,
    val driveAuthState: DriveAuthState = DriveAuthState.ACCOUNT_NOT_SELECTED,
    val driveAuthDetail: String? = null,
    val driveBackupStatus: DriveBackupStatus = DriveBackupStatus.NEVER_BACKED_UP,
    val driveLastBackupAt: Long? = null,
    val driveLastError: String? = null,
    val driveAutoBackupEnabled: Boolean = false,
    val driveAutoBackupFrequency: DriveBackupFrequency = DriveBackupFrequency.DAILY,
    val driveBackupOnLaunch: Boolean = false,
    val driveWifiOnly: Boolean = false,
    val driveRetentionCount: Int = 14,
    // Device-local App Lock & privacy settings — intentionally NEVER exported to cloud backups.
    val appLockEnabled: Boolean = false,
    val appLockOnColdStart: Boolean = true,
    val appLockTimeout: AppLockTimeout = AppLockTimeout.FIVE_MINUTES,
    val appLockFlagSecure: Boolean = false,
    val appLockHideNotificationDetails: Boolean = false,
    val hasSeededDefaultWorkflowTemplate: Boolean = false
)

class UserPreferencesRepository(
    private val dataStore: DataStore<Preferences>
) {
    constructor(context: Context) : this(context.monitumDataStore)

    @Volatile
    var onBackupEligiblePreferenceChanged: (suspend (String) -> Unit)? = null

    private object Keys {
        val HAS_COMPLETED_ONBOARDING = booleanPreferencesKey("has_completed_onboarding")
        val TERMINOLOGY_MODE = stringPreferencesKey("terminology_mode")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val COLOR_THEME = stringPreferencesKey("color_theme")
        val USE_DYNAMIC_COLOR = booleanPreferencesKey("use_dynamic_color")
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val DUE_DATE_REMINDER_ENABLED = booleanPreferencesKey("due_date_reminder_enabled")
        val DUE_DATE_REMINDER_HOUR = intPreferencesKey("due_date_reminder_hour")
        val DUE_DATE_REMINDER_MINUTE = intPreferencesKey("due_date_reminder_minute")
        val SNOOZE_MINUTES = intPreferencesKey("snooze_minutes")
        val LAST_QUICK_ADD_GROUP_ID = stringPreferencesKey("last_quick_add_group_id")
        val LAST_QUICK_ADD_LIST_ID = stringPreferencesKey("last_quick_add_list_id")

        val DRIVE_ACCOUNT_EMAIL = stringPreferencesKey("drive_account_email")
        val DRIVE_BACKUP_FOLDER_ID = stringPreferencesKey("drive_backup_folder_id")
        val DRIVE_AUTH_STATE = stringPreferencesKey("drive_auth_state")
        val DRIVE_AUTH_DETAIL = stringPreferencesKey("drive_auth_detail")
        val DRIVE_BACKUP_STATUS = stringPreferencesKey("drive_backup_status")
        val DRIVE_LAST_BACKUP_AT = longPreferencesKey("drive_last_backup_at")
        val DRIVE_LAST_ERROR = stringPreferencesKey("drive_last_error")
        val DRIVE_AUTO_BACKUP_ENABLED = booleanPreferencesKey("drive_auto_backup_enabled")
        val DRIVE_AUTO_BACKUP_FREQUENCY = stringPreferencesKey("drive_auto_backup_frequency")
        val DRIVE_BACKUP_ON_LAUNCH = booleanPreferencesKey("drive_backup_on_launch")
        val DRIVE_WIFI_ONLY = booleanPreferencesKey("drive_wifi_only")
        val DRIVE_RETENTION_COUNT = intPreferencesKey("drive_retention_count")

        val APP_LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled")
        val APP_LOCK_ON_COLD_START = booleanPreferencesKey("app_lock_on_cold_start")
        val APP_LOCK_TIMEOUT = stringPreferencesKey("app_lock_timeout")
        val APP_LOCK_FLAG_SECURE = booleanPreferencesKey("app_lock_flag_secure")
        val APP_LOCK_HIDE_NOTIFICATION_DETAILS = booleanPreferencesKey("app_lock_hide_notification_details")
        val HAS_SEEDED_DEFAULT_WORKFLOW_TEMPLATE = booleanPreferencesKey("has_seeded_default_workflow_template")
    }

    val preferences: Flow<UserPreferences> = dataStore.data.map { prefs ->
        val email = prefs[Keys.DRIVE_ACCOUNT_EMAIL]
        val defaultAuthState = if (email.isNullOrBlank()) {
            DriveAuthState.ACCOUNT_NOT_SELECTED
        } else {
            DriveAuthState.DRIVE_AUTH_PENDING
        }
        UserPreferences(
            hasCompletedOnboarding = prefs[Keys.HAS_COMPLETED_ONBOARDING] ?: false,
            terminologyMode = prefs[Keys.TERMINOLOGY_MODE]
                ?.let { runCatching { TerminologyMode.valueOf(it) }.getOrNull() }
                ?: TerminologyMode.GENERAL,
            themeMode = prefs[Keys.THEME_MODE]
                ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                ?: ThemeMode.SYSTEM,
            colorTheme = prefs[Keys.COLOR_THEME]
                ?.let { runCatching { ColorThemePalette.valueOf(it) }.getOrNull() }
                ?: ColorThemePalette.SAGE_FOCUS,
            useDynamicColor = prefs[Keys.USE_DYNAMIC_COLOR] ?: false,
            appLanguage = prefs[Keys.APP_LANGUAGE]
                ?.let { runCatching { AppLanguage.valueOf(it) }.getOrNull() }
                ?: AppLanguage.ZH_CN,
            dueDateReminderEnabled = prefs[Keys.DUE_DATE_REMINDER_ENABLED] ?: true,
            dueDateReminderHour = (prefs[Keys.DUE_DATE_REMINDER_HOUR] ?: 9).coerceIn(0, 23),
            dueDateReminderMinute = (prefs[Keys.DUE_DATE_REMINDER_MINUTE] ?: 0).coerceIn(0, 59),
            snoozeMinutes = prefs[Keys.SNOOZE_MINUTES] ?: 15,
            lastQuickAddGroupId = prefs[Keys.LAST_QUICK_ADD_GROUP_ID],
            lastQuickAddListId = prefs[Keys.LAST_QUICK_ADD_LIST_ID],
            driveAccountEmail = email,
            driveBackupFolderId = prefs[Keys.DRIVE_BACKUP_FOLDER_ID],
            driveAuthState = prefs[Keys.DRIVE_AUTH_STATE]
                ?.let { runCatching { DriveAuthState.valueOf(it) }.getOrNull() }
                ?: defaultAuthState,
            driveAuthDetail = prefs[Keys.DRIVE_AUTH_DETAIL],
            driveBackupStatus = prefs[Keys.DRIVE_BACKUP_STATUS]
                ?.let { runCatching { DriveBackupStatus.valueOf(it) }.getOrNull() }
                ?: if (email.isNullOrBlank()) {
                    DriveBackupStatus.ACCOUNT_DISCONNECTED
                } else {
                    DriveBackupStatus.NEVER_BACKED_UP
                },
            driveLastBackupAt = prefs[Keys.DRIVE_LAST_BACKUP_AT],
            driveLastError = prefs[Keys.DRIVE_LAST_ERROR],
            driveAutoBackupEnabled = prefs[Keys.DRIVE_AUTO_BACKUP_ENABLED] ?: false,
            driveAutoBackupFrequency = prefs[Keys.DRIVE_AUTO_BACKUP_FREQUENCY]
                ?.let { runCatching { DriveBackupFrequency.valueOf(it) }.getOrNull() }
                ?: DriveBackupFrequency.DAILY,
            driveBackupOnLaunch = prefs[Keys.DRIVE_BACKUP_ON_LAUNCH] ?: false,
            driveWifiOnly = prefs[Keys.DRIVE_WIFI_ONLY] ?: false,
            driveRetentionCount = (prefs[Keys.DRIVE_RETENTION_COUNT] ?: 14).coerceIn(1, 50),
            appLockEnabled = prefs[Keys.APP_LOCK_ENABLED] ?: false,
            appLockOnColdStart = prefs[Keys.APP_LOCK_ON_COLD_START] ?: true,
            appLockTimeout = prefs[Keys.APP_LOCK_TIMEOUT]
                ?.let { runCatching { AppLockTimeout.valueOf(it) }.getOrNull() }
                ?: AppLockTimeout.FIVE_MINUTES,
            appLockFlagSecure = prefs[Keys.APP_LOCK_FLAG_SECURE] ?: false,
            appLockHideNotificationDetails = prefs[Keys.APP_LOCK_HIDE_NOTIFICATION_DETAILS] ?: false,
            hasSeededDefaultWorkflowTemplate = prefs[Keys.HAS_SEEDED_DEFAULT_WORKFLOW_TEMPLATE] ?: false
        )
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        dataStore.edit { it[Keys.HAS_COMPLETED_ONBOARDING] = completed }
    }

    suspend fun setHasSeededDefaultWorkflowTemplate(seeded: Boolean) {
        dataStore.edit { it[Keys.HAS_SEEDED_DEFAULT_WORKFLOW_TEMPLATE] = seeded }
    }

    suspend fun setTerminologyMode(mode: TerminologyMode, notifyBackup: Boolean = true) {
        val prev = preferences.first().terminologyMode
        dataStore.edit { it[Keys.TERMINOLOGY_MODE] = mode.name }
        if (notifyBackup && prev != mode) {
            onBackupEligiblePreferenceChanged?.invoke("terminology_mode")
        }
    }

    suspend fun setThemeMode(mode: ThemeMode, notifyBackup: Boolean = true) {
        val prev = preferences.first().themeMode
        dataStore.edit { it[Keys.THEME_MODE] = mode.name }
        if (notifyBackup && prev != mode) {
            onBackupEligiblePreferenceChanged?.invoke("theme_mode")
        }
    }

    suspend fun setColorTheme(palette: ColorThemePalette, notifyBackup: Boolean = true) {
        val prev = preferences.first().colorTheme
        dataStore.edit { it[Keys.COLOR_THEME] = palette.name }
        if (notifyBackup && prev != palette) {
            onBackupEligiblePreferenceChanged?.invoke("color_theme")
        }
    }

    suspend fun applyColorTheme(palette: ColorThemePalette, notifyBackup: Boolean = true) {
        val current = preferences.first()
        dataStore.edit {
            it[Keys.COLOR_THEME] = palette.name
            it[Keys.USE_DYNAMIC_COLOR] = false
        }
        if (notifyBackup && (current.colorTheme != palette || current.useDynamicColor)) {
            onBackupEligiblePreferenceChanged?.invoke("apply_color_theme")
        }
    }

    suspend fun setUseDynamicColor(enabled: Boolean, notifyBackup: Boolean = true) {
        val prev = preferences.first().useDynamicColor
        dataStore.edit { it[Keys.USE_DYNAMIC_COLOR] = enabled }
        if (notifyBackup && prev != enabled) {
            onBackupEligiblePreferenceChanged?.invoke("use_dynamic_color")
        }
    }

    suspend fun setAppLanguage(language: AppLanguage, notifyBackup: Boolean = true) {
        val prev = preferences.first().appLanguage
        dataStore.edit { it[Keys.APP_LANGUAGE] = language.name }
        if (notifyBackup && prev != language) {
            onBackupEligiblePreferenceChanged?.invoke("app_language")
        }
    }

    suspend fun setDueDateReminder(
        enabled: Boolean,
        hour: Int,
        minute: Int,
        notifyBackup: Boolean = true
    ) {
        val clampedHour = hour.coerceIn(0, 23)
        val clampedMinute = minute.coerceIn(0, 59)
        val prev = preferences.first()
        dataStore.edit {
            it[Keys.DUE_DATE_REMINDER_ENABLED] = enabled
            it[Keys.DUE_DATE_REMINDER_HOUR] = clampedHour
            it[Keys.DUE_DATE_REMINDER_MINUTE] = clampedMinute
        }
        if (notifyBackup && (
                prev.dueDateReminderEnabled != enabled ||
                    prev.dueDateReminderHour != clampedHour ||
                    prev.dueDateReminderMinute != clampedMinute
                )
        ) {
            onBackupEligiblePreferenceChanged?.invoke("due_date_reminder")
        }
    }

    suspend fun setSnoozeMinutes(minutes: Int, notifyBackup: Boolean = true) {
        val clamped = minutes.coerceIn(5, 180)
        val prev = preferences.first().snoozeMinutes
        dataStore.edit { it[Keys.SNOOZE_MINUTES] = clamped }
        if (notifyBackup && prev != clamped) {
            onBackupEligiblePreferenceChanged?.invoke("snooze_minutes")
        }
    }

    suspend fun setAppLockEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.APP_LOCK_ENABLED] = enabled }
    }

    suspend fun setAppLockOnColdStart(enabled: Boolean) {
        dataStore.edit { it[Keys.APP_LOCK_ON_COLD_START] = enabled }
    }

    suspend fun setAppLockTimeout(timeout: AppLockTimeout) {
        dataStore.edit { it[Keys.APP_LOCK_TIMEOUT] = timeout.name }
    }

    suspend fun setAppLockFlagSecure(enabled: Boolean) {
        dataStore.edit { it[Keys.APP_LOCK_FLAG_SECURE] = enabled }
    }

    suspend fun setAppLockHideNotificationDetails(enabled: Boolean) {
        dataStore.edit { it[Keys.APP_LOCK_HIDE_NOTIFICATION_DETAILS] = enabled }
    }

    suspend fun setLastQuickAddDestination(groupId: String, listId: String) {
        dataStore.edit {
            it[Keys.LAST_QUICK_ADD_GROUP_ID] = groupId
            it[Keys.LAST_QUICK_ADD_LIST_ID] = listId
        }
    }

    suspend fun setSelectedDriveAccount(email: String) {
        dataStore.edit { prefs ->
            val changed = prefs[Keys.DRIVE_ACCOUNT_EMAIL] != email
            prefs[Keys.DRIVE_ACCOUNT_EMAIL] = email
            if (changed) {
                prefs.remove(Keys.DRIVE_BACKUP_FOLDER_ID)
                prefs[Keys.DRIVE_BACKUP_STATUS] = DriveBackupStatus.NEVER_BACKED_UP.name
            }
            prefs[Keys.DRIVE_AUTH_STATE] = DriveAuthState.DRIVE_AUTH_PENDING.name
            prefs.remove(Keys.DRIVE_AUTH_DETAIL)
            prefs.remove(Keys.DRIVE_LAST_ERROR)
        }
    }

    suspend fun setDriveAuthState(
        state: DriveAuthState,
        detail: String? = null,
        canonicalEmail: String? = null
    ) {
        dataStore.edit { prefs ->
            if (!canonicalEmail.isNullOrBlank()) {
                val previous = prefs[Keys.DRIVE_ACCOUNT_EMAIL]
                if (!previous.isNullOrBlank() && !previous.equals(canonicalEmail, ignoreCase = true)) {
                    prefs.remove(Keys.DRIVE_BACKUP_FOLDER_ID)
                }
                prefs[Keys.DRIVE_ACCOUNT_EMAIL] = canonicalEmail
            }
            prefs[Keys.DRIVE_AUTH_STATE] = state.name
            if (detail.isNullOrBlank()) {
                prefs.remove(Keys.DRIVE_AUTH_DETAIL)
            } else {
                prefs[Keys.DRIVE_AUTH_DETAIL] = detail
            }
            if (state == DriveAuthState.AUTHORIZED &&
                prefs[Keys.DRIVE_BACKUP_STATUS] == DriveBackupStatus.ACCOUNT_DISCONNECTED.name
            ) {
                prefs[Keys.DRIVE_BACKUP_STATUS] = DriveBackupStatus.NEVER_BACKED_UP.name
            }
        }
    }

    suspend fun clearDriveAccount() {
        dataStore.edit { prefs ->
            prefs.remove(Keys.DRIVE_ACCOUNT_EMAIL)
            prefs.remove(Keys.DRIVE_BACKUP_FOLDER_ID)
            prefs[Keys.DRIVE_AUTH_STATE] = DriveAuthState.ACCOUNT_NOT_SELECTED.name
            prefs.remove(Keys.DRIVE_AUTH_DETAIL)
            prefs[Keys.DRIVE_BACKUP_STATUS] = DriveBackupStatus.ACCOUNT_DISCONNECTED.name
            prefs.remove(Keys.DRIVE_LAST_ERROR)
        }
    }

    suspend fun setDriveBackupFolderId(folderId: String?) {
        dataStore.edit { prefs ->
            if (folderId.isNullOrBlank()) {
                prefs.remove(Keys.DRIVE_BACKUP_FOLDER_ID)
            } else {
                prefs[Keys.DRIVE_BACKUP_FOLDER_ID] = folderId
            }
        }
    }

    suspend fun updateDriveBackupState(
        status: DriveBackupStatus,
        lastBackupAt: Long? = null,
        lastError: String? = null,
        clearError: Boolean = false
    ) {
        dataStore.edit { prefs ->
            prefs[Keys.DRIVE_BACKUP_STATUS] = status.name
            if (lastBackupAt != null) {
                prefs[Keys.DRIVE_LAST_BACKUP_AT] = lastBackupAt
            }
            if (clearError) {
                prefs.remove(Keys.DRIVE_LAST_ERROR)
            } else if (lastError != null) {
                prefs[Keys.DRIVE_LAST_ERROR] = lastError
            }
        }
    }

    suspend fun setDriveAutoBackupConfig(
        enabled: Boolean,
        frequency: DriveBackupFrequency,
        backupOnLaunch: Boolean,
        wifiOnly: Boolean,
        retentionCount: Int
    ) {
        dataStore.edit { prefs ->
            prefs[Keys.DRIVE_AUTO_BACKUP_ENABLED] = enabled
            prefs[Keys.DRIVE_AUTO_BACKUP_FREQUENCY] = frequency.name
            prefs[Keys.DRIVE_BACKUP_ON_LAUNCH] = backupOnLaunch
            prefs[Keys.DRIVE_WIFI_ONLY] = wifiOnly
            prefs[Keys.DRIVE_RETENTION_COUNT] = retentionCount.coerceIn(1, 50)
        }
    }
}
