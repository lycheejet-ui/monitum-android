package com.monitum.app.data.drive

import android.accounts.Account
import android.accounts.AccountManager
import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.GoogleAuthUtil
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

    suspend fun invalidateToken(email: String, staleToken: String?)

    suspend fun revokeAccessOnDisconnect(email: String?)
}

class GoogleDriveAuthManager(
    context: Context
) : DriveAccessTokenProvider {
    private val appContext = context.applicationContext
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
        private val TOKEN_SOFT_TTL_MS = TimeUnit.MINUTES.toMillis(45)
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
        if (email.isBlank()) return DriveTokenResult.AccountNotSelected

        val normalizedKey = email.trim().lowercase()
        var staleToClear: String? = null
        cacheMutex.withLock {
            val cached = tokenCache[normalizedKey]
            if (cached != null) {
                val isFresh = (System.currentTimeMillis() - cached.acquiredAtMillis) < TOKEN_SOFT_TTL_MS
                if (!forceRefresh && isFresh) {
                    return DriveTokenResult.Token(cached.accessToken, email)
                }
                if (forceRefresh) {
                    staleToClear = cached.accessToken
                    tokenCache.remove(normalizedKey)
                }
            }
        }

        val clearTokenTarget = staleToClear
        if (!clearTokenTarget.isNullOrBlank()) {
            clearGmsCachedToken(clearTokenTarget)
        }

        val request = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(DRIVE_FILE_SCOPE)))
            .setAccount(Account(email, GOOGLE_ACCOUNT_TYPE))
            .build()

        val client = Identity.getAuthorizationClient(appContext)
        return try {
            val result = suspendCancellableCoroutine<AuthorizationResult> { cont ->
                client.authorize(request)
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
                allowResolutionUi = allowResolutionUi
            )
        } catch (e: ApiException) {
            mapApiException(e, fallbackDefaultToCancel = false)
        } catch (e: Exception) {
            MonitumLogger.w("drive_auth_exception", "type=${e.javaClass.simpleName}")
            DriveTokenResult.ApiUnavailable("Google 授权服务异常：${e.localizedMessage ?: "未知错误"}")
        }
    }

    suspend fun parseResolutionResult(
        activity: Activity?,
        resultCode: Int,
        data: Intent?,
        fallbackEmail: String
    ): DriveTokenResult {
        val client = if (activity != null) {
            Identity.getAuthorizationClient(activity)
        } else {
            Identity.getAuthorizationClient(appContext)
        }

        if (data != null) {
            return try {
                val result = client.getAuthorizationResultFromIntent(data)
                interpretAuthorizationResult(
                    result = result,
                    fallbackEmail = fallbackEmail,
                    allowResolutionUi = false
                )
            } catch (e: ApiException) {
                mapApiException(e, fallbackDefaultToCancel = resultCode == Activity.RESULT_CANCELED)
            } catch (e: Exception) {
                MonitumLogger.w("drive_resolution_parse_error", "type=${e.javaClass.simpleName}")
                DriveTokenResult.ApiUnavailable("解析 Google Drive 授权结果失败：${e.localizedMessage ?: "未知错误"}")
            }
        }

        return if (resultCode == Activity.RESULT_CANCELED) {
            DriveTokenResult.Canceled
        } else {
            DriveTokenResult.AuthRevoked("Google Drive 未返回有效授权凭证，请重试。")
        }
    }

    override suspend fun invalidateToken(email: String, staleToken: String?) {
        val normalizedKey = email.trim().lowercase()
        val cachedRemoved = cacheMutex.withLock {
            tokenCache.remove(normalizedKey)?.accessToken
        }
        val toClear = staleToken ?: cachedRemoved
        if (!toClear.isNullOrBlank()) {
            clearGmsCachedToken(toClear)
        }
    }

    override suspend fun revokeAccessOnDisconnect(email: String?) {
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
    }

    private suspend fun interpretAuthorizationResult(
        result: AuthorizationResult,
        fallbackEmail: String,
        allowResolutionUi: Boolean
    ): DriveTokenResult {
        if (result.hasResolution()) {
            val pending = result.pendingIntent
            return if (allowResolutionUi && pending != null) {
                DriveTokenResult.NeedsResolution(pending)
            } else {
                DriveTokenResult.AuthRevoked("需要用户完成或重新授予 Google Drive 文件访问权限。")
            }
        }

        val granted = result.grantedScopes
        if (!hasDriveFileScope(granted)) {
            MonitumLogger.w("drive_scope_missing", "grantedCount=${granted.size}")
            return DriveTokenResult.ScopeDenied
        }

        val token = result.accessToken
        if (token.isNullOrBlank()) {
            return DriveTokenResult.AuthRevoked("Google 未下发有效的 Drive 访问令牌，请重新授权。")
        }

        val canonicalEmail = runCatching { result.toGoogleSignInAccount()?.email }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: fallbackEmail

        cacheMutex.withLock {
            tokenCache[canonicalEmail.trim().lowercase()] = CachedToken(token, System.currentTimeMillis())
            if (!canonicalEmail.equals(fallbackEmail, ignoreCase = true) && fallbackEmail.isNotBlank()) {
                tokenCache[fallbackEmail.trim().lowercase()] = CachedToken(token, System.currentTimeMillis())
            }
        }
        MonitumLogger.d("drive_auth_token_acquired", "scopeOk=true")
        return DriveTokenResult.Token(accessToken = token, grantedEmail = canonicalEmail)
    }

    private fun hasDriveFileScope(grantedScopes: List<String>): Boolean =
        grantedScopes.any { it.equals(DRIVE_FILE_SCOPE, ignoreCase = true) || it.endsWith("/drive.file") }

    private fun mapApiException(
        e: ApiException,
        fallbackDefaultToCancel: Boolean
    ): DriveTokenResult {
        MonitumLogger.w("drive_auth_api_exception", "code=${e.statusCode}")
        return when (e.statusCode) {
            CommonStatusCodes.CANCELED -> DriveTokenResult.Canceled
            CommonStatusCodes.NETWORK_ERROR -> DriveTokenResult.NetworkUnavailable(
                "网络连接不可用，无法连接 Google 授权服务。"
            )
            CommonStatusCodes.DEVELOPER_ERROR -> DriveTokenResult.ApiUnavailable(
                "Google Drive OAuth 客户端配置与当前包名或签名 SHA-1 不匹配（错误码 10），请检查 Google Cloud Console 配置并启用 Drive API。",
                statusCode = CommonStatusCodes.DEVELOPER_ERROR
            )
            CommonStatusCodes.SIGN_IN_REQUIRED,
            CommonStatusCodes.INVALID_ACCOUNT,
            CommonStatusCodes.RESOLUTION_REQUIRED -> DriveTokenResult.AuthRevoked(
                "Google 账号授权已失效或需要重新确认权限（状态码 ${e.statusCode}）。"
            )
            CommonStatusCodes.SERVICE_VERSION_UPDATE_REQUIRED,
            CommonStatusCodes.API_NOT_CONNECTED -> DriveTokenResult.ApiUnavailable(
                "设备上的 Google Play 服务版本过低或不可用（状态码 ${e.statusCode}）。",
                statusCode = e.statusCode
            )
            else -> if (fallbackDefaultToCancel) {
                DriveTokenResult.Canceled
            } else {
                DriveTokenResult.ApiUnavailable(
                    "Google Drive 授权失败（状态码 ${e.statusCode}），请检查 Google Play 服务与云端配置。",
                    statusCode = e.statusCode
                )
            }
        }
    }

    private suspend fun clearGmsCachedToken(token: String) = withContext(Dispatchers.IO) {
        runCatching { GoogleAuthUtil.clearToken(appContext, token) }
    }

    private suspend fun bestEffortOAuthRevoke(token: String) = withContext(Dispatchers.IO) {
        runCatching {
            val encoded = URLEncoder.encode(token, "UTF-8")
            val conn = (URL("$OAUTH_REVOKE_ENDPOINT?token=$encoded").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 5_000
                readTimeout = 5_000
                doOutput = true
                setFixedLengthStreamingMode(0)
            }
            try {
                conn.outputStream.close()
                conn.responseCode
            } finally {
                conn.disconnect()
            }
        }
    }
}
