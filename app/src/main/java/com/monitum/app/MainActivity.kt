package com.monitum.app

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.lifecycleScope
import com.monitum.app.data.preferences.AppLanguage
import com.monitum.app.ui.navigation.MonitumApp
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    private var deepLinkTaskId by mutableStateOf<String?>(null)
    private var deepLinkSubtaskId by mutableStateOf<String?>(null)
    private var deepLinkRoute by mutableStateOf<String?>(null)
    private lateinit var appContainer: com.monitum.app.di.AppContainer

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            handleIntent(intent)
        }

        appContainer = (application as MonitumApplication).container

        lifecycleScope.launch {
            appContainer.userPreferencesRepository.preferences
                .map { it.appLockEnabled && it.appLockFlagSecure }
                .distinctUntilChanged()
                .collect { secureEnabled ->
                    if (secureEnabled) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    }
                }
        }

        lifecycleScope.launch {
            appContainer.userPreferencesRepository.preferences
                .map { it.appLanguage }
                .distinctUntilChanged()
                .collect { language ->
                    val targetLocales = when (language) {
                        AppLanguage.ZH_CN -> LocaleListCompat.forLanguageTags("zh-CN")
                        AppLanguage.EN -> LocaleListCompat.forLanguageTags("en")
                        AppLanguage.SYSTEM -> LocaleListCompat.getEmptyLocaleList()
                    }
                    if (AppCompatDelegate.getApplicationLocales() != targetLocales) {
                        AppCompatDelegate.setApplicationLocales(targetLocales)
                    }
                }
        }

        setContent {
            MonitumApp(
                container = appContainer,
                deepLinkTaskId = deepLinkTaskId,
                deepLinkSubtaskId = deepLinkSubtaskId,
                deepLinkRoute = deepLinkRoute,
                onDeepLinkTaskConsumed = {
                    deepLinkTaskId = null
                    deepLinkSubtaskId = null
                },
                onDeepLinkRouteConsumed = { deepLinkRoute = null }
            )
        }
    }

    override fun onPause() {
        super.onPause()
        if (::appContainer.isInitialized) {
            appContainer.appLockManager.onActivityPaused()
        }
    }

    override fun onResume() {
        super.onResume()
        if (::appContainer.isInitialized) {
            appContainer.appLockManager.onActivityResumed()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme == "monitum" && data.host == "task") {
            deepLinkTaskId = data.lastPathSegment
            deepLinkSubtaskId = data.getQueryParameter("subtaskId")
        } else if (data.scheme == "monitum" && data.host == "backup") {
            deepLinkRoute = "backup"
        }
    }
}
