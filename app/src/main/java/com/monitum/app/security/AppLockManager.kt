package com.monitum.app.security

import android.os.SystemClock
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.monitum.app.data.preferences.UserPreferences
import com.monitum.app.data.preferences.UserPreferencesRepository
import com.monitum.app.util.MonitumLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AppLockUiState(
    val isPreferencesLoaded: Boolean = false,
    val appLockEnabled: Boolean = false,
    val isLocked: Boolean = false,
    val hasUnlockedInSession: Boolean = false,
    val isPrivacyCoverVisible: Boolean = false,
    val authErrorMessage: String? = null,
    val isPromptInFlight: Boolean = false
)

/**
 * Manages process-level App Lock state, cold-start gating, background timeout locking,
 * recent-apps privacy cover, and bounded single-use external-activity exemptions.
 *
 * Security invariants:
 * - Unlocked state lives strictly in volatile process memory (never written to disk).
 * - Cold start always evaluates lock BEFORE private workspace UI renders.
 */
class AppLockManager(
    private val preferencesRepository: UserPreferencesRepository,
    scope: CoroutineScope,
    private val elapsedRealtimeProvider: () -> Long = { SystemClock.elapsedRealtime() }
) : DefaultLifecycleObserver {

    private data class ExemptionTicket(
        val reason: String,
        val grantedAtElapsedMs: Long,
        val ttlMs: Long
    )

    private val stateLock = Any()
    private var latestPrefs: UserPreferences? = null
    private var backgroundedAtElapsedMs: Long? = null
    private var activeExemption: ExemptionTicket? = null

    private val _uiState = MutableStateFlow(AppLockUiState())
    val uiState: StateFlow<AppLockUiState> = _uiState.asStateFlow()

    init {
        scope.launch {
            preferencesRepository.preferences.collect { prefs ->
                onPreferencesUpdated(prefs)
            }
        }
    }

    internal fun onPreferencesUpdated(prefs: UserPreferences) {
        synchronized(stateLock) {
            val prevEnabled = latestPrefs?.appLockEnabled ?: false
            val firstLoad = latestPrefs == null
            latestPrefs = prefs

            if (!prefs.appLockEnabled) {
                backgroundedAtElapsedMs = null
                activeExemption = null
                _uiState.value = AppLockUiState(
                    isPreferencesLoaded = true,
                    appLockEnabled = false,
                    isLocked = false,
                    hasUnlockedInSession = true,
                    isPrivacyCoverVisible = false
                )
                return
            }

            if (firstLoad) {
                val lockNow = prefs.appLockOnColdStart
                _uiState.update {
                    it.copy(
                        isPreferencesLoaded = true,
                        appLockEnabled = true,
                        isLocked = lockNow,
                        hasUnlockedInSession = !lockNow,
                        authErrorMessage = null
                    )
                }
            } else {
                val keepLockedIfNotYetUnlocked = !_uiState.value.hasUnlockedInSession && prefs.appLockOnColdStart
                // Just toggled ON inside an already-unlocked session: do not trap the user mid-toggle.
                val sessionUnlocked = if (!prevEnabled && _uiState.value.hasUnlockedInSession) true else _uiState.value.hasUnlockedInSession
                val shouldLock = keepLockedIfNotYetUnlocked || (if (!prevEnabled && _uiState.value.hasUnlockedInSession) false else _uiState.value.isLocked)
                _uiState.update {
                    it.copy(
                        isPreferencesLoaded = true,
                        appLockEnabled = true,
                        hasUnlockedInSession = sessionUnlocked,
                        isLocked = shouldLock
                    )
                }
            }
        }
    }

    /**
     * Grants a bounded single-use exemption for expected external system UIs
     * (e.g. Google Account chooser / OAuth consent, SAF picker, permission dialog, system security settings).
     */
    fun grantExternalActivityExemption(
        reason: String,
        ttlMs: Long = DEFAULT_EXEMPTION_TTL_MS
    ) {
        synchronized(stateLock) {
            activeExemption = ExemptionTicket(
                reason = reason,
                grantedAtElapsedMs = elapsedRealtimeProvider(),
                ttlMs = ttlMs.coerceAtLeast(1_000L)
            )
            MonitumLogger.d("applock_exemption_granted", "reason=$reason,ttlMs=$ttlMs")
        }
    }

    override fun onStop(owner: LifecycleOwner) {
        onAppBackgrounded()
    }

    override fun onStart(owner: LifecycleOwner) {
        onAppForegrounded()
    }

    fun onActivityPaused() {
        synchronized(stateLock) {
            if (latestPrefs?.appLockEnabled == true) {
                _uiState.update { it.copy(isPrivacyCoverVisible = true) }
            }
        }
    }

    fun onActivityResumed() {
        synchronized(stateLock) {
            _uiState.update { it.copy(isPrivacyCoverVisible = false) }
        }
    }

    fun onAppBackgrounded() {
        synchronized(stateLock) {
            val prefs = latestPrefs ?: return
            if (!prefs.appLockEnabled) return
            if (backgroundedAtElapsedMs == null) {
                backgroundedAtElapsedMs = elapsedRealtimeProvider()
            }
            if (prefs.appLockTimeout.millis == 0L && activeExemption == null) {
                _uiState.update { it.copy(isLocked = true, authErrorMessage = null) }
            }
        }
    }

    fun onAppForegrounded() {
        synchronized(stateLock) {
            val prefs = latestPrefs ?: return
            if (!prefs.appLockEnabled) {
                backgroundedAtElapsedMs = null
                activeExemption = null
                return
            }

            val now = elapsedRealtimeProvider()
            val bgAt = backgroundedAtElapsedMs
            backgroundedAtElapsedMs = null

            val ticket = activeExemption
            activeExemption = null
            if (ticket != null && (now - ticket.grantedAtElapsedMs) <= ticket.ttlMs) {
                MonitumLogger.d("applock_exemption_consumed", "reason=${ticket.reason}")
                return
            }

            if (bgAt != null) {
                val elapsed = (now - bgAt).coerceAtLeast(0L)
                if (elapsed >= prefs.appLockTimeout.millis) {
                    _uiState.update {
                        it.copy(
                            isLocked = true,
                            authErrorMessage = null
                        )
                    }
                    MonitumLogger.d("applock_locked_timeout", "elapsedMs=$elapsed")
                }
            }
        }
    }

    fun lockNow(resetUnlockedInSession: Boolean = false) {
        synchronized(stateLock) {
            activeExemption = null
            backgroundedAtElapsedMs = null
            _uiState.update {
                it.copy(
                    isPreferencesLoaded = true,
                    appLockEnabled = true,
                    isLocked = true,
                    hasUnlockedInSession = if (resetUnlockedInSession) false else it.hasUnlockedInSession,
                    authErrorMessage = null
                )
            }
        }
    }

    fun onPromptStarted() {
        _uiState.update { it.copy(isPromptInFlight = true, authErrorMessage = null) }
    }

    fun onUnlockSucceeded() {
        synchronized(stateLock) {
            backgroundedAtElapsedMs = null
            activeExemption = null
            _uiState.update {
                it.copy(
                    isLocked = false,
                    hasUnlockedInSession = true,
                    isPrivacyCoverVisible = false,
                    authErrorMessage = null,
                    isPromptInFlight = false
                )
            }
        }
        MonitumLogger.d("applock_unlocked")
    }

    fun onUnlockFailedOrCanceled(message: String?) {
        _uiState.update {
            it.copy(
                isLocked = true,
                isPromptInFlight = false,
                authErrorMessage = message
            )
        }
    }

    companion object {
        const val DEFAULT_EXEMPTION_TTL_MS = 120_000L
    }
}
