package com.rabbithole.app.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rabbithole.app.data.ReadingRepository
import com.rabbithole.app.data.Recommendation
import com.rabbithole.app.data.Recommender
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

data class RecommendUi(
    val available: Boolean = false,
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val profile: String = "",
    val summary: String = "",
    val items: List<Recommendation> = emptyList(),
    val error: String? = null,
)

class HomeViewModel(
    private val wikiRepo: WikipediaRepository,
    private val readingRepo: ReadingRepository,
    settingsRepo: SettingsRepository,
    private val recommender: Recommender,
) : ViewModel() {

    val homeLang: StateFlow<String> = settingsRepo.settings
        .map { it.homeLang }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "en")

    val recent: StateFlow<List<ArticleEntity>> = readingRepo.observeRecent(30)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _featured = MutableStateFlow(FeaturedUi())
    val featured: StateFlow<FeaturedUi> = _featured.asStateFlow()

    private val _picks = MutableStateFlow(
        recommender.cached().let {
            RecommendUi(available = recommender.hasKey, profile = it?.profile.orEmpty(), summary = it?.summary.orEmpty(), items = it?.items.orEmpty())
        }
    )
    val picks: StateFlow<RecommendUi> = _picks.asStateFlow()

    init {
        viewModelScope.launch {
            homeLang.collect { lang -> loadFeatured(lang) }
        }
        viewModelScope.launch {
            val count = readingRepo.allArticles().size
            if (recommender.hasKey && count > 0 && recommender.isStale(recommender.cached(), count)) refreshPicks()
        }
    }

    /** Asks for a fresh set of suggestions; the current ones stay visible until it lands. */
    fun refreshPicks() {
        if (_picks.value.loading || _picks.value.loadingMore) return
        _picks.value = _picks.value.copy(loading = true, error = null)
        viewModelScope.launch {
            _picks.value = runCatching { recommender.refresh() }.fold(
                onSuccess = { _picks.value.copy(loading = false, profile = it.profile, summary = it.summary, items = it.items) },
                onFailure = { _picks.value.copy(loading = false, error = it.message ?: "Couldn't get suggestions.") },
            )
        }
    }

    /** Appends another page of suggestions for the same profile, no repeats. */
    fun loadMorePicks() {
        if (_picks.value.loading || _picks.value.loadingMore) return
        _picks.value = _picks.value.copy(loadingMore = true, error = null)
        viewModelScope.launch {
            _picks.value = runCatching { recommender.loadMore() }.fold(
                onSuccess = { _picks.value.copy(loadingMore = false, profile = it.profile, items = it.items) },
                onFailure = { _picks.value.copy(loadingMore = false, error = it.message ?: "Couldn't get more suggestions.") },
            )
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
