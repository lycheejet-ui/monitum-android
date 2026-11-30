package com.monitum.app.data.drive

import android.accounts.Account
import android.accounts.AccountManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed interface DriveTokenResult {
    data class Token(val accessToken: String) : DriveTokenResult
    data class NeedsResolution(val pendingIntent: PendingIntent) : DriveTokenResult
    data object AccountDisconnected : DriveTokenResult
    data class Error(val message: String, val isRecoverableNetwork: Boolean = false) : DriveTokenResult
}

interface DriveAccessTokenProvider {
    suspend fun acquireAccessToken(email: String, allowResolutionUi: Boolean): DriveTokenResult
}

class GoogleDriveAuthManager(
    context: Context
) : DriveAccessTokenProvider {
    private val appContext = context.applicationContext
    private val authorizationClient = Identity.getAuthorizationClient(appContext)

    companion object {
        const val DRIVE_FILE_SCOPE = "https://www.googleapis.com/auth/drive.file"
        private const val GOOGLE_ACCOUNT_TYPE = "com.google"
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

    fun extractTokenFromResolutionIntent(data: Intent?): String? {
        if (data == null) return null
        return runCatching {
            authorizationClient.getAuthorizationResultFromIntent(data).accessToken
        }.getOrNull()
    }

    override suspend fun acquireAccessToken(
        email: String,
        allowResolutionUi: Boolean
    ): DriveTokenResult {
        if (email.isBlank()) return DriveTokenResult.AccountDisconnected

        val request = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(DRIVE_FILE_SCOPE)))
            .setAccount(Account(email, GOOGLE_ACCOUNT_TYPE))
            .build()

        return try {
            val result = suspendCancellableCoroutine { cont ->
                authorizationClient.authorize(request)
                    .addOnSuccessListener { authResult ->
                        if (cont.isActive) cont.resume(authResult)
                    }
                    .addOnFailureListener { exc ->
                        if (cont.isActive) cont.resumeWithException(exc)
                    }
            }
            val token = result.accessToken
            when {
                !token.isNullOrBlank() -> DriveTokenResult.Token(token)
                result.hasResolution() && allowResolutionUi && result.pendingIntent != null ->
                    DriveTokenResult.NeedsResolution(result.pendingIntent!!)
                result.hasResolution() ->
                    DriveTokenResult.AccountDisconnected
                else ->
                    DriveTokenResult.Error("未能获取 Google Drive 授权令牌，请重新连接账号。")
            }
        } catch (e: ApiException) {
            when (e.statusCode) {
                CommonStatusCodes.DEVELOPER_ERROR -> DriveTokenResult.Error(
                    message = "Google Drive OAuth 客户端尚未在此构建签名（SHA-1）中配置，请按 docs/GOOGLE_DRIVE_SETUP.md 注册后再试。",
                    isRecoverableNetwork = false
                )
                CommonStatusCodes.NETWORK_ERROR -> DriveTokenResult.Error(
                    message = "网络连接不可用，无法验证 Google 账号授权。",
                    isRecoverableNetwork = true
                )
                CommonStatusCodes.SIGN_IN_REQUIRED -> DriveTokenResult.AccountDisconnected
                else -> DriveTokenResult.Error(
                    message = "Google 授权失败（状态码 ${e.statusCode}），请重新连接账号。",
                    isRecoverableNetwork = false
                )
            }
        } catch (e: Exception) {
            DriveTokenResult.Error(
                message = "Google 授权异常：${e.localizedMessage ?: "未知错误"}",
                isRecoverableNetwork = false
            )
        }
    }
}
