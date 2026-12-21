package com.rabbithole.app.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rabbithole.app.data.ReadingRepository
import com.rabbithole.app.data.settings.AppSettings
import com.rabbithole.app.data.settings.SettingsRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val repo: SettingsRepository,
    private val readingRepo: ReadingRepository,
) : ViewModel() {

    val settings: StateFlow<AppSettings> =
        repo.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    fun setThemeMode(v: Int) = viewModelScope.launch { repo.setThemeMode(v) }
    fun setUiTextScale(v: Float) = viewModelScope.launch { repo.setUiTextScale(v) }
    fun setArticleTextScale(v: Float) = viewModelScope.launch { repo.setArticleTextScale(v) }
    fun setArticleLang(v: String) = viewModelScope.launch { repo.setArticleLang(v) }
    fun setUiLang(v: String) = viewModelScope.launch { repo.setUiLang(v) }
    fun setHomeLang(v: String) = viewModelScope.launch { repo.setHomeLang(v) }
    fun setAvgWpm(v: Int) = viewModelScope.launch { repo.setAvgWpm(v) }
    fun setIdleTimeoutSec(v: Int) = viewModelScope.launch { repo.setIdleTimeoutSec(v) }
    fun setMorseCharWpm(v: Int) = viewModelScope.launch { repo.setMorseCharWpm(v) }
    fun setMorseEffectiveWpm(v: Int) = viewModelScope.launch { repo.setMorseEffectiveWpm(v) }
    fun setMorseToneHz(v: Int) = viewModelScope.launch { repo.setMorseToneHz(v) }
    fun setMorseSleepMin(v: Int) = viewModelScope.launch { repo.setMorseSleepMin(v) }
    fun setDebugMode(v: Boolean) = viewModelScope.launch { repo.setDebugMode(v) }

    /** Deletes all reading history, sessions, and the graph. */
    fun resetReadingData() = viewModelScope.launch { readingRepo.resetAll() }
}
