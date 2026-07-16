package com.rabbithole.app.feature.article

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rabbithole.app.data.ReadingRepository
import com.rabbithole.app.data.remote.WikipediaRepository
import com.rabbithole.app.data.settings.AppSettings
import com.rabbithole.app.data.settings.SettingsRepository
import com.rabbithole.app.domain.ArticleContent
import com.rabbithole.app.domain.ArticleSummary
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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
    /** Saved reading position (0..1) to restore when the article renders. */
    val restoredScrollProgress: Float = 0f,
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

    // Tracking. `resumeAt` doubles as the paused/active flag: null means paused (either
    // backgrounded or idle), non-null holds the start of the current engaged interval.
    private var resumeAt: Long? = null
    private var tickerJob: Job? = null

    /** Engaged time already persisted in the DB; the live total adds the running interval. */
    private var persistedEngagedMs: Long = 0

    /** Latest scroll position reported by the screen; flushed on pause. */
    private var latestScrollProgress: Float = 0f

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
            persistedEngagedMs = it.totalEngagedMs
            latestScrollProgress = it.scrollProgress
            _state.value = _state.value.copy(
                engagedMs = liveEngagedMs(),
                restoredScrollProgress = it.scrollProgress,
            )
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

    /** Called by the screen as the WebView reports scroll; flushed to the DB on pause. */
    fun onScrollChanged(progress: Float) {
        latestScrollProgress = progress
    }

    // ---- Read tracking (driven by the screen's lifecycle and by touch idleness) ----

    /** Persisted total plus the currently running interval, if any. */
    private fun liveEngagedMs(): Long =
        persistedEngagedMs + (resumeAt?.let { System.currentTimeMillis() - it } ?: 0L)

    /**
     * Marks the start of an engaged interval. Idempotent: a screen-lifecycle resume and an
     * idle-timeout resume can both fire without one clobbering the other's start time.
     * Starts a 1s ticker so the visible engaged time counts up in real time.
     */
    fun onScreenResumed() {
        if (resumeAt != null) return
        resumeAt = System.currentTimeMillis()
        tickerJob?.cancel()
        tickerJob = viewModelScope.launch {
            while (true) {
                _state.value = _state.value.copy(engagedMs = liveEngagedMs())
                delay(1000)
            }
        }
    }

    /** Ends the current engaged interval, if one is running, and persists it as a session. */
    fun onScreenPaused() {
        tickerJob?.cancel()
        tickerJob = null
        // Always remember where the user was, even if no engaged time accrued.
        viewModelScope.launch { readingRepo.saveScrollProgress(articleId, latestScrollProgress) }
        val start = resumeAt ?: return
        resumeAt = null
        val now = System.currentTimeMillis()
        val engaged = now - start
        if (engaged <= 0) return
        viewModelScope.launch {
            readingRepo.recordSession(articleId, start, now, engaged)
            readingRepo.observeArticle(articleId).first()?.let {
                persistedEngagedMs = it.totalEngagedMs
                _state.value = _state.value.copy(engagedMs = liveEngagedMs())
            }
        }
    }
}
