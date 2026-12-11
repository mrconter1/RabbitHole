package com.rabbithole.app.feature.home

import androidx.compose.material3.IconButton
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Refresh
import com.rabbithole.app.data.Recommendation
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.rabbithole.app.data.local.Via
import com.rabbithole.app.di.containerFactory
import com.rabbithole.app.di.rememberContainer
import com.rabbithole.app.domain.ArticleSummary
import com.rabbithole.app.ui.common.ArticleThumb
import com.rabbithole.app.ui.common.FloatingScrollbar
import com.rabbithole.app.ui.common.SearchOverlay
import com.rabbithole.app.ui.common.languageName
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOpenArticle: (lang: String, title: String, via: String) -> Unit,
    onPickLanguage: () -> Unit,
    onOpenHistory: () -> Unit,
) {
    val container = rememberContainer()
    val vm: HomeViewModel = viewModel(
        factory = containerFactory(container) {
            HomeViewModel(it.wikiRepository, it.readingRepository, it.settingsRepository, it.recommender, it.eventLog, it.picksJobs)
        },
    )
    val picks by vm.picks.collectAsStateWithLifecycle()
    val lang by vm.homeLang.collectAsStateWithLifecycle()
    val featured by vm.featured.collectAsStateWithLifecycle()
    val recent by vm.recent.collectAsStateWithLifecycle()
    var showSearch by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    Box(Modifier.fillMaxSize()) {
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxWidth(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp),
    ) {
        item {
            Row(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Rabbithole", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.weight(1f))
                IconButton(onClick = onOpenHistory) {
                    Icon(Icons.Rounded.History, contentDescription = "History")
                }
                Surface(
                    onClick = onPickLanguage,
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Rounded.Language, contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            "  " + languageName(lang),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        }
        item {
            Surface(
                onClick = { showSearch = true },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Row(Modifier.padding(horizontal = 18.dp, vertical = 15.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.Search, contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        "  Search Wikipedia",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
        }

        if (recent.isNotEmpty()) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { SectionHeader("Continue reading") }
                    TextButton(onClick = onOpenHistory, modifier = Modifier.padding(top = 12.dp, end = 8.dp)) {
                        Text("All history")
                    }
                }
            }
            item {
                LazyRow(
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(recent) { article ->
                        RecentCard(article) { onOpenArticle(article.lang, article.title, Via.RECENT) }
                    }
                }
            }
        }

        if (picks.available && recent.isNotEmpty()) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { SectionHeader("Picked for you") }
                    if (picks.loading) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            modifier = Modifier.padding(top = 12.dp, end = 20.dp).size(20.dp),
                        )
                    } else {
                        IconButton(onClick = { vm.refreshPicks() }, modifier = Modifier.padding(top = 12.dp, end = 4.dp)) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "New suggestions")
                        }
                    }
                }
            }
            if (picks.profile.isNotBlank()) {
                item {
                    // One short line; tap for the full profile.
                    var expanded by remember { mutableStateOf(false) }
                    Text(
                        if (expanded || picks.summary.isBlank()) {
                            // The full picture: the profile, then each interest thread with its weight and trend.
                            (listOf(picks.profile) + picks.threads.map { "${it.name} - ${it.weight}%, ${it.trend}" })
                                .joinToString("\n")
                        } else picks.summary,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                        fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                        maxLines = if (expanded) Int.MAX_VALUE else 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .clickable { expanded = !expanded }
                            .padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                    )
                }
            }
            picks.error?.let { err ->
                item {
                    Text(
                        err,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
            }
            if (picks.items.isEmpty() && picks.loading) {
                item {
                    Text(
                        "Reading your history...",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
            itemsIndexed(picks.items) { index, pick ->
                if (index > 0) {
                    HorizontalDivider(
                        Modifier.padding(start = 116.dp, end = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                }
                // Composed means on screen (or about to be): that is an impression.
                LaunchedEffect(pick.title) { vm.onPickSeen(pick) }
                PickRow(pick) { onOpenArticle(pick.lang, pick.title, Via.RECOMMENDED) }
            }
            if (picks.items.isNotEmpty()) {
                item {
                    Box(Modifier.fillMaxWidth().padding(top = 4.dp), Alignment.Center) {
                        if (picks.loadingMore) {
                            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.padding(8.dp).size(24.dp))
                        } else {
                            TextButton(onClick = { vm.loadMorePicks() }) { Text("Show more suggestions") }
                        }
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
                    item { HeroCard(hero) { onOpenArticle(hero.lang, hero.title, Via.FEATURED) } }
                }
                itemsIndexed(featured.articles.drop(1)) { index, summary ->
                    if (index > 0) {
                        HorizontalDivider(
                            Modifier.padding(start = 116.dp, end = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant,
                        )
                    }
                    FeaturedRow(summary) { onOpenArticle(summary.lang, summary.title, Via.FEATURED) }
                }
            }
        }
    }
    FloatingScrollbar(
        state = listState,
        modifier = Modifier.align(Alignment.TopEnd).fillMaxHeight().padding(vertical = 8.dp),
    )
    }

    if (showSearch) {
        SearchOverlay(
            lang = lang,
            onSearch = { q -> vm.search(lang, q) },
            onPick = { title ->
                showSearch = false
                onOpenArticle(lang, title, Via.SEARCH)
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
        Box(Modifier.fillMaxWidth().height(210.dp)) {
            ArticleThumb(
                title = summary.displayTitle,
                url = summary.thumbnailUrl,
                modifier = Modifier.fillMaxSize(),
                monogramSize = 72.sp,
            )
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

/** Mini-hero: full-bleed image with a scrim and the title overlaid. */
@Composable
private fun RecentCard(article: ArticleEntity, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.width(160.dp)) {
        Box(Modifier.fillMaxWidth().height(120.dp)) {
            val hasImage = article.thumbnailUrl != null
            ArticleThumb(
                title = article.displayTitle,
                url = article.thumbnailUrl,
                modifier = Modifier.fillMaxSize(),
                monogramSize = 40.sp,
            )
            // Scrim only over real images; the monogram gradient is already dark enough.
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.3f to Color.Transparent,
                            1f to if (hasImage) Color(0xDD000000) else Color(0x99000000),
                        )
                    ),
            )
            Text(
                article.displayTitle,
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).padding(10.dp),
            )
        }
    }
}

/** A suggestion: like a featured row, with the reason it was picked underneath. */
@Composable
private fun PickRow(pick: Recommendation, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArticleThumb(
            title = pick.displayTitle,
            url = pick.thumbnailUrl,
            modifier = Modifier
                .size(84.dp)
                .clip(RoundedCornerShape(16.dp)),
            monogramSize = 30.sp,
        )
        Column(Modifier.padding(start = 14.dp)) {
            if (pick.discovery) {
                Text(
                    "NEW AREA",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                )
            }
            Text(
                pick.displayTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Text(
                pick.reason.ifBlank { pick.description.orEmpty() },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

/** Editorial list row: rounded thumb (or monogram), title and description, no card chrome. */
@Composable
private fun FeaturedRow(summary: ArticleSummary, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArticleThumb(
            title = summary.displayTitle,
            url = summary.thumbnailUrl,
            modifier = Modifier
                .size(84.dp)
                .clip(RoundedCornerShape(16.dp)),
            monogramSize = 30.sp,
        )
        Column(Modifier.padding(start = 14.dp)) {
            Text(
                summary.displayTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            summary.description?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}
