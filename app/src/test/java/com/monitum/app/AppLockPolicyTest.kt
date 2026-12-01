package com.monitum.app

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.monitum.app.data.preferences.AppLockTimeout
import com.monitum.app.data.preferences.UserPreferences
import com.monitum.app.data.preferences.UserPreferencesRepository
import com.monitum.app.security.AppLockManager
import com.monitum.app.security.AppLockUiState
import com.monitum.app.security.ExemptionReason
import com.monitum.app.security.computePreferencesLockDecision
import org.junit.Assert.assertEquals
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class AppLockPolicyTest {

    private fun createTestPrefsRepo(scope: TestScope): UserPreferencesRepository {
        val tmp = File(System.getProperty("java.io.tmpdir"), "applock-test-${UUID.randomUUID()}.preferences_pb")
        return UserPreferencesRepository(PreferenceDataStoreFactory.create(scope = scope) { tmp })
    }

    @Test
    fun coldStart_locksImmediatelyWhenEnabled_andUnlocksInMemoryOnly() = runTest {
        val scope = TestScope(UnconfinedTestDispatcher())
        val prefsRepo = createTestPrefsRepo(scope)
        prefsRepo.setAppLockEnabled(true)
        prefsRepo.setAppLockOnColdStart(true)
        prefsRepo.setAppLockTimeout(AppLockTimeout.FIVE_MINUTES)

        var nowMs = 1_000L
        val manager = AppLockManager(
            preferencesRepository = prefsRepo,
            scope = scope,
            elapsedRealtimeProvider = { nowMs }
        )

        assertTrue(manager.uiState.value.isLocked)
        assertFalse(manager.uiState.value.hasUnlockedInSession)

        manager.onUnlockSucceeded()
        assertFalse(manager.uiState.value.isLocked)
        assertTrue(manager.uiState.value.hasUnlockedInSession)

        // Short backgrounding < 5m stays unlocked
        manager.onAppBackgrounded()
        nowMs += 120_000L
        manager.onAppForegrounded()
        assertFalse(manager.uiState.value.isLocked)

        // Long backgrounding >= 5m re-locks
        manager.onAppBackgrounded()
        nowMs += 300_000L
        manager.onAppForegrounded()
        assertTrue(manager.uiState.value.isLocked)
    }

    @Test
    fun externalActivityExemption_isHonoredOnceWithinTtl_andExpiresPastTtl() {
        val scope = TestScope(UnconfinedTestDispatcher())
        var nowMs = 10_000L
        val manager = AppLockManager(
            preferencesRepository = createTestPrefsRepo(scope),
            scope = scope,
            elapsedRealtimeProvider = { nowMs }
        )

        manager.onPreferencesUpdated(
            UserPreferences(
                appLockEnabled = true,
                appLockOnColdStart = true,
                appLockTimeout = AppLockTimeout.IMMEDIATE
            )
        )
        manager.onUnlockSucceeded()

        // 1. Grant exemption for Google Drive OAuth; return within 30s -> stays unlocked
        manager.grantExternalActivityExemption(ExemptionReason.DRIVE_OAUTH, ttlMs = 120_000L)
        manager.onAppBackgrounded()
        nowMs += 30_000L
        manager.onAppForegrounded()
        assertFalse(manager.uiState.value.isLocked)

        // 2. Subsequent background WITHOUT new exemption -> IMMEDIATE timeout locks immediately
        manager.onAppBackgrounded()
        nowMs += 1_000L
        manager.onAppForegrounded()
        assertTrue(manager.uiState.value.isLocked)
        manager.onUnlockSucceeded()

        // 3. Grant exemption that expires beyond TTL -> must lock
        manager.grantExternalActivityExemption(ExemptionReason.SAF_IMPORT_PICKER, ttlMs = 60_000L)
        manager.onAppBackgrounded()
        nowMs += 65_000L
        manager.onAppForegrounded()
        assertTrue(manager.uiState.value.isLocked)
    }

    @Test
    fun pauseAndResume_togglePrivacyCoverOnlyWhenLockEnabled() {
        val scope = TestScope(UnconfinedTestDispatcher())
        val manager = AppLockManager(createTestPrefsRepo(scope), scope)

        manager.onPreferencesUpdated(UserPreferences(appLockEnabled = false))
        manager.onActivityPaused()
        assertFalse(manager.uiState.value.isPrivacyCoverVisible)

        manager.onPreferencesUpdated(UserPreferences(appLockEnabled = true, appLockOnColdStart = false))
        manager.onActivityPaused()
        assertTrue(manager.uiState.value.isPrivacyCoverVisible)
        manager.onActivityResumed()
        assertFalse(manager.uiState.value.isPrivacyCoverVisible)
    }

    @Test
    fun computePreferencesLockDecision_coversColdStartAndInSessionTransitions() {
        assertEquals(
            true to false,
            computePreferencesLockDecision(
                prevEnabled = true,
                firstLoad = false,
                currentState = AppLockUiState(appLockEnabled = true, isLocked = true, hasUnlockedInSession = false),
                prefs = UserPreferences(appLockEnabled = false)
            )
        )

        assertEquals(
            false to true,
            computePreferencesLockDecision(
                prevEnabled = false,
                firstLoad = true,
                currentState = AppLockUiState(),
                prefs = UserPreferences(appLockEnabled = true, appLockOnColdStart = true)
            )
        )

        assertEquals(
            true to false,
            computePreferencesLockDecision(
                prevEnabled = false,
                firstLoad = true,
                currentState = AppLockUiState(),
                prefs = UserPreferences(appLockEnabled = true, appLockOnColdStart = false)
            )
        )

        assertEquals(
            true to false,
            computePreferencesLockDecision(
                prevEnabled = false,
                firstLoad = false,
                currentState = AppLockUiState(appLockEnabled = false, isLocked = false, hasUnlockedInSession = true),
                prefs = UserPreferences(appLockEnabled = true, appLockOnColdStart = true)
            )
        )

        assertEquals(
            false to true,
            computePreferencesLockDecision(
                prevEnabled = true,
                firstLoad = false,
                currentState = AppLockUiState(appLockEnabled = true, isLocked = true, hasUnlockedInSession = false),
                prefs = UserPreferences(appLockEnabled = true, appLockOnColdStart = true)
            )
        )
    }
}
