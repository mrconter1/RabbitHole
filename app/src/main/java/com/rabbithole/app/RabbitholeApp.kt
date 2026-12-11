package com.rabbithole.app

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.rabbithole.app.data.remote.stripHtml
import kotlinx.coroutines.launch
import com.rabbithole.app.data.local.EventType
import com.rabbithole.app.di.AppContainer

class RabbitholeApp : Application(), ImageLoaderFactory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        ProcessLifecycleOwner.get().lifecycleScope.launch {
            runCatching { container.readingRepository.decodeStoredTitles { it.stripHtml() } }
        }
        ProcessLifecycleOwner.get().lifecycleScope.launch { runCatching { container.imageCache.prune() } }
        container.picksJobs.cancelBackgroundSchedule()
        // Whole-app foreground/background, independent of which screen is showing.
        ProcessLifecycleOwner.get().lifecycle.addObserver(LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> container.eventLog.log(EventType.APP_FOREGROUND)
                Lifecycle.Event.ON_STOP -> container.eventLog.log(EventType.APP_BACKGROUND)
                else -> {}
            }
        })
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
