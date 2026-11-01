package com.rabbithole.app.feature.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.rabbithole.app.data.ReadingRepository
import com.rabbithole.app.data.local.ArticleEntity
import com.rabbithole.app.di.containerFactory
import com.rabbithole.app.di.rememberContainer
import com.rabbithole.app.feature.holes.canonicalId
import com.rabbithole.app.ui.common.ArticleThumb
import com.rabbithole.app.ui.common.formatDuration
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

const val TOP_READ_COUNT = 25

data class TopRead(val article: ArticleEntity, val engagedMs: Long, val readings: Int)

/**
 * The [TOP_READ_COUNT] articles with the most reading time, all visits together. Summed
 * from sessions by canonical id, so time logged under an old underscore id still counts.
 */
class TopReadViewModel(repo: ReadingRepository) : ViewModel() {
    val top: StateFlow<List<TopRead>> = combine(repo.observeAllArticles(), repo.observeAllSessions()) { articles, sessions ->
        val byId = articles.associateBy { canonicalId(it.id) }
        sessions.groupBy { canonicalId(it.articleId) }
            .mapNotNull { (id, s) ->
                byId[id]?.let { TopRead(it, s.sumOf { x -> x.engagedMs }, mergeReadingCount(s.map { x -> x.startedAt to x.endedAt })) }
            }
            .sortedByDescending { it.engagedMs }
            .take(TOP_READ_COUNT)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
}

/** Readings as on the article page: stretches with breaks under [SITTING_GAP_MS] count once. */
private fun mergeReadingCount(spans: List<Pair<Long, Long>>): Int {
    var count = 0
    var end = Long.MIN_VALUE
    for ((s, e) in spans.sortedBy { it.first }) {
        if (count == 0 || s - end > SITTING_GAP_MS) count++
        end = maxOf(end, e)
    }
    return count
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopReadScreen(onBack: () -> Unit, onOpenDetail: (articleId: String) -> Unit) {
    val container = rememberContainer()
    val vm: TopReadViewModel = viewModel(factory = containerFactory(container) { TopReadViewModel(it.readingRepository) })
    val top by vm.top.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Longest read")
                        Text(
                            "Top $TOP_READ_COUNT by total reading time",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            itemsIndexed(top, key = { _, t -> t.article.id }) { i, t ->
                Row(
                    Modifier.fillMaxWidth().clickable { onOpenDetail(t.article.id) }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${i + 1}",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.End,
                        modifier = Modifier.width(28.dp),
                    )
                    ArticleThumb(
                        title = t.article.displayTitle,
                        url = t.article.thumbnailUrl,
                        modifier = Modifier.padding(start = 10.dp).size(48.dp).clip(RoundedCornerShape(10.dp)),
                        monogramSize = 20.sp,
                    )
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(t.article.displayTitle, style = MaterialTheme.typography.titleSmall,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (t.readings == 1) "1 reading" else "${t.readings} readings",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(formatDuration(t.engagedMs), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary)
                }
            }
            item { Box(Modifier.padding(24.dp).background(MaterialTheme.colorScheme.background)) }
        }
    }
}
