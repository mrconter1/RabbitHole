package com.rabbithole.app.feature.holes

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.rabbithole.app.data.local.ArticleEntity
import com.rabbithole.app.di.containerFactory
import com.rabbithole.app.di.rememberContainer
import com.rabbithole.app.feature.graph.GraphCanvas
import com.rabbithole.app.feature.graph.classifyTopic
import com.rabbithole.app.feature.graph.layoutAllHoles
import com.rabbithole.app.ui.common.formatDuration
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun holesViewModel(): HolesViewModel {
    val container = rememberContainer()
    // Each screen gets its own instance (per back-stack entry); rebuilding the holes
    // from the raw history is cheap enough that sharing is not worth the coupling.
    return viewModel(
        key = "holes",
        factory = containerFactory(container) {
            HolesViewModel(it.readingRepository, it.eventLog, it.legacyEdgeClassifier)
        },
    )
}

private val dateFmt = SimpleDateFormat("EEE d MMM yyyy, HH:mm", Locale.getDefault())

fun holeTitle(hole: RabbitHole, articles: Map<String, ArticleEntity>): String {
    val names = hole.articleIds.map { articles[it]?.displayTitle ?: it.substringAfter(':') }
    return if (names.size <= 2) names.joinToString(" › ") else "${names.first()} › … › ${names.last()}"
}

@Composable
fun HolesScreen(
    onOpenHole: (key: Long) -> Unit,
    onOpenDetail: (articleId: String) -> Unit,
) {
    val vm = holesViewModel()
    val ui by vm.ui.collectAsStateWithLifecycle()
    var showSingles by remember { mutableStateOf(false) }
    var showMap by rememberSaveable { mutableStateOf(false) }

    if (ui.loading) {
        Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        return
    }
    if (ui.holes.isEmpty() && ui.singleReads.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(24.dp), Alignment.Center) {
            Text(
                "No rabbit holes yet. Follow a link inside an article to start one.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    Column(Modifier.fillMaxSize()) {
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp)) {
        Text("Rabbit holes", style = MaterialTheme.typography.headlineLarge)
        Text(
            "${ui.holes.size} chains of links · ${ui.singleReads.size} single reads",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
            listOf("List" to false, "Map" to true).forEachIndexed { i, (label, map) ->
                SegmentedButton(
                    selected = showMap == map,
                    onClick = { showMap = map },
                    shape = SegmentedButtonDefaults.itemShape(i, 2),
                ) { Text(label) }
            }
        }
    }

    if (showMap) {
        // Everything at once: each hole its own tree, shared articles bridged.
        val graph = remember(ui) {
            layoutAllHoles(
                ui.holes + ui.singleReads, ui.articles,
                holeCountOf = { ui.holesOfArticle[it]?.size ?: 1 },
                topicOf = { a -> classifyTopic(a?.displayTitle ?: "", a?.description) },
            )
        }
        val multiKeys = remember(ui) { ui.holes.map { it.key }.toSet() }
        GraphCanvas(
            graph,
            onOpenArticle = { _, _ -> },
            onOpenDetail = onOpenDetail,
            onMapNodeTap = { node ->
                if (node.holeKey in multiKeys) onOpenHole(node.holeKey) else onOpenDetail(node.articleId)
            },
        )
        return@Column
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(ui.holes, key = { it.key }) { hole ->
            HoleCard(hole, ui, onClick = { onOpenHole(hole.key) })
        }
        if (ui.singleReads.isNotEmpty()) {
            item {
                Text(
                    if (showSingles) "Hide single reads" else "Show ${ui.singleReads.size} single reads",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showSingles = !showSingles }
                        .padding(16.dp),
                )
            }
            if (showSingles) {
                items(ui.singleReads, key = { "s" + it.key }) { hole ->
                    val a = ui.articles[hole.articleIds.first()]
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            a?.displayTitle ?: hole.articleIds.first(),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            dateFmt.format(Date(hole.startedAt)).substringBefore(','),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        item { Box(Modifier.padding(16.dp)) }
    }
    }
}

@Composable
private fun HoleCard(hole: RabbitHole, ui: HolesUi, onClick: () -> Unit) {
    val shared = hole.articleIds.count { (ui.holesOfArticle[it]?.size ?: 0) > 1 }
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp).clickable(onClick = onClick),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                holeTitle(hole, ui.articles),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${dateFmt.format(Date(hole.startedAt))} · ${hole.articleIds.size} articles · " +
                    formatDuration(hole.totalEngagedMs),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
            // The whole chain, in order, so the card reads without opening it.
            Text(
                hole.articleIds.joinToString(" › ") { ui.articles[it]?.displayTitle ?: it.substringAfter(':') },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp),
            )
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                hole.articleIds.take(14).forEach { id ->
                    val a = ui.articles[id]
                    Box(
                        Modifier
                            .padding(end = 4.dp)
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(Color(classifyTopic(a?.displayTitle ?: id, a?.description).colorArgb)),
                    )
                }
                if (shared > 0) {
                    Text(
                        "  $shared shared with other holes",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}
