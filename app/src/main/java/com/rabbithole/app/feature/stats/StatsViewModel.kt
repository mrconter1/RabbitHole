package com.rabbithole.app.feature.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rabbithole.app.data.ReadingRepository
import com.rabbithole.app.data.local.ReadingSessionEntity
import com.rabbithole.app.data.settings.SettingsRepository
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
)

private const val WORDS_PER_PAGE = 300.0
private const val WORDS_PER_BOOK = 90_000.0

class StatsViewModel(
    repo: ReadingRepository,
    settingsRepo: SettingsRepository,
) : ViewModel() {

    val ui: StateFlow<StatsUi> = combine(
        repo.observeTotalEngagedMs(),
        repo.observeArticleCount(),
        repo.observeAllSessions(),
        settingsRepo.settings,
    ) { engagedMs, count, sessions, settings ->
        val minutes = engagedMs / 60_000.0
        val wordsRead = (minutes * settings.avgWpm).toLong()
        StatsUi(
            totalMinutes = minutes,
            articleCount = count,
            wordsRead = wordsRead,
            bookPages = (wordsRead / WORDS_PER_PAGE).toInt(),
            books = wordsRead / WORDS_PER_BOOK,
            streakDays = computeStreak(sessions),
            weekly = computeWeekly(sessions),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), StatsUi())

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
