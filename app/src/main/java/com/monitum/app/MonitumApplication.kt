package com.monitum.app

import android.app.Application
import com.monitum.app.di.AppContainer

class MonitumApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
