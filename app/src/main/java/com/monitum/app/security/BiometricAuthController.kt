package com.monitum.app.security

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

enum class BiometricCapability {
    AVAILABLE,
    NONE_ENROLLED,
    NO_HARDWARE,
    HW_UNAVAILABLE,
    SECURITY_UPDATE_REQUIRED
}

object BiometricAuthController {

    fun inspectCapability(context: Context): BiometricCapability {
        val biometricManager = BiometricManager.from(context)
        val authenticators = supportedAuthenticators()
        val result = biometricManager.canAuthenticate(authenticators)
        return when (result) {
            BiometricManager.BIOMETRIC_SUCCESS -> BiometricCapability.AVAILABLE
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> {
                val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R && keyguard?.isDeviceSecure == true) {
                    BiometricCapability.AVAILABLE
                } else {
                    BiometricCapability.NONE_ENROLLED
                }
            }
            BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE -> {
                val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
                if (keyguard?.isDeviceSecure == true) BiometricCapability.AVAILABLE else BiometricCapability.NO_HARDWARE
            }
            BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> BiometricCapability.HW_UNAVAILABLE
            BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED -> BiometricCapability.SECURITY_UPDATE_REQUIRED
            else -> BiometricCapability.NONE_ENROLLED
        }
    }

    fun buildEnrollSecurityIntent(): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(Settings.ACTION_BIOMETRIC_ENROLL).apply {
                putExtra(
                    Settings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED,
                    BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
                )
            }
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS)
        }
    }

    fun authenticate(
        activity: FragmentActivity,
        title: String = "验证身份以解锁 Monitum",
        subtitle: String = "请使用生物识别或系统锁屏凭证继续",
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        val capability = inspectCapability(activity)
        if (capability != BiometricCapability.AVAILABLE) {
            onError(describeUnavailableCapability(capability))
            return
        }

        val executor = ContextCompat.getMainExecutor(activity)
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onSuccess()
            }

            override fun onAuthenticationFailed() {
                // Transient mismatch — Android system prompt remains open and lets the user retry.
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                val message = when (errorCode) {
                    BiometricPrompt.ERROR_USER_CANCELED,
                    BiometricPrompt.ERROR_NEGATIVE_BUTTON,
                    BiometricPrompt.ERROR_CANCELED -> "已取消身份验证，请点击「立即解锁」重试。"
                    BiometricPrompt.ERROR_LOCKOUT -> "生物识别尝试次数过多，已暂时锁定，请使用系统锁屏密码或稍后重试。"
                    BiometricPrompt.ERROR_LOCKOUT_PERMANENT -> "生物识别已达到安全限制，请使用系统锁屏密码验证。"
                    BiometricPrompt.ERROR_NO_BIOMETRICS,
                    BiometricPrompt.ERROR_NO_DEVICE_CREDENTIAL -> "系统尚未设置生物识别或锁屏密码，请前往系统设置配置。"
                    else -> errString.toString().ifBlank { "身份验证未能完成，请重试。" }
                }
                onError(message)
            }
        }

        val prompt = BiometricPrompt(activity, executor, callback)
        val promptInfoBuilder = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setConfirmationRequired(false)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            promptInfoBuilder.setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
        } else {
            @Suppress("DEPRECATION")
            promptInfoBuilder.setDeviceCredentialAllowed(true)
        }

        prompt.authenticate(promptInfoBuilder.build())
    }

    fun describeUnavailableCapability(capability: BiometricCapability): String = when (capability) {
        BiometricCapability.AVAILABLE -> "系统生物识别与锁屏凭证可用"
        BiometricCapability.NONE_ENROLLED -> "设备尚未录入指纹、人脸或锁屏密码，请先在系统安全设置中配置。"
        BiometricCapability.NO_HARDWARE -> "当前设备缺少可用的生物识别或安全锁屏支持。"
        BiometricCapability.HW_UNAVAILABLE -> "生物识别传感器当前不可用，请稍后重试。"
        BiometricCapability.SECURITY_UPDATE_REQUIRED -> "系统安全组件需要更新后才能使用生物识别。"
    }

    internal fun supportedAuthenticatorsForApi(sdkInt: Int = Build.VERSION.SDK_INT): Int =
        if (sdkInt >= Build.VERSION_CODES.R) {
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        } else {
            // BIOMETRIC_STRONG | DEVICE_CREDENTIAL is unsupported on API 28-29 in AndroidX Biometric 1.1.0
            // and returns BIOMETRIC_ERROR_UNSUPPORTED. Match setDeviceCredentialAllowed(true) on API < 30.
            BiometricManager.Authenticators.BIOMETRIC_WEAK or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        }

    private fun supportedAuthenticators(): Int = supportedAuthenticatorsForApi()
}
