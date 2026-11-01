package com.rabbithole.app.feature.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.rabbithole.app.data.EventLog
import com.rabbithole.app.data.ReadingRepository
import com.rabbithole.app.data.local.ArticleEntity
import com.rabbithole.app.di.containerFactory
import com.rabbithole.app.di.rememberContainer
import com.rabbithole.app.feature.graph.Topic
import com.rabbithole.app.feature.graph.TopicResolver
import com.rabbithole.app.ui.common.ArticleThumb
import com.rabbithole.app.ui.common.formatDuration
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class SubtopicStat(val name: String, val engagedMs: Long, val articles: Int)

data class CategoryUi(
    val totalMs: Long = 0,
    val subtopics: List<SubtopicStat> = emptyList(),
    /** Most read first. */
    val articles: List<Pair<ArticleEntity, String>> = emptyList(),
)

class CategoryViewModel(topic: Topic, repo: ReadingRepository, eventLog: EventLog) : ViewModel() {
    val ui: StateFlow<CategoryUi> = combine(repo.observeAllArticles(), eventLog.observeAll()) { articles, events ->
        val topics = TopicResolver(events)
        val mine = articles.filter { topics.topicOf(it) == topic }
            .map { it to topics.subtopicOf(it) }
            .sortedByDescending { it.first.totalEngagedMs }
        CategoryUi(
            totalMs = mine.sumOf { it.first.totalEngagedMs },
            subtopics = mine.groupBy { it.second }
                .map { (name, list) -> SubtopicStat(name, list.sumOf { it.first.totalEngagedMs }, list.size) }
                .sortedWith(compareByDescending<SubtopicStat> { it.engagedMs }.thenByDescending { it.articles }),
            articles = mine,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), CategoryUi())
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryScreen(
    topic: Topic,
    onBack: () -> Unit,
    onOpenDetail: (articleId: String) -> Unit,
) {
    val container = rememberContainer()
    val vm: CategoryViewModel = viewModel(
        key = "category:${topic.name}",
        factory = containerFactory(container) { CategoryViewModel(topic, it.readingRepository, it.eventLog) },
    )
    val ui by vm.ui.collectAsStateWithLifecycle()
    val color = Color(topic.colorArgb)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(topic.label)
                        Text(
                            "${formatDuration(ui.totalMs)} · ${ui.articles.size} articles",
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
            if (ui.subtopics.isNotEmpty()) {
                item {
                    Text("Subcategories", style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp))
                }
                val max = (ui.subtopics.maxOf { it.engagedMs }).coerceAtLeast(1L)
                items(ui.subtopics, key = { "s:" + it.name }) { s ->
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(s.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            Text(
                                "${formatDuration(s.engagedMs)} · ${s.articles}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Box(
                            Modifier.padding(top = 4.dp).fillMaxWidth().height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                        ) {
                            Box(
                                Modifier.fillMaxHeight()
                                    .fillMaxWidth((s.engagedMs.toFloat() / max).coerceAtLeast(0.02f))
                                    .background(color),
                            )
                        }
                    }
                }
            }
            item {
                Text("Most read", style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 8.dp))
            }
            items(ui.articles, key = { "a:" + it.first.id }) { (a, sub) ->
                Row(
                    Modifier.fillMaxWidth().clickable { onOpenDetail(a.id) }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ArticleThumb(
                        title = a.displayTitle,
                        url = a.thumbnailUrl,
                        modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)),
                        monogramSize = 20.sp,
                    )
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(a.displayTitle, style = MaterialTheme.typography.titleSmall,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(sub, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(formatDuration(a.totalEngagedMs), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary)
                }
            }
            item { Box(Modifier.padding(24.dp)) }
        }
    }
}
