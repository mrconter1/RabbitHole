package com.rabbithole.app

import android.app.Application
import com.rabbithole.app.di.AppContainer

class RabbitholeApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
