package com.monitum.app.data.drive

import android.accounts.Account
import android.accounts.AccountManager
import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.api.identity.AuthorizationClient
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.monitum.app.util.MonitumLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed interface DriveTokenResult {
    data class Token(val accessToken: String, val grantedEmail: String? = null) : DriveTokenResult
    data class NeedsResolution(val pendingIntent: PendingIntent) : DriveTokenResult
    data object Canceled : DriveTokenResult
    data object ScopeDenied : DriveTokenResult
    data class AuthRevoked(val message: String) : DriveTokenResult
    data class NetworkUnavailable(val message: String) : DriveTokenResult
    data class ApiUnavailable(val message: String, val statusCode: Int = -1) : DriveTokenResult
    data object AccountNotSelected : DriveTokenResult
}

interface DriveAccessTokenProvider {
    suspend fun acquireAccessToken(
        email: String,
        allowResolutionUi: Boolean,
        forceRefresh: Boolean = false
    ): DriveTokenResult

    suspend fun cacheVerifiedToken(email: String, accessToken: String) {}

    suspend fun invalidateToken(email: String, staleToken: String?)

    suspend fun revokeAccessOnDisconnect(email: String?)
}

class GoogleDriveAuthManager(
    context: Context,
    private val diagnosticsStore: DriveDiagnosticsStore? = null
) : DriveAccessTokenProvider {
    private val appContext = context.applicationContext
    private val authorizationClient: AuthorizationClient by lazy {
        Identity.getAuthorizationClient(appContext)
    }
    private val cacheMutex = Mutex()
    private val tokenCache = mutableMapOf<String, CachedToken>()

    private data class CachedToken(
        val accessToken: String,
        val acquiredAtMillis: Long
    )

    companion object {
        const val DRIVE_FILE_SCOPE = "https://www.googleapis.com/auth/drive.file"
        private const val GOOGLE_ACCOUNT_TYPE = "com.google"
        private const val OAUTH_REVOKE_ENDPOINT = "https://oauth2.googleapis.com/revoke"
        private const val GMS_DEVELOPER_ERROR_START = 28400
        private const val GMS_DEVELOPER_ERROR_END = 28499
        private const val SIGN_IN_FAILED = 12500
        private val TOKEN_SOFT_TTL_MS = TimeUnit.MINUTES.toMillis(45)
        private val OAUTH_CONFIG_MSG_HINTS = listOf(
            "284", "developer", "console", "client", "sha", "invalid_",
            "access_denied", "blocked", "unregistered", "disallowed", "error"
        )
    }

    fun buildGoogleAccountChooserIntent(): Intent =
        AccountManager.newChooseAccountIntent(
            null,
            null,
            arrayOf(GOOGLE_ACCOUNT_TYPE),
            null,
            null,
            null,
            null
        )

    override suspend fun acquireAccessToken(
        email: String,
        allowResolutionUi: Boolean,
        forceRefresh: Boolean
    ): DriveTokenResult {
        if (email.isBlank() && !allowResolutionUi) {
            return DriveTokenResult.AccountNotSelected
        }

        val normalizedKey = email.trim().lowercase()
        var staleToClear: String? = null
        if (normalizedKey.isNotEmpty()) {
            cacheMutex.withLock {
                val cached = tokenCache[normalizedKey]
                if (cached != null) {
                    val isFresh = (System.currentTimeMillis() - cached.acquiredAtMillis) < TOKEN_SOFT_TTL_MS
                    if (!forceRefresh && isFresh) {
                        diagnosticsStore?.recordAuthClientResult(
                            step = "memory_cache_hit",
                            hasResolution = false,
                            accessTokenPresent = true,
                            parseStatus = "CACHED_TOKEN_REUSED"
                        )
                        return DriveTokenResult.Token(cached.accessToken, email)
                    }
                    if (forceRefresh) {
                        staleToClear = cached.accessToken
                        tokenCache.remove(normalizedKey)
                    }
                }
            }
        }

        val clearTokenTarget = staleToClear
        if (!clearTokenTarget.isNullOrBlank()) {
            clearGmsCachedToken(clearTokenTarget)
        }

        val requestBuilder = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(DRIVE_FILE_SCOPE)))
        if (email.isNotBlank()) {
            requestBuilder.setAccount(Account(email.trim(), GOOGLE_ACCOUNT_TYPE))
        }
        val request = requestBuilder.build()

        diagnosticsStore?.recordAuthInitiated(DRIVE_FILE_SCOPE, hasExplicitAccount = email.isNotBlank())
        MonitumLogger.i(
            "drive_auth_initiated",
            "scope=$DRIVE_FILE_SCOPE,explicitAccount=${email.isNotBlank()},allowUi=$allowResolutionUi,forceRefresh=$forceRefresh"
        )

        return try {
            val result = suspendCancellableCoroutine<AuthorizationResult> { cont ->
                authorizationClient.authorize(request)
                    .addOnSuccessListener { authResult ->
                        if (cont.isActive) cont.resume(authResult)
                    }
                    .addOnFailureListener { exc ->
                        if (cont.isActive) cont.resumeWithException(exc)
                    }
            }
            interpretAuthorizationResult(
                result = result,
                fallbackEmail = email,
                allowResolutionUi = allowResolutionUi,
                sourceStep = "authorize_callback"
            )
        } catch (e: ApiException) {
            mapApiException(e, sourceStep = "authorize_exception")
        } catch (e: Exception) {
            MonitumLogger.w("drive_auth_exception", "type=${e.javaClass.simpleName}")
            diagnosticsStore?.recordParseFailure("authorize_exception", "EXCEPTION:${e.javaClass.simpleName}")
            DriveTokenResult.ApiUnavailable("Google 授权服务异常：${e.localizedMessage ?: "未知错误"}")
        }
    }

    suspend fun parseResolutionResult(
        @Suppress("UNUSED_PARAMETER") activity: Activity?,
        resultCode: Int,
        data: Intent?,
        fallbackEmail: String
    ): DriveTokenResult {
        diagnosticsStore?.recordActivityResult(resultCode, hasDataIntent = data != null)
        MonitumLogger.i(
            "drive_resolution_activity_result",
            "resultCode=$resultCode,hasData=${data != null}"
        )

        if (data != null) {
            return try {
                val result = authorizationClient.getAuthorizationResultFromIntent(data)
                interpretAuthorizationResult(
                    result = result,
                    fallbackEmail = fallbackEmail,
                    allowResolutionUi = false,
                    sourceStep = "pending_intent_result"
                )
            } catch (e: ApiException) {
                mapApiException(e, sourceStep = "pending_intent_api_exception")
            } catch (e: Exception) {
                MonitumLogger.w("drive_resolution_parse_error", "type=${e.javaClass.simpleName}")
                diagnosticsStore?.recordParseFailure(
                    "pending_intent_parse_error",
                    "PARSE_EXCEPTION:${e.javaClass.simpleName}"
                )
                DriveTokenResult.ApiUnavailable("解析 Google Drive 授权结果失败：${e.localizedMessage ?: "未知错误"}")
            }
        }

        return if (resultCode == Activity.RESULT_CANCELED) {
            MonitumLogger.w("drive_resolution_canceled_no_intent", "resultCode=0")
            diagnosticsStore?.recordParseFailure("pending_intent_canceled_no_data", "RESULT_CANCELED_NO_DATA")
            DriveTokenResult.Canceled
        } else {
            MonitumLogger.w("drive_resolution_missing_intent", "resultCode=$resultCode")
            diagnosticsStore?.recordParseFailure("pending_intent_no_data", "MISSING_INTENT(code=$resultCode)")
            DriveTokenResult.ApiUnavailable("Google 授权页面未返回授权结果（resultCode=$resultCode），请重试。")
        }
    }

    override suspend fun cacheVerifiedToken(email: String, accessToken: String) {
        if (email.isBlank() || accessToken.isBlank()) return
        cacheMutex.withLock {
            tokenCache[email.trim().lowercase()] = CachedToken(accessToken, System.currentTimeMillis())
        }
    }

    override suspend fun invalidateToken(email: String, staleToken: String?) {
        val normalizedKey = email.trim().lowercase()
        val cachedRemoved = cacheMutex.withLock {
            if (normalizedKey.isNotEmpty()) tokenCache.remove(normalizedKey)?.accessToken else null
        }
        val toClear = staleToken ?: cachedRemoved
        if (!toClear.isNullOrBlank()) {
            clearGmsCachedToken(toClear)
        }
    }

    override suspend fun revokeAccessOnDisconnect(email: String?) {
        MonitumLogger.i("drive_explicit_disconnect_revoke", "hasEmail=${!email.isNullOrBlank()}")
        val cached = cacheMutex.withLock {
            if (!email.isNullOrBlank()) {
                tokenCache.remove(email.trim().lowercase())?.accessToken
            } else {
                val any = tokenCache.values.firstOrNull()?.accessToken
                tokenCache.clear()
                any
            }
        }
        val tokenToRevoke = cached ?: run {
            if (!email.isNullOrBlank()) {
                when (val silent = acquireAccessToken(email, allowResolutionUi = false)) {
                    is DriveTokenResult.Token -> silent.accessToken
                    else -> null
                }
            } else {
                null
            }
        }
        if (!tokenToRevoke.isNullOrBlank()) {
            clearGmsCachedToken(tokenToRevoke)
            bestEffortOAuthRevoke(tokenToRevoke)
        }
        diagnosticsStore?.clear()
    }

    private suspend fun interpretAuthorizationResult(
        result: AuthorizationResult,
        fallbackEmail: String,
        allowResolutionUi: Boolean,
        sourceStep: String
    ): DriveTokenResult {
        val hasResolution = result.hasResolution()
        val granted = result.grantedScopes
        val tokenPresent = !result.accessToken.isNullOrBlank()
        MonitumLogger.i(
            "drive_auth_result",
            "step=$sourceStep,hasResolution=$hasResolution,hasPending=${result.pendingIntent != null},grantedCount=${granted.size},tokenPresent=$tokenPresent"
        )

        if (hasResolution) {
            val pending = result.pendingIntent
            return if (allowResolutionUi && pending != null) {
                diagnosticsStore?.recordAuthClientResult(
                    step = "${sourceStep}_needs_resolution",
                    hasResolution = true,
                    accessTokenPresent = false,
                    parseStatus = "PATH_B_PENDING_INTENT_READY"
                )
                DriveTokenResult.NeedsResolution(pending)
            } else if (allowResolutionUi) {
                diagnosticsStore?.recordParseFailure(
                    "${sourceStep}_missing_pending_intent",
                    "HAS_RESOLUTION_TRUE_BUT_NULL_PENDING_INTENT"
                )
                DriveTokenResult.ApiUnavailable("Google Play 服务要求交互确认但未提供授权窗口（PendingIntent 为空）。")
            } else {
                diagnosticsStore?.recordAuthClientResult(
                    step = "${sourceStep}_silent_needs_resolution",
                    hasResolution = true,
                    accessTokenPresent = false,
                    parseStatus = "RESOLUTION_REQUIRED_FOR_BACKGROUND"
                )
                DriveTokenResult.AuthRevoked("需要用户完成或重新授予 Google Drive 文件访问权限。")
            }
        }

        if (granted.isNotEmpty() && !hasDriveFileScope(granted)) {
            MonitumLogger.w("drive_scope_missing", "grantedCount=${granted.size}")
            diagnosticsStore?.recordAuthClientResult(
                step = "${sourceStep}_scope_denied",
                hasResolution = false,
                accessTokenPresent = tokenPresent,
                parseStatus = "SCOPE_MISSING_DRIVE_FILE"
            )
            return DriveTokenResult.ScopeDenied
        }

        val token = result.accessToken
        if (token.isNullOrBlank()) {
            MonitumLogger.w("drive_token_blank", "step=$sourceStep")
            diagnosticsStore?.recordAuthClientResult(
                step = "${sourceStep}_blank_token",
                hasResolution = false,
                accessTokenPresent = false,
                parseStatus = "NO_ACCESS_TOKEN_RETURNED"
            )
            return DriveTokenResult.ApiUnavailable("Google 授权未返回有效的访问令牌，请重试或检查 OAuth 客户端配置。")
        }

        val canonicalEmail = runCatching { result.toGoogleSignInAccount()?.email }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: fallbackEmail.takeIf { it.isNotBlank() }

        if (!canonicalEmail.isNullOrBlank()) {
            cacheVerifiedToken(canonicalEmail, token)
        }
        if (fallbackEmail.isNotBlank() && !fallbackEmail.equals(canonicalEmail, ignoreCase = true)) {
            cacheVerifiedToken(fallbackEmail, token)
        }

        diagnosticsStore?.recordAuthClientResult(
            step = "${sourceStep}_path_a_token_ready",
            hasResolution = false,
            accessTokenPresent = true,
            parseStatus = "TOKEN_ACQUIRED"
        )
        return DriveTokenResult.Token(accessToken = token, grantedEmail = canonicalEmail)
    }

    private fun hasDriveFileScope(grantedScopes: List<String>): Boolean =
        grantedScopes.any { it.equals(DRIVE_FILE_SCOPE, ignoreCase = true) || it.endsWith("/drive.file") }

    private fun mapApiException(
        e: ApiException,
        sourceStep: String
    ): DriveTokenResult {
        val code = e.statusCode
        val rawMessage = e.status.statusMessage ?: e.message
        val sha1Hint = diagnosticsStore?.snapshot?.value?.appSigningSha1 ?: "unavailable"
        MonitumLogger.w("drive_auth_api_exception", "step=$sourceStep,code=$code,msg=${rawMessage.orEmpty()}")
        diagnosticsStore?.recordApiException(sourceStep, code, rawMessage)

        val lowerMsg = rawMessage.orEmpty().lowercase()
        val hasOAuthConfigErrorHint = OAUTH_CONFIG_MSG_HINTS.any { lowerMsg.contains(it) }

        return when {
            code == CommonStatusCodes.CANCELED && !hasOAuthConfigErrorHint -> {
                DriveTokenResult.Canceled
            }
            code == CommonStatusCodes.NETWORK_ERROR -> {
                DriveTokenResult.NetworkUnavailable(
                    "网络连接不可用，无法连接 Google 授权服务（错误码 $code）。"
                )
            }
            code == CommonStatusCodes.DEVELOPER_ERROR ||
                code in GMS_DEVELOPER_ERROR_START..GMS_DEVELOPER_ERROR_END ||
                code == SIGN_IN_FAILED ||
                (code == CommonStatusCodes.CANCELED && hasOAuthConfigErrorHint) -> {
                val detail = rawMessage?.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                DriveTokenResult.ApiUnavailable(
                    "Google OAuth 配置校验未通过（状态码 $code$detail）。请确认 Google Cloud Console 已启用 Drive API、Android OAuth 客户端包名为 com.monitum.app、签名 SHA-1 包含 $sha1Hint，且若处于测试模式已将该 Gmail 加入测试用户。",
                    statusCode = code
                )
            }
            code == CommonStatusCodes.SIGN_IN_REQUIRED ||
                code == CommonStatusCodes.INVALID_ACCOUNT ||
                code == CommonStatusCodes.RESOLUTION_REQUIRED -> {
                DriveTokenResult.AuthRevoked(
                    "Google 账号授权状态失效或需要重新确认（状态码 $code）。"
                )
            }
            else -> {
                val detail = rawMessage?.takeIf { it.isNotBlank() }?.let { "：$it" }.orEmpty()
                DriveTokenResult.ApiUnavailable(
                    "Google Drive 授权返回错误（状态码 $code$detail），请展开下方诊断信息查看详情。",
                    statusCode = code
                )
            }
        }
    }

    private suspend fun clearGmsCachedToken(token: String) = withContext(Dispatchers.IO) {
        runCatching { GoogleAuthUtil.clearToken(appContext, token) }
    }

    private suspend fun bestEffortOAuthRevoke(token: String) = withContext(Dispatchers.IO) {
        runCatching {
            val formBody = "token=${URLEncoder.encode(token, "UTF-8")}".toByteArray(Charsets.UTF_8)
            val conn = (URL(OAUTH_REVOKE_ENDPOINT).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 5_000
                readTimeout = 5_000
                doOutput = true
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                setFixedLengthStreamingMode(formBody.size)
            }
            try {
                conn.outputStream.use { it.write(formBody) }
                conn.responseCode
            } finally {
                conn.disconnect()
            }
        }
    }
}
