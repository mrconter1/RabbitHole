package com.rabbithole.app.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rabbithole.app.data.local.EventType
import com.rabbithole.app.di.rememberContainer
import com.rabbithole.app.domain.SearchOutcome
import com.rabbithole.app.domain.SearchResult
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.delay

/**
 * Full-screen Wikipedia search. Debounces input and calls [onSearch].
 */
@Composable
fun SearchOverlay(
    lang: String,
    onSearch: suspend (String) -> SearchOutcome,
    onPick: (title: String) -> Unit,
    onClose: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<SearchResult>>(emptyList()) }
    var correctedTo by remember { mutableStateOf<String?>(null) }
    var searched by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val eventLog = rememberContainer().eventLog

    LaunchedEffect(Unit) { focus.requestFocus() }

    LaunchedEffect(query) {
        if (query.isBlank()) {
            results = emptyList(); loading = false; correctedTo = null; searched = false
            return@LaunchedEffect
        }
        loading = true
        delay(280) // debounce
        val found = onSearch(query)
        results = found.items
        correctedTo = found.correctedTo
        searched = true
        eventLog.log(EventType.SEARCH_QUERY, text = query, value = results.size.toDouble())
        loading = false
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().padding(top = 8.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .focusRequester(focus),
                shape = MaterialTheme.shapes.extraLarge,
                placeholder = { Text("Search Wikipedia (${languageName(lang)})") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close search")
                    }
                },
                singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    imeAction = ImeAction.Search
                ),
            )
            if (loading) {
                LinearProgressIndicator(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
            val note = correctedTo?.let { "Showing results for $it" }
                ?: if (searched && !loading && results.isEmpty()) "Nothing found." else null
            if (note != null) {
                Text(
                    note,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            LazyColumn(Modifier.fillMaxSize()) {
                itemsIndexed(results) { index, r ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                eventLog.log(EventType.SEARCH_PICK, text = query, value = index.toDouble(), articleId = "$lang:${r.title}")
                                onPick(r.title)
                            }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ArticleThumb(
                            title = r.title,
                            url = r.thumbnailUrl,
                            modifier = Modifier
                                .size(52.dp)
                                .clip(RoundedCornerShape(12.dp)),
                            monogramSize = 22.sp,
                        )
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(r.title, style = MaterialTheme.typography.titleMedium)
                            r.description?.takeIf { it.isNotBlank() }?.let {
                                Text(
                                    it,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                )
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                }
            }
        }
    }
}
