package com.rabbithole.app.feature.readinglist

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.rabbithole.app.data.EventLog
import com.rabbithole.app.data.ReadingList
import com.rabbithole.app.data.ReadingRepository
import com.rabbithole.app.data.SavedArticle
import com.rabbithole.app.data.local.ArticleEntity
import com.rabbithole.app.data.local.EventEntity
import com.rabbithole.app.data.local.EventType
import com.rabbithole.app.data.local.Via
import com.rabbithole.app.data.recs.Feedback
import com.rabbithole.app.di.containerFactory
import com.rabbithole.app.di.rememberContainer
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** A link the reader looked at in an article and did not open. */
data class LookedAt(val id: String, val title: String, val from: String?)

data class ReadingListUi(val saved: List<SavedArticle> = emptyList(), val lookedAt: List<LookedAt> = emptyList())

/** Previewed links never opened and not saved, newest first. */
fun lookedAt(previews: List<EventEntity>, articles: List<ArticleEntity>, saved: List<SavedArticle>): List<LookedAt> {
    val skip = (articles.map { it.title } + saved.map { it.wikiTitle }).map(Feedback::normTitle).toHashSet()
    val byId = articles.associateBy { it.id }
    return previews.sortedByDescending { it.at }.mapNotNull { e ->
        val title = e.text?.replace('_', ' ')?.trim().orEmpty()
        if (title.isEmpty() || !skip.add(Feedback.normTitle(title))) null
        else LookedAt("${e.articleId?.substringBefore(':') ?: "en"}:$title", title, byId[e.articleId]?.displayTitle)
    }
}

class ReadingListViewModel(repo: ReadingRepository, eventLog: EventLog, private val list: ReadingList) : ViewModel() {
    val ui: StateFlow<ReadingListUi> = combine(
        list.observe(), eventLog.observe(EventType.LINK_PREVIEW), repo.observeAllArticles(),
    ) { saved, previews, articles -> ReadingListUi(saved, lookedAt(previews, articles, saved)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ReadingListUi())

    fun remove(id: String) = list.remove(id)
    fun save(l: LookedAt) = list.save(l.id, l.title, l.from?.let { "Seen in $it" }, null, from = Via.LINK)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReadingListScreen(onBack: () -> Unit, onOpenArticle: (lang: String, title: String) -> Unit) {
    val container = rememberContainer()
    val vm: ReadingListViewModel = viewModel(
        factory = containerFactory(container) { ReadingListViewModel(it.readingRepository, it.eventLog, it.readingList) },
    )
    val s by vm.ui.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Reading list", Modifier.semantics { heading() }) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
                },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            item { Header("Saved for later, ${s.saved.size}") }
            if (s.saved.isEmpty()) {
                item {
                    Text(
                        "Save a suggestion or a link and it lands here.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
            }
            items(s.saved, key = { "saved:" + it.id }) { a ->
                Line(a.title, a.description, true, { onOpenArticle(a.lang, a.wikiTitle) }) { vm.remove(a.id) }
            }
            if (s.lookedAt.isNotEmpty()) item { Header("Links you looked at, ${s.lookedAt.size}") }
            items(s.lookedAt, key = { "link:" + it.id }) { l ->
                Line(l.title, l.from?.let { "In $it" }, false, { onOpenArticle(l.id.substringBefore(':'), l.title) }) { vm.save(l) }
            }
        }
    }
}

@Composable
private fun Header(text: String) = Text(
    text,
    style = MaterialTheme.typography.titleLarge,
    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp).semantics { heading() },
)

@Composable
private fun Line(title: String, detail: String?, saved: Boolean, onOpen: () -> Unit, onToggle: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).clickable(onClick = onOpen).padding(start = 16.dp, top = 10.dp, bottom = 10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (!detail.isNullOrBlank()) {
                Text(
                    detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        IconButton(onClick = onToggle, modifier = Modifier.padding(end = 8.dp)) {
            Icon(
                if (saved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                contentDescription = if (saved) "Take $title off the reading list" else "Save $title for later",
                tint = if (saved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
