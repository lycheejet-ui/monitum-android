package com.monitum.app.data.drive

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest

/**
 * Non-sensitive diagnostic record of the Google Drive OAuth & API pipeline.
 * Never persists tokens, passwords, encryption keys, or backup payloads.
 */
data class DriveDiagnosticSnapshot(
    val packageName: String = "",
    val appSigningSha1: String = "unavailable",
    val lastStep: String = "尚未发起授权",
    val requestedScope: String = "",
    val hasResolution: Boolean? = null,
    val pendingIntentLaunched: Boolean? = null,
    val activityResultCode: Int? = null,
    val returnedIntentPresent: Boolean? = null,
    val parseStatus: String? = null,
    val apiExceptionCode: Int? = null,
    val apiExceptionMessage: String? = null,
    val accessTokenPresent: Boolean = false,
    val lastDriveHttpStatus: Int? = null,
    val lastDriveHttpSummary: String? = null,
    val updatedAtMillis: Long? = null
)

class DriveDiagnosticsStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _snapshot = MutableStateFlow(load())
    val snapshot: StateFlow<DriveDiagnosticSnapshot> = _snapshot.asStateFlow()

    companion object {
        private const val PREFS_NAME = "monitum_drive_diagnostics"
        private const val KEY_LAST_STEP = "last_step"
        private const val KEY_SCOPE = "requested_scope"
        private const val KEY_HAS_RESOLUTION = "has_resolution"
        private const val KEY_PI_LAUNCHED = "pi_launched"
        private const val KEY_RESULT_CODE = "activity_result_code"
        private const val KEY_INTENT_PRESENT = "returned_intent_present"
        private const val KEY_PARSE_STATUS = "parse_status"
        private const val KEY_API_ERR_CODE = "api_exception_code"
        private const val KEY_API_ERR_MSG = "api_exception_message"
        private const val KEY_TOKEN_PRESENT = "access_token_present"
        private const val KEY_HTTP_STATUS = "last_drive_http_status"
        private const val KEY_HTTP_SUMMARY = "last_drive_http_summary"
        private const val KEY_UPDATED_AT = "updated_at"
    }

    fun recordAuthInitiated(scope: String, hasExplicitAccount: Boolean) {
        val now = System.currentTimeMillis()
        prefs.edit()
            .putString(KEY_LAST_STEP, if (hasExplicitAccount) "authorize_started_with_account" else "authorize_started_gis_picker")
            .putString(KEY_SCOPE, scope)
            .remove(KEY_HAS_RESOLUTION)
            .remove(KEY_PI_LAUNCHED)
            .remove(KEY_RESULT_CODE)
            .remove(KEY_INTENT_PRESENT)
            .remove(KEY_PARSE_STATUS)
            .remove(KEY_API_ERR_CODE)
            .remove(KEY_API_ERR_MSG)
            .putBoolean(KEY_TOKEN_PRESENT, false)
            .putLong(KEY_UPDATED_AT, now)
            .apply()
        _snapshot.value = load()
    }

    fun recordAuthClientResult(
        step: String,
        hasResolution: Boolean,
        accessTokenPresent: Boolean,
        parseStatus: String
    ) {
        val now = System.currentTimeMillis()
        prefs.edit()
            .putString(KEY_LAST_STEP, step)
            .putInt(KEY_HAS_RESOLUTION, if (hasResolution) 1 else 0)
            .putBoolean(KEY_TOKEN_PRESENT, accessTokenPresent)
            .putString(KEY_PARSE_STATUS, parseStatus)
            .putLong(KEY_UPDATED_AT, now)
            .apply()
        _snapshot.value = load()
    }

    fun recordPendingIntentLaunched(launched: Boolean, detail: String? = null) {
        val now = System.currentTimeMillis()
        val editor = prefs.edit()
            .putInt(KEY_PI_LAUNCHED, if (launched) 1 else 0)
            .putString(KEY_LAST_STEP, if (launched) "pending_intent_launched" else "pending_intent_launch_failed")
            .putLong(KEY_UPDATED_AT, now)
        if (!detail.isNullOrBlank()) {
            editor.putString(KEY_PARSE_STATUS, detail)
        }
        editor.apply()
        _snapshot.value = load()
    }

    fun recordActivityResult(resultCode: Int, hasDataIntent: Boolean) {
        val now = System.currentTimeMillis()
        prefs.edit()
            .putString(KEY_LAST_STEP, "activity_result_received")
            .putInt(KEY_RESULT_CODE, resultCode)
            .putInt(KEY_INTENT_PRESENT, if (hasDataIntent) 1 else 0)
            .putLong(KEY_UPDATED_AT, now)
            .apply()
        _snapshot.value = load()
    }

    fun recordApiException(step: String, code: Int, message: String?) {
        val now = System.currentTimeMillis()
        prefs.edit()
            .putString(KEY_LAST_STEP, step)
            .putString(KEY_PARSE_STATUS, "ApiException($code)")
            .putInt(KEY_API_ERR_CODE, code)
            .putString(KEY_API_ERR_MSG, message.orEmpty())
            .putBoolean(KEY_TOKEN_PRESENT, false)
            .putLong(KEY_UPDATED_AT, now)
            .apply()
        _snapshot.value = load()
    }

    fun recordParseFailure(step: String, parseStatus: String, tokenPresent: Boolean = false) {
        val now = System.currentTimeMillis()
        prefs.edit()
            .putString(KEY_LAST_STEP, step)
            .putString(KEY_PARSE_STATUS, parseStatus)
            .putBoolean(KEY_TOKEN_PRESENT, tokenPresent)
            .putLong(KEY_UPDATED_AT, now)
            .apply()
        _snapshot.value = load()
    }

    fun recordDriveHttp(statusCode: Int, summary: String) {
        val now = System.currentTimeMillis()
        prefs.edit()
            .putInt(KEY_HTTP_STATUS, statusCode)
            .putString(KEY_HTTP_SUMMARY, summary)
            .putLong(KEY_UPDATED_AT, now)
            .apply()
        _snapshot.value = load()
    }

    fun clear() {
        prefs.edit().clear().apply()
        _snapshot.value = load()
    }

    private fun load(): DriveDiagnosticSnapshot {
        val hasResRaw = prefs.getInt(KEY_HAS_RESOLUTION, -1)
        val piRaw = prefs.getInt(KEY_PI_LAUNCHED, -1)
        val resCodeRaw = prefs.getInt(KEY_RESULT_CODE, Int.MIN_VALUE)
        val intentRaw = prefs.getInt(KEY_INTENT_PRESENT, -1)
        val errCodeRaw = prefs.getInt(KEY_API_ERR_CODE, Int.MIN_VALUE)
        val httpCodeRaw = prefs.getInt(KEY_HTTP_STATUS, -1)
        val updatedRaw = prefs.getLong(KEY_UPDATED_AT, -1L)

        return DriveDiagnosticSnapshot(
            packageName = appContext.packageName,
            appSigningSha1 = computeSigningSha1(),
            lastStep = prefs.getString(KEY_LAST_STEP, "尚未发起授权") ?: "尚未发起授权",
            requestedScope = prefs.getString(KEY_SCOPE, "") ?: "",
            hasResolution = when (hasResRaw) {
                1 -> true
                0 -> false
                else -> null
            },
            pendingIntentLaunched = when (piRaw) {
                1 -> true
                0 -> false
                else -> null
            },
            activityResultCode = resCodeRaw.takeIf { it != Int.MIN_VALUE },
            returnedIntentPresent = when (intentRaw) {
                1 -> true
                0 -> false
                else -> null
            },
            parseStatus = prefs.getString(KEY_PARSE_STATUS, null),
            apiExceptionCode = errCodeRaw.takeIf { it != Int.MIN_VALUE },
            apiExceptionMessage = prefs.getString(KEY_API_ERR_MSG, null)?.takeIf { it.isNotBlank() },
            accessTokenPresent = prefs.getBoolean(KEY_TOKEN_PRESENT, false),
            lastDriveHttpStatus = httpCodeRaw.takeIf { it > 0 },
            lastDriveHttpSummary = prefs.getString(KEY_HTTP_SUMMARY, null),
            updatedAtMillis = updatedRaw.takeIf { it > 0L }
        )
    }

    private fun computeSigningSha1(): String = runCatching {
        val pm = appContext.packageManager
        val pkg = appContext.packageName
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
            val signingInfo = info.signingInfo ?: return@runCatching "unavailable"
            if (signingInfo.hasMultipleSigners()) signingInfo.apkContentsSigners else signingInfo.signingCertificateHistory
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES).signatures
        }
        val cert = signatures?.firstOrNull() ?: return@runCatching "unavailable"
        val digest = MessageDigest.getInstance("SHA-1").digest(cert.toByteArray())
        digest.joinToString(":") { "%02X".format(it) }
    }.getOrDefault("unavailable")
}
