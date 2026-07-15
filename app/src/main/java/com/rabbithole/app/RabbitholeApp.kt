package com.rabbithole.app

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.rabbithole.app.di.AppContainer

class RabbitholeApp : Application(), ImageLoaderFactory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }

    /**
     * Coil defaults to its own OkHttp with an "okhttp/x" User-Agent, which
     * upload.wikimedia.org rejects with 403. Reuse our client so the descriptive
     * User-Agent is sent and images actually load.
     */
    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .okHttpClient(container.okHttp)
            .crossfade(true)
            .build()
}
