package com.rabbithole.app.feature.article

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rabbithole.app.data.ReadingRepository
import com.rabbithole.app.data.remote.WikipediaRepository
import com.rabbithole.app.data.settings.AppSettings
import com.rabbithole.app.data.settings.SettingsRepository
import com.rabbithole.app.domain.ArticleContent
import com.rabbithole.app.domain.ArticleSummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

data class Section(val anchor: String, val title: String, val level: Int)

data class ArticleUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val content: ArticleContent? = null,
    val sections: List<Section> = emptyList(),
    val articleTextScale: Float = 1f,
    val preview: ArticleSummary? = null,
    val previewLoading: Boolean = false,
    val debugMode: Boolean = false,
    val engagedMs: Long = 0,
    val estimatedReadMs: Long = 0,
)

class ArticleViewModel(
    private val lang: String,
    private val title: String,
    private val fromId: String?,
    private val wikiRepo: WikipediaRepository,
    private val readingRepo: ReadingRepository,
    private val settingsRepo: SettingsRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(ArticleUiState())
    val state: StateFlow<ArticleUiState> = _state.asStateFlow()

    val articleId get() = "$lang:$title"

    private var settings: AppSettings = AppSettings()

    // Tracking
    private var resumeAt: Long? = null
    private var sessionStart: Long = 0

    init {
        viewModelScope.launch {
            settings = settingsRepo.settings.first()
            _state.value = _state.value.copy(
                articleTextScale = settings.articleTextScale,
                debugMode = settings.debugMode,
            )
            load()
        }
    }

    private suspend fun load() {
        _state.value = _state.value.copy(loading = true, error = null)
        val content = wikiRepo.articleContent(lang, title)
        if (content == null) {
            _state.value = _state.value.copy(loading = false, error = "Could not load this article.")
            return
        }
        val estimate = readingRepo.estimatedReadMs(content.wordCount, settings.avgWpm)
        _state.value = _state.value.copy(
            loading = false,
            content = content,
            estimatedReadMs = estimate,
        )
        val now = System.currentTimeMillis()
        readingRepo.recordOpen(content.summary, content.wordCount, settings.avgWpm, now)
        readingRepo.observeArticle(articleId).first()?.let {
            _state.value = _state.value.copy(engagedMs = it.totalEngagedMs)
        }
        if (!fromId.isNullOrBlank()) {
            readingRepo.recordNavigation(fromId, articleId, now)
        }
    }

    fun onSectionsParsed(sections: List<Section>) {
        _state.value = _state.value.copy(sections = sections)
    }

    fun requestPreview(title: String) {
        viewModelScope.launch {
            _state.value = _state.value.copy(previewLoading = true, preview = null)
            val summary = wikiRepo.summary(lang, title)
            _state.value = _state.value.copy(previewLoading = false, preview = summary)
        }
    }

    fun dismissPreview() {
        _state.value = _state.value.copy(preview = null, previewLoading = false)
    }

    // ---- Read tracking (driven by the screen's lifecycle) ----

    fun onScreenResumed() {
        val now = System.currentTimeMillis()
        resumeAt = now
        if (sessionStart == 0L) sessionStart = now
    }

    fun onScreenPaused() {
        val start = resumeAt ?: return
        resumeAt = null
        val now = System.currentTimeMillis()
        val engaged = now - start
        if (engaged <= 0) return
        viewModelScope.launch {
            readingRepo.recordSession(articleId, sessionStart, now, engaged)
            readingRepo.observeArticle(articleId).first()?.let {
                _state.value = _state.value.copy(engagedMs = it.totalEngagedMs)
            }
        }
    }
}
