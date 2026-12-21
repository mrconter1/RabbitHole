package com.rabbithole.app.feature.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rabbithole.app.data.ReadingRepository
import com.rabbithole.app.data.local.ArticleEntity
import com.rabbithole.app.data.local.ReadingSessionEntity
import com.rabbithole.app.data.settings.SettingsRepository
import com.rabbithole.app.feature.graph.Topic
import com.rabbithole.app.data.EventLog
import com.rabbithole.app.data.LegacyEdgeClassifier
import com.rabbithole.app.data.TopicFetcher
import com.rabbithole.app.feature.holes.buildRabbitHoles
import com.rabbithole.app.feature.graph.TopicResolver
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.util.Calendar

data class DayBar(val label: String, val minutes: Double)

data class StatsUi(
    val totalMinutes: Double = 0.0,
    val articleCount: Int = 0,
    val wordsRead: Long = 0,
    val bookPages: Int = 0,
    val books: Double = 0.0,
    val streakDays: Int = 0,
    val weekly: List<DayBar> = emptyList(),
    val variant: CategoryVariant = CategoryVariant.SubjectKind,
    /** Level-1 category groups for [variant], most read first. */
    val groups: List<CategoryGroup> = emptyList(),
    val records: List<RecordStat> = emptyList(),
    val insights: InsightsUi = InsightsUi(),
)

private const val WORDS_PER_PAGE = 300.0
private const val WORDS_PER_BOOK = 90_000.0

class StatsViewModel(
    repo: ReadingRepository,
    private val settingsRepo: SettingsRepository,
    eventLog: EventLog,
    topicFetcher: TopicFetcher,
    classifier: LegacyEdgeClassifier,
) : ViewModel() {

    val ui: StateFlow<StatsUi> = combine(
        eventLog.observeAll(),
        repo.observeArticleCount(),
        repo.observeAllSessions(),
        repo.observeAllArticles(),
        settingsRepo.settings,
    ) { events, count, sessions, articles, settings ->
        // From sessions, not the per-article totals: sessions also cover time logged
        // under a non-canonical id ("Falkland_Islands") before ids were normalized.
        val minutes = sessions.sumOf { it.engagedMs } / 60_000.0
        val topicResolver = TopicResolver(events)
        val variant = CategoryVariant.entries.getOrElse(settings.categoryVariant) { CategoryVariant.SubjectKind }
        val wordsRead = (minutes * settings.avgWpm).toLong()
        StatsUi(
            totalMinutes = minutes,
            articleCount = count,
            wordsRead = wordsRead,
            bookPages = (wordsRead / WORDS_PER_PAGE).toInt(),
            books = wordsRead / WORDS_PER_BOOK,
            streakDays = computeStreak(sessions),
            weekly = computeWeekly(sessions),
            variant = variant,
            groups = topLevelGroups(articles, topicResolver, variant),
            insights = Insights.build(
                articles, sessions, events, System.currentTimeMillis(),
                stoppedAt = { Insights.lastSection(events, it) },
                subjectOf = { topicResolver.subjectOf(it).label },
            ),
            records = computeRecords(
                sessions, articles,
                buildRabbitHoles(articles, sessions, events, classifier.verdicts(events)),
            ),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), StatsUi())

    fun setVariant(v: CategoryVariant) = viewModelScope.launch { settingsRepo.setCategoryVariant(v.ordinal) }

    init {
        viewModelScope.launch { runCatching { topicFetcher.fetchMissing(); topicFetcher.fetchMissingClasses() } }
    }


    private fun dayKey(cal: Calendar): Long {
        val c = cal.clone() as Calendar
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    private fun computeStreak(sessions: List<ReadingSessionEntity>): Int {
        if (sessions.isEmpty()) return 0
        val days = sessions.map {
            val c = Calendar.getInstance(); c.timeInMillis = it.startedAt; dayKey(c)
        }.toSet()
        var streak = 0
        val cursor = Calendar.getInstance()
        // If nothing today, streak can still count from yesterday.
        if (dayKey(cursor) !in days) cursor.add(Calendar.DAY_OF_YEAR, -1)
        while (dayKey(cursor) in days) {
            streak++
            cursor.add(Calendar.DAY_OF_YEAR, -1)
        }
        return streak
    }

    private fun computeWeekly(sessions: List<ReadingSessionEntity>): List<DayBar> {
        val labels = arrayOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
        val cursor = Calendar.getInstance()
        cursor.add(Calendar.DAY_OF_YEAR, -6)
        val keyToIndex = HashMap<Long, Int>()
        val result = ArrayList<DayBar>()
        for (i in 0..6) {
            val key = dayKey(cursor)
            val label = labels[cursor.get(Calendar.DAY_OF_WEEK) - 1]
            keyToIndex[key] = i
            result.add(DayBar(label, 0.0))
            cursor.add(Calendar.DAY_OF_YEAR, 1)
        }
        for (s in sessions) {
            val c = Calendar.getInstance(); c.timeInMillis = s.startedAt
            val idx = keyToIndex[dayKey(c)] ?: continue
            result[idx] = result[idx].copy(minutes = result[idx].minutes + s.engagedMs / 60_000.0)
        }
        return result
    }
}
