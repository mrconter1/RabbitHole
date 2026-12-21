package com.rabbithole.app.feature.stats

import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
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
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
    onOpenCategory: (variant: CategoryVariant, key: String) -> Unit,
    onOpenDetail: (articleId: String) -> Unit,
    onOpenHole: (key: Long) -> Unit,
    onOpenTopRead: () -> Unit,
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
        Text("Your reading", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(16.dp).semantics { heading() })

        if (s.insights.lines.isNotEmpty()) {
            Text(s.insights.title, style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(start = 16.dp, bottom = 4.dp).semantics { heading() })
            s.insights.lines.forEach { line ->
                Text(
                    line.text,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(line.articleId?.let { id -> Modifier.clickable { onOpenDetail(id) } } ?: Modifier)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            Text("All time", style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 8.dp).semantics { heading() })
        }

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
                modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 4.dp).semantics { heading() })
            s.records.forEach { r ->
                RecordRow(r, onClick = when {
                    r.opensTopRead -> onOpenTopRead
                    r.articleId != null -> { { onOpenDetail(r.articleId) } }
                    r.holeKey != null -> { { onOpenHole(r.holeKey) } }
                    else -> null
                })
            }
        }

        Text("This week", style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 8.dp).semantics { heading() })
        WeeklyChart(s)

        if (s.groups.isNotEmpty()) {
            Text("Categories", style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 6.dp).semantics { heading() })
            // Variant switch, to compare ways of arranging the two levels.
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                CategoryVariant.entries.forEachIndexed { i, v ->
                    SegmentedButton(
                        selected = s.variant == v,
                        onClick = { vm.setVariant(v) },
                        shape = SegmentedButtonDefaults.itemShape(i, CategoryVariant.entries.size),
                        icon = {},
                    ) { Text(v.label.substringBefore(" ›"), maxLines = 1) }
                }
            }
            Text(
                s.variant.label + ": " + s.variant.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 10.dp),
            )
            GroupBreakdown(s.groups) { key -> onOpenCategory(s.variant, key) }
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
private fun GroupBreakdown(groups: List<CategoryGroup>, onOpen: (key: String) -> Unit) {
    val total = groups.sumOf { it.engagedMs }.coerceAtLeast(1L)
    // Stacked share-of-time bar.
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(12.dp)
            .clip(RoundedCornerShape(6.dp)),
    ) {
        groups.filter { it.engagedMs > 0 }.forEach { g ->
            Box(
                Modifier
                    .weight(g.engagedMs.toFloat() / total)
                    .fillMaxHeight()
                    .background(Color(g.colorArgb)),
            )
        }
    }
    Column(Modifier.padding(top = 8.dp)) {
        groups.forEach { g ->
            Row(
                Modifier.fillMaxWidth().clickable { onOpen(g.key) }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(Color(g.colorArgb)),
                )
                Text(
                    "  " + g.label,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "${(g.engagedMs / 60_000.0).roundToInt()} min · ${g.articles.size} " +
                        if (g.articles.size == 1) "article" else "articles",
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
            Column(Modifier.weight(1f).clearAndSetSemantics { contentDescription = "${day.label}, ${day.minutes.roundToInt()} minutes" }, horizontalAlignment = Alignment.CenterHorizontally) {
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
