package com.monitum.app.di

import android.content.Context
import com.monitum.app.data.local.db.MonitumDatabase
import com.monitum.app.data.preferences.UserPreferencesRepository
import com.monitum.app.data.repository.MonitumRepository

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: MonitumDatabase by lazy {
        MonitumDatabase.create(appContext)
    }

    val userPreferencesRepository: UserPreferencesRepository by lazy {
        UserPreferencesRepository(appContext)
    }

    val repository: MonitumRepository by lazy {
        MonitumRepository(database)
    }
}
