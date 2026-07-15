package com.rabbithole.app.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.rabbithole.app.data.local.ArticleEntity
import com.rabbithole.app.di.containerFactory
import com.rabbithole.app.di.rememberContainer
import com.rabbithole.app.domain.ArticleSummary
import com.rabbithole.app.ui.common.SearchOverlay
import com.rabbithole.app.ui.common.languageName

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOpenArticle: (lang: String, title: String) -> Unit,
    onPickLanguage: () -> Unit,
) {
    val container = rememberContainer()
    val vm: HomeViewModel = viewModel(
        factory = containerFactory(container) {
            HomeViewModel(it.wikiRepository, it.readingRepository, it.settingsRepository)
        },
    )
    val lang by vm.homeLang.collectAsStateWithLifecycle()
    val featured by vm.featured.collectAsStateWithLifecycle()
    val recent by vm.recent.collectAsStateWithLifecycle()
    var showSearch by remember { mutableStateOf(false) }

    LazyColumn(
        Modifier.fillMaxWidth(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp),
    ) {
        item {
            Row(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Rabbithole", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = onPickLanguage) { Text(languageName(lang)) }
            }
        }
        item {
            Surface(
                onClick = { showSearch = true },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
            ) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Search, contentDescription = null)
                    Text("  Search Wikipedia", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        if (recent.isNotEmpty()) {
            item { SectionHeader("Continue reading") }
            item {
                LazyRow(
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(recent) { article ->
                        RecentCard(article) { onOpenArticle(article.lang, article.title) }
                    }
                }
            }
        }

        item { SectionHeader("Featured") }
        when {
            featured.loading -> item {
                Box(Modifier.fillMaxWidth().height(160.dp), Alignment.Center) { CircularProgressIndicator() }
            }
            featured.error != null -> item {
                Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(featured.error!!, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { vm.refresh() }) { Text("Retry") }
                }
            }
            else -> {
                featured.articles.firstOrNull()?.let { hero ->
                    item { HeroCard(hero) { onOpenArticle(hero.lang, hero.title) } }
                }
                items(featured.articles.drop(1)) { summary ->
                    FeaturedCard(summary) { onOpenArticle(summary.lang, summary.title) }
                }
            }
        }
    }

    if (showSearch) {
        SearchOverlay(
            lang = lang,
            onSearch = { q -> vm.search(lang, q) },
            onPick = { title ->
                showSearch = false
                onOpenArticle(lang, title)
            },
            onClose = { showSearch = false },
        )
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 8.dp),
    )
}

/** Full-bleed hero for today's featured article: image, scrim, title overlay. */
@Composable
private fun HeroCard(summary: ArticleSummary, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(210.dp).background(Color.Black)) {
            summary.thumbnailUrl?.let {
                AsyncImage(
                    model = it, contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
            // Bottom scrim so the title reads over any image.
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.35f to Color.Transparent,
                            1f to Color(0xE6000000),
                        )
                    ),
            )
            Column(Modifier.align(Alignment.BottomStart).padding(14.dp)) {
                Text(
                    summary.displayTitle,
                    color = Color.White,
                    style = MaterialTheme.typography.headlineMedium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                summary.description?.let {
                    Text(
                        it, color = Color(0xFFD9DCE8),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun RecentCard(article: ArticleEntity, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.width(150.dp)) {
        Column {
            Box(Modifier.fillMaxWidth().height(90.dp).background(Color.Black)) {
                article.thumbnailUrl?.let {
                    AsyncImage(model = it, contentDescription = null,
                        modifier = Modifier.fillMaxWidth().height(90.dp), contentScale = ContentScale.Crop)
                }
            }
            Text(
                article.displayTitle,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(8.dp),
            )
        }
    }
}

@Composable
private fun FeaturedCard(summary: ArticleSummary, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            summary.thumbnailUrl?.let {
                AsyncImage(
                    model = it, contentDescription = null,
                    modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black),
                    contentScale = ContentScale.Crop,
                )
            }
            Column(Modifier.padding(start = 12.dp)) {
                Text(summary.displayTitle, style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                summary.description?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
