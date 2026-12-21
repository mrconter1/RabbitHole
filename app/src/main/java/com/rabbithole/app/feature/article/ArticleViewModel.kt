package com.rabbithole.app.feature.article

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rabbithole.app.data.ArticleTextStore
import com.rabbithole.app.data.EventLog
import com.rabbithole.app.data.ReadingList
import com.rabbithole.app.data.ReadingRepository
import com.rabbithole.app.data.local.EventType
import com.rabbithole.app.data.local.Via
import com.rabbithole.app.data.remote.WikipediaRepository
import com.rabbithole.app.data.settings.AppSettings
import com.rabbithole.app.data.settings.SettingsRepository
import com.rabbithole.app.domain.ArticleContent
import com.rabbithole.app.domain.ArticleSummary
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.UUID

/** Staying this long at a place makes it a place that was read. */
private const val FURTHEST_DWELL_MS = 4_000L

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
    /** Where to offer a jump to: the furthest point, when this visit started well before it. */
    val furthest: Float? = null,
)

class ArticleViewModel(
    private val lang: String,
    private val title: String,
    private val fromId: String?,
    private val via: String,
    private val wikiRepo: WikipediaRepository,
    private val readingRepo: ReadingRepository,
    private val settingsRepo: SettingsRepository,
    private val eventLog: EventLog,
    private val textStore: ArticleTextStore,
    private val readingList: ReadingList,
) : ViewModel() {

    /** Ties this screen's open, pauses, scrolls and close together in the event log. */
    private val visitId = UUID.randomUUID().toString()

    private fun log(type: String, text: String? = null, value: Double? = null) =
        eventLog.log(type, articleId = articleId, visitId = visitId, text = text, value = value)

    private val _state = MutableStateFlow(ArticleUiState())
    val state: StateFlow<ArticleUiState> = _state.asStateFlow()

    // Canonical form (spaces, not underscores) so it matches the id stored for the article.
    val articleId get() = "$lang:${title.replace('_', ' ')}"

    private var settings: AppSettings = AppSettings()

    // Tracking. The clock decides what counts; see ReadingClock for the rules.
    private val clock = ReadingClock()
    private var tickerJob: Job? = null

    /** Engaged time already persisted in the DB; the live total adds the running interval. */
    private var persistedEngagedMs: Long = 0

    /** Latest scroll position reported by the screen; flushed on pause. */
    private var latestScrollProgress: Float = 0f
    /** False until the saved position has been read: leaving earlier must not overwrite it with zero. */
    private var positionKnown = false
    private var furthestJob: Job? = null
    private var scrollSaveJob: Job? = null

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
        // Live from Wikipedia when reachable, and then saved as the newest text copy.
        // Otherwise the saved copy from an earlier visit, marked with when it was saved.
        val live = wikiRepo.articleContent(lang, title)
        val content = if (live != null) {
            textStore.save(articleId, live)
            live
        } else {
            textStore.load(articleId)?.let { it.content.copy(savedCopyAt = it.savedAt) }
        }
        if (content == null) {
            _state.value = _state.value.copy(loading = false, error = "Could not load this article.")
            log(EventType.ARTICLE_LOAD_FAILED)
            return
        }
        if (live == null) log(EventType.ARTICLE_LOAD_FAILED, text = "served saved copy")
        val estimate = readingRepo.estimatedReadMs(content.wordCount, settings.avgWpm)
        // Read saved reading state BEFORE publishing content: the WebView starts
        // rendering as soon as content lands in the state, and its position restore
        // must already know where to scroll to by then.
        readingRepo.observeArticle(articleId).first()?.let {
            persistedEngagedMs = it.totalEngagedMs
            latestScrollProgress = it.scrollProgress
            if (it.furthestProgress - it.scrollProgress > 0.1f && it.furthestProgress < 0.97f) {
                _state.value = _state.value.copy(furthest = it.furthestProgress)
            }
        }
        positionKnown = true
        _state.value = _state.value.copy(
            loading = false,
            content = content,
            estimatedReadMs = estimate,
            engagedMs = liveEngagedMs(),
        )
        val now = System.currentTimeMillis()
        eventLog.log(
            EventType.ARTICLE_OPEN, articleId = articleId, visitId = visitId,
            fromArticleId = fromId, via = via, value = content.wordCount.toDouble(), at = now,
        )
        readingRepo.recordOpen(content.summary, content.wordCount, settings.avgWpm, now)
        if (!fromId.isNullOrBlank()) {
            readingRepo.recordNavigation(fromId, articleId, now)
        }
    }

    fun onSectionsParsed(sections: List<Section>) {
        _state.value = _state.value.copy(sections = sections)
    }

    fun requestPreview(title: String) {
        log(EventType.LINK_PREVIEW, text = title)
        viewModelScope.launch {
            _state.value = _state.value.copy(previewLoading = true, preview = null)
            val summary = wikiRepo.summary(lang, title)
            _state.value = _state.value.copy(previewLoading = false, preview = summary)
        }
    }

    fun dismissPreview() {
        _state.value = _state.value.copy(preview = null, previewLoading = false)
    }

    /**
     * The position the WebView should restore to when it (re)creates. Reads the live
     * in-memory value: on back-navigation this ViewModel survives on the backstack
     * while the WebView is rebuilt from scratch, so the freshest position is here,
     * not in the DB snapshot taken at load time. After process death the ViewModel
     * reloads and [load] seeds this from the DB instead.
     */
    val currentScrollProgress: Float get() = latestScrollProgress

    private var structureLogged = false

    /** The page's reading blocks; logged once per visit so viewport indexes can be resolved later. */
    fun onStructure(json: String) {
        if (structureLogged) return
        structureLogged = true
        log(EventType.ARTICLE_STRUCTURE, text = json)
    }

    /** Which blocks are on screen once a scroll settles. Recorded only, not used yet. */
    fun onViewport(first: Int, last: Int) {
        log(EventType.VIEWPORT, text = "$first:$last")
    }

    /** Called by the screen as the WebView reports scroll; also persisted throttled. */
    fun onScrollChanged(progress: Float) {
        if (!positionKnown) return
        latestScrollProgress = progress
        // Furthest only counts places the reader stayed at, not a fling to the bottom.
        furthestJob?.cancel()
        furthestJob = viewModelScope.launch {
            delay(FURTHEST_DWELL_MS)
            readingRepo.raiseFurthest(articleId, progress)
        }
        // Opportunistic save so the position survives even an abrupt process kill.
        // At most one write every 2s; the pause flush below catches the final value.
        if (scrollSaveJob?.isActive != true) {
            scrollSaveJob = viewModelScope.launch {
                delay(2_000)
                readingRepo.saveScrollProgress(articleId, latestScrollProgress)
                log(EventType.SCROLL, value = latestScrollProgress.toDouble())
            }
        }
    }

    // ---- Read tracking (driven by the screen's lifecycle and by touch idleness) ----

    /** Persisted total plus the currently running interval, if any. */
    private fun liveEngagedMs(): Long = persistedEngagedMs + clock.runningMs()

    fun setIdleTimeoutSec(sec: Int) {
        clock.idleTimeoutMs = sec * 1_000L
    }

    /**
     * "lifecycle" means the screen came to the front; anything else is a touch or scroll,
     * which only counts while the screen is in front. Idempotent while the clock runs.
     * Starts a 1s ticker so the visible engaged time counts up in real time.
     */
    fun onScreenResumed(reason: String) {
        val started = if (reason == "lifecycle") clock.toFront() else clock.activity()
        if (!started) return
        log(EventType.READ_RESUME, text = reason)
        tickerJob?.cancel()
        tickerJob = viewModelScope.launch {
            while (true) {
                _state.value = _state.value.copy(engagedMs = liveEngagedMs())
                delay(1000)
            }
        }
    }

    /** Ends the current engaged interval, if one is running, and persists it as a session. */
    fun onScreenPaused(reason: String) {
        tickerJob?.cancel()
        tickerJob = null
        scrollSaveJob?.cancel()
        furthestJob?.cancel()
        // Always remember where the user was, even if no engaged time accrued.
        // NonCancellable: when this entry is popped off the backstack, the ViewModel's
        // scope is cancelled in the same frame; these writes must still land.
        if (positionKnown) viewModelScope.launch(NonCancellable) {
            readingRepo.saveScrollProgress(articleId, latestScrollProgress)
        }
        val stretch = (if (reason == "idle") clock.idle() else clock.toBack()) ?: return
        val engaged = stretch.ms
        log(EventType.READ_PAUSE, text = reason, value = engaged.toDouble())
        if (engaged <= 0) return
        viewModelScope.launch(NonCancellable) {
            readingRepo.recordSession(articleId, stretch.start, stretch.end, engaged)
            readingRepo.observeArticle(articleId).first()?.let {
                persistedEngagedMs = it.totalEngagedMs
                _state.value = _state.value.copy(engagedMs = liveEngagedMs())
            }
        }
    }

    fun dismissFurthest() {
        _state.value = _state.value.copy(furthest = null)
    }

    /** Puts a previewed link on the reading list. */
    fun savePreview() {
        val p = _state.value.preview ?: return
        readingList.save(p.id, p.displayTitle, p.description, p.thumbnailUrl, from = Via.LINK)
        dismissPreview()
    }

    override fun onCleared() {
        log(EventType.ARTICLE_CLOSE, value = latestScrollProgress.toDouble())
    }
}
