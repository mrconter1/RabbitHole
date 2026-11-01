package com.rabbithole.app.feature.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.rabbithole.app.data.ReadingRepository
import com.rabbithole.app.data.local.ArticleEntity
import com.rabbithole.app.data.local.ReadingSessionEntity
import com.rabbithole.app.di.containerFactory
import com.rabbithole.app.feature.stats.SITTING_GAP_MS
import com.rabbithole.app.di.rememberContainer
import com.rabbithole.app.ui.common.formatDuration
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ArticleDetailViewModel(
    private val articleId: String,
    repo: ReadingRepository,
) : ViewModel() {
    val article: StateFlow<ArticleEntity?> =
        repo.observeArticle(articleId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    /**
     * Readings as a person would count them: the stored rows are the stretches between
     * pauses (screen off, idle timer, a quick detour), so stretches with breaks shorter
     * than [SITTING_GAP_MS] are merged into one reading. Readings under a second (a page
     * flicked past) are hidden. The raw rows are untouched in the database.
     */
    val sessions: StateFlow<List<MergedReading>> =
        repo.observeSessionsFor(articleId).map { all -> mergeReadings(all).filter { it.engagedMs >= 1_000 } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
}

data class MergedReading(val startedAt: Long, val endedAt: Long, val engagedMs: Long, val parts: Int)

/** Newest first. */
fun mergeReadings(sessions: List<ReadingSessionEntity>): List<MergedReading> {
    val out = ArrayList<MergedReading>()
    for (s in sessions.sortedBy { it.startedAt }) {
        val last = out.lastOrNull()
        if (last != null && s.startedAt - last.endedAt <= SITTING_GAP_MS) {
            out[out.lastIndex] = last.copy(
                endedAt = maxOf(last.endedAt, s.endedAt),
                engagedMs = last.engagedMs + s.engagedMs,
                parts = last.parts + 1,
            )
        } else {
            out += MergedReading(s.startedAt, s.endedAt, s.engagedMs, 1)
        }
    }
    return out.reversed()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArticleDetailScreen(
    articleId: String,
    onBack: () -> Unit,
    onOpenArticle: (lang: String, title: String) -> Unit,
) {
    val container = rememberContainer()
    val vm: ArticleDetailViewModel = viewModel(
        key = "detail:$articleId",
        factory = containerFactory(container) { ArticleDetailViewModel(articleId, it.readingRepository) },
    )
    val article by vm.article.collectAsStateWithLifecycle()
    val sessions by vm.sessions.collectAsStateWithLifecycle()
    val dateFmt = remember { SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault()) }
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(article?.displayTitle ?: "Article", maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        val a = article
        if (a == null) {
            Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }
        val progress = if (a.estimatedReadMs > 0) a.totalEngagedMs.toFloat() / a.estimatedReadMs else 0f

        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            item {
                a.thumbnailUrl?.let {
                    AsyncImage(
                        model = it, contentDescription = null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp)
                            .background(Color.Black),
                        contentScale = ContentScale.Fit,
                    )
                }
            }
            item {
                Column(Modifier.padding(16.dp)) {
                    a.description?.let {
                        Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyLarge)
                    }
                    Text(
                        "Read progress: ${(progress * 100).toInt()}%",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(top = 16.dp),
                    )
                    LinearProgressIndicator(
                        progress = { progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    )
                    StatLine("Time engaged", formatDuration(a.totalEngagedMs))
                    StatLine("Estimated read time", formatDuration(a.estimatedReadMs))
                    StatLine("Word count", a.wordCount.toString())
                    StatLine("Times opened", a.openCount.toString())
                    StatLine("First read", dateFmt.format(Date(a.firstReadAt)))
                    StatLine("Last read", dateFmt.format(Date(a.lastReadAt)))
                    Button(
                        onClick = { onOpenArticle(a.lang, a.title) },
                        modifier = Modifier.padding(top = 16.dp),
                    ) { Text("Open article") }
                    Text(
                        "Readings (${sessions.size})",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(top = 24.dp, bottom = 4.dp),
                    )
                }
            }
            items(sessions) { s ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
                        Text(
                            dateFmt.format(Date(s.startedAt)) + "–" + timeFmt.format(Date(s.endedAt)),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (s.parts > 1) {
                            Text(
                                "${s.parts} stretches, short breaks not counted",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Text(formatDuration(s.engagedMs), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
            }
        }
    }
}

@Composable
private fun StatLine(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}
