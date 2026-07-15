package com.rabbithole.app.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rabbithole.app.data.ReadingRepository
import com.rabbithole.app.data.local.ArticleEntity
import com.rabbithole.app.data.remote.WikipediaRepository
import com.rabbithole.app.data.settings.SettingsRepository
import com.rabbithole.app.domain.ArticleSummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class FeaturedUi(
    val loading: Boolean = true,
    val articles: List<ArticleSummary> = emptyList(),
    val error: String? = null,
)

class HomeViewModel(
    private val wikiRepo: WikipediaRepository,
    readingRepo: ReadingRepository,
    settingsRepo: SettingsRepository,
) : ViewModel() {

    val homeLang: StateFlow<String> = settingsRepo.settings
        .map { it.homeLang }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "en")

    val recent: StateFlow<List<ArticleEntity>> = readingRepo.observeRecent(30)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _featured = MutableStateFlow(FeaturedUi())
    val featured: StateFlow<FeaturedUi> = _featured.asStateFlow()

    init {
        viewModelScope.launch {
            homeLang.collect { lang -> loadFeatured(lang) }
        }
    }

    fun refresh() {
        viewModelScope.launch { loadFeatured(homeLang.value) }
    }

    private suspend fun loadFeatured(lang: String) {
        _featured.value = FeaturedUi(loading = true)
        val list = wikiRepo.featured(lang)
        _featured.value = if (list.isEmpty()) {
            FeaturedUi(loading = false, error = "Couldn't load featured articles.")
        } else {
            FeaturedUi(loading = false, articles = list)
        }
    }

    suspend fun search(lang: String, query: String) = wikiRepo.search(lang, query)
}
