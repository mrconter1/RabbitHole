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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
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
import com.rabbithole.app.feature.graph.TopicResolver
import com.rabbithole.app.ui.common.ArticleThumb
import com.rabbithole.app.ui.common.formatDuration
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class CategoryUi(
    val totalMs: Long = 0,
    val count: Int = 0,
    /** Level-2 groups with their articles, most read first. */
    val groups: List<CategoryGroup> = emptyList(),
    /** Region tag per article id, where Wikipedia gives one. */
    val regions: Map<String, String> = emptyMap(),
)

class CategoryViewModel(
    variant: CategoryVariant,
    key: String,
    repo: ReadingRepository,
    eventLog: EventLog,
) : ViewModel() {
    val ui: StateFlow<CategoryUi> = combine(repo.observeAllArticles(), eventLog.observeAll()) { articles, events ->
        val r = TopicResolver(events)
        val groups = subGroups(articles, r, variant, key)
        val all = groups.flatMap { it.articles }
        CategoryUi(
            totalMs = groups.sumOf { it.engagedMs },
            count = all.size,
            groups = groups,
            regions = all.mapNotNull { a -> r.regionOf(a)?.let { a.id to it } }.toMap(),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), CategoryUi())
}

/**
 * Without [subKey]: one level-1 category as a list of its level-2 groups, each a row
 * with time and count that opens it. With [subKey]: that level-2 group's articles by
 * reading time, with a region tag where known.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryScreen(
    variant: CategoryVariant,
    key: String,
    subKey: String?,
    onBack: () -> Unit,
    onOpenSub: (subKey: String) -> Unit,
    onOpenDetail: (articleId: String) -> Unit,
) {
    val container = rememberContainer()
    val vm: CategoryViewModel = viewModel(
        key = "category:${variant.name}:$key",
        factory = containerFactory(container) { CategoryViewModel(variant, key, it.readingRepository, it.eventLog) },
    )
    val ui by vm.ui.collectAsStateWithLifecycle()
    val parent = topLevelLabel(variant, key)?.first ?: key
    val sub = subKey?.let { k -> ui.groups.firstOrNull { it.key == k } }
    val title = sub?.label ?: parent
    val subtitle = if (sub != null) {
        "$parent · ${formatDuration(sub.engagedMs)} · ${sub.articles.size} articles"
    } else {
        "${formatDuration(ui.totalMs)} · ${ui.count} articles · ${variant.label}"
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(title)
                        Text(
                            subtitle,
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
            if (subKey != null) {
                items(sub?.articles.orEmpty(), key = { it.id }) { a ->
                    ArticleRow(a, ui.regions[a.id], onClick = { onOpenDetail(a.id) })
                }
            } else {
                val max = (ui.groups.maxOfOrNull { it.engagedMs } ?: 0L).coerceAtLeast(1L)
                items(ui.groups, key = { it.key }) { g -> GroupRow(g, max, onClick = { onOpenSub(g.key) }) }
            }
            item { Box(Modifier.padding(24.dp)) }
        }
    }
}

@Composable
private fun GroupRow(g: CategoryGroup, maxMs: Long, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(Color(g.colorArgb)))
            Text("  " + g.label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text(
                "${formatDuration(g.engagedMs)} · ${g.articles.size}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Icon(
                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // The group's three most-read articles, so the row says what is inside.
        Text(
            g.articles.take(3).joinToString(", ") { it.displayTitle },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 18.dp, top = 2.dp),
        )
        Box(
            Modifier.padding(start = 18.dp, top = 6.dp).fillMaxWidth().height(5.dp)
                .clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Box(
                Modifier.fillMaxHeight().fillMaxWidth((g.engagedMs.toFloat() / maxMs).coerceAtLeast(0.02f))
                    .background(Color(g.colorArgb)),
            )
        }
    }
}

@Composable
private fun ArticleRow(a: ArticleEntity, region: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArticleThumb(
            title = a.displayTitle,
            url = a.thumbnailUrl,
            modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)),
            monogramSize = 20.sp,
        )
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(a.displayTitle, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (region != null) {
                Text(
                    region,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                )
            }
        }
        Text(formatDuration(a.totalEngagedMs), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary)
    }
}
