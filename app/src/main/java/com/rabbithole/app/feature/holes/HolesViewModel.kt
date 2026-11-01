package com.rabbithole.app.feature.holes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rabbithole.app.data.EventLog
import com.rabbithole.app.data.LegacyEdgeClassifier
import com.rabbithole.app.data.ReadingRepository
import com.rabbithole.app.data.TopicFetcher
import com.rabbithole.app.data.local.ArticleEntity
import com.rabbithole.app.feature.graph.TopicResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HolesUi(
    val loading: Boolean = true,
    /** Holes of two or more articles, newest first. */
    val holes: List<RabbitHole> = emptyList(),
    /** Articles read on their own, outside any chain. */
    val singleReads: List<RabbitHole> = emptyList(),
    val articles: Map<String, ArticleEntity> = emptyMap(),
    /** For each article: the keys of every multi-article hole it appears in. */
    val holesOfArticle: Map<String, List<Long>> = emptyMap(),
    val topics: TopicResolver = TopicResolver(emptyList()),
)

class HolesViewModel(
    readingRepo: ReadingRepository,
    eventLog: EventLog,
    private val classifier: LegacyEdgeClassifier,
    private val topicFetcher: TopicFetcher,
) : ViewModel() {

    val ui: StateFlow<HolesUi> = combine(
        readingRepo.observeAllArticles(),
        readingRepo.observeAllSessions(),
        eventLog.observeAll(),
    ) { articles, sessions, events ->
        val all = buildRabbitHoles(articles, sessions, events, classifier.verdicts(events))
        val (multi, single) = all.partition { it.articleIds.size > 1 }
        val holesOfArticle = HashMap<String, MutableList<Long>>()
        multi.forEach { h -> h.articleIds.forEach { holesOfArticle.getOrPut(it) { mutableListOf() } += h.key } }
        HolesUi(
            loading = false,
            holes = multi.sortedByDescending { it.startedAt },
            singleReads = single.sortedByDescending { it.startedAt },
            articles = articles.associateBy { canonicalId(it.id) },
            holesOfArticle = holesOfArticle,
            topics = TopicResolver(events),
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), HolesUi())

    init {
        // Sorts old "A -> B" history into link taps vs search jumps; a no-op once done.
        viewModelScope.launch { runCatching { classifier.classifyPending() } }
        // Wikipedia's topic labels for any article that has none yet.
        viewModelScope.launch { runCatching { topicFetcher.fetchMissing(); topicFetcher.fetchMissingClasses() } }
    }
}
