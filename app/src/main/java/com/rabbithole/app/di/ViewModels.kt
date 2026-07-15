package com.rabbithole.app.di

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.rabbithole.app.RabbitholeApp

/** Obtain the app-wide [AppContainer] from within a composable. */
@Composable
fun rememberContainer(): AppContainer {
    val app = LocalContext.current.applicationContext as RabbitholeApp
    return app.container
}

/** Build a [ViewModelProvider.Factory] for a single ViewModel type from the container. */
inline fun <reified VM : ViewModel> containerFactory(
    container: AppContainer,
    crossinline build: (AppContainer) -> VM,
): ViewModelProvider.Factory = viewModelFactory {
    initializer { build(container) }
}
