package com.rabbithole.app.feature.holes

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rabbithole.app.feature.graph.GraphCanvas
import com.rabbithole.app.feature.graph.classifyTopic
import com.rabbithole.app.feature.graph.layoutHole
import com.rabbithole.app.ui.common.formatDuration
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HoleDetailScreen(
    holeKey: Long,
    onBack: () -> Unit,
    onOpenArticle: (lang: String, title: String) -> Unit,
    onOpenDetail: (articleId: String) -> Unit,
) {
    val vm = holesViewModel()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val hole = ui.holes.firstOrNull { it.key == holeKey }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            hole?.let { holeTitle(it, ui.articles) } ?: "Rabbit hole",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (hole != null) {
                            Text(
                                SimpleDateFormat("EEE d MMM, HH:mm", Locale.getDefault()).format(Date(hole.startedAt)) +
                                    " · ${hole.articleIds.size} articles · ${formatDuration(hole.totalEngagedMs)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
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
        Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) {
            when {
                ui.loading -> CircularProgressIndicator()
                hole == null -> Text("This rabbit hole no longer exists.")
                else -> {
                    val graph = remember(hole, ui.articles, ui.holesOfArticle) {
                        layoutHole(
                            hole, ui.articles,
                            holeCountOf = { ui.holesOfArticle[it]?.size ?: 1 },
                            topicOf = { a -> classifyTopic(a?.displayTitle ?: "", a?.description) },
                        )
                    }
                    GraphCanvas(graph, onOpenArticle, onOpenDetail)
                }
            }
        }
    }
}
