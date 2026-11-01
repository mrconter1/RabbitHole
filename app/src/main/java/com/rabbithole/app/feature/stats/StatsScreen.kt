package com.rabbithole.app.feature.stats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import com.rabbithole.app.feature.graph.Topic
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.rabbithole.app.di.containerFactory
import com.rabbithole.app.di.rememberContainer
import com.rabbithole.app.ui.common.FloatingScrollbar
import com.rabbithole.app.ui.common.formatDuration
import androidx.compose.ui.text.style.TextOverflow

@Composable
fun StatsScreen(
    onOpenTopic: (Topic) -> Unit,
    onOpenDetail: (articleId: String) -> Unit,
    onOpenHole: (key: Long) -> Unit,
) {
    val container = rememberContainer()
    val vm: StatsViewModel = viewModel(
        factory = containerFactory(container) { StatsViewModel(it.readingRepository, it.settingsRepository, it.eventLog, it.topicFetcher, it.legacyEdgeClassifier) },
    )
    val s by vm.ui.collectAsStateWithLifecycle()
    val scrollState = rememberScrollState()

    Box(Modifier.fillMaxWidth()) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(scrollState).padding(bottom = 32.dp),
    ) {
        Text("Your reading", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(16.dp))

        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), Arrangement.spacedBy(12.dp)) {
            StatCard("Minutes read", String.format("%.0f", s.totalMinutes), Modifier.weight(1f), highlight = true)
            StatCard("Articles", s.articleCount.toString(), Modifier.weight(1f), highlight = true)
        }
        Row(Modifier.fillMaxWidth().padding(12.dp), Arrangement.spacedBy(12.dp)) {
            StatCard("Book pages", s.bookPages.toString(), Modifier.weight(1f))
            StatCard("Books", String.format("%.2f", s.books), Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), Arrangement.spacedBy(12.dp)) {
            StatCard("Day streak", s.streakDays.toString(), Modifier.weight(1f))
            StatCard("Words read", s.wordsRead.toString(), Modifier.weight(1f))
        }

        if (s.records.isNotEmpty()) {
            Text("Records", style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 4.dp))
            s.records.forEach { r ->
                RecordRow(r, onClick = when {
                    r.articleId != null -> { { onOpenDetail(r.articleId) } }
                    r.holeKey != null -> { { onOpenHole(r.holeKey) } }
                    else -> null
                })
            }
        }

        Text("This week", style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 8.dp))
        WeeklyChart(s)

        if (s.topics.isNotEmpty()) {
            Text("By topic", style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 10.dp))
            TopicBreakdown(s.topics, onOpenTopic)
        }
    }
    FloatingScrollbar(
        state = scrollState,
        modifier = Modifier.align(Alignment.TopEnd).fillMaxHeight().padding(vertical = 8.dp),
    )
    }
}

@Composable
private fun RecordRow(r: RecordStat, onClick: (() -> Unit)?) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(r.label, style = MaterialTheme.typography.titleSmall)
            Text(
                r.detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            r.ms?.let { formatDuration(it) } ?: "${r.count} ${r.countUnit}",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}

@Composable
private fun StatCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    highlight: Boolean = false,
) {
    Card(
        modifier,
        colors = if (highlight) {
            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        } else {
            CardDefaults.cardColors()
        },
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary)
            Text(label, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun TopicBreakdown(topics: List<TopicStat>, onOpenTopic: (Topic) -> Unit) {
    // Stacked share-of-time bar.
    val withTime = topics.filter { it.fraction > 0f }
    if (withTime.isNotEmpty()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .height(12.dp)
                .clip(RoundedCornerShape(6.dp)),
        ) {
            withTime.forEach { t ->
                Box(
                    Modifier
                        .weight(t.fraction)
                        .fillMaxHeight()
                        .background(Color(t.topic.colorArgb)),
                )
            }
        }
    }
    Column(Modifier.padding(top = 8.dp)) {
        topics.forEach { t ->
            Row(
                Modifier.fillMaxWidth().clickable { onOpenTopic(t.topic) }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(Color(t.topic.colorArgb)),
                )
                Text(
                    "  " + t.topic.label,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "${t.minutes.roundToInt()} min · ${t.articles} " +
                        if (t.articles == 1) "article" else "articles",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Icon(
                    Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun WeeklyChart(s: StatsUi) {
    val max = (s.weekly.maxOfOrNull { it.minutes } ?: 0.0).coerceAtLeast(1.0)
    Row(
        Modifier.fillMaxWidth().height(160.dp).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        s.weekly.forEach { day ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    if (day.minutes >= 1) String.format("%.0f", day.minutes) else "",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val frac = (day.minutes / max).toFloat().coerceIn(0.02f, 1f)
                Box(
                    Modifier
                        .padding(top = 4.dp)
                        .fillMaxWidth()
                        .height((110 * frac).dp)
                        .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                        .background(MaterialTheme.colorScheme.primary),
                )
                Text(day.label, style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}
