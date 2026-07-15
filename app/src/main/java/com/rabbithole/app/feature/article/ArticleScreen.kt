package com.rabbithole.app.feature.article

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.rabbithole.app.di.containerFactory
import com.rabbithole.app.di.rememberContainer
import com.rabbithole.app.ui.common.SearchOverlay
import com.rabbithole.app.ui.common.formatDuration

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArticleScreen(
    lang: String,
    title: String,
    fromId: String?,
    onNavigateToArticle: (lang: String, title: String, fromId: String?) -> Unit,
    onBack: () -> Unit,
    onForward: () -> Unit,
    canForward: Boolean,
) {
    val container = rememberContainer()
    val vm: ArticleViewModel = viewModel(
        key = "article:$lang:$title",
        factory = containerFactory(container) {
            ArticleViewModel(lang, title, fromId, it.wikiRepository, it.readingRepository, it.settingsRepository)
        },
    )
    val state by vm.state.collectAsStateWithLifecycle()
    val controller = rememberArticleWebViewController()

    var showContents by remember { mutableStateOf(false) }
    var showFind by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var fullscreenImage by remember { mutableStateOf<String?>(null) }
    var findQuery by remember { mutableStateOf("") }

    // Drive read tracking from this screen's lifecycle (pauses on background / screen off).
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> vm.onScreenResumed()
                Lifecycle.Event.ON_PAUSE -> vm.onScreenPaused()
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            vm.onScreenPaused()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        state.content?.summary?.displayTitle ?: title,
                        maxLines = 1,
                        style = MaterialTheme.typography.titleMedium,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = onForward, enabled = canForward) {
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Forward")
                    }
                    IconButton(onClick = { showSearch = true }) {
                        Icon(Icons.Default.Search, contentDescription = "Search Wikipedia")
                    }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Row(
                    Modifier.fillMaxWidth().padding(8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    TextButton(onClick = { showFind = true }) {
                        Icon(Icons.Default.Search, contentDescription = null, Modifier.size(18.dp))
                        Text("  Search Article")
                    }
                    TextButton(onClick = { showContents = true }, enabled = state.sections.isNotEmpty()) {
                        Icon(Icons.AutoMirrored.Filled.List, contentDescription = null, Modifier.size(18.dp))
                        Text("  Contents")
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            val content = state.content
            when {
                state.loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                state.error != null -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(state.error!!)
                        TextButton(onClick = onBack) { Text("Go back") }
                    }
                }
                content != null -> ArticleWebView(
                    html = content.html,
                    baseUrl = content.baseUrl,
                    dark = isDark(),
                    textScalePercent = (state.articleTextScale * 100).toInt(),
                    controller = controller,
                    onLinkClick = { linkTitle -> vm.requestPreview(linkTitle) },
                    onImageClick = { src -> fullscreenImage = src },
                    onSections = { vm.onSectionsParsed(it) },
                    modifier = Modifier.fillMaxSize(),
                )
            }

            if (showFind) {
                FindBar(
                    query = findQuery,
                    onQueryChange = { findQuery = it; controller.find(it) },
                    onNext = { controller.findNext(true) },
                    onPrev = { controller.findNext(false) },
                    onClose = { showFind = false; findQuery = ""; controller.clearFind() },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }

            if (state.debugMode) {
                DebugOverlay(
                    engagedMs = state.engagedMs,
                    estimateMs = state.estimatedReadMs,
                    wordCount = state.content?.wordCount ?: 0,
                    modifier = Modifier.align(Alignment.BottomStart).padding(8.dp),
                )
            }
        }
    }

    // Contents panel sliding in from the right
    ContentsPanel(
        visible = showContents,
        sections = state.sections,
        onDismiss = { showContents = false },
        onPick = { anchor ->
            controller.scrollToAnchor(anchor)
            showContents = false
        },
    )

    // Link preview
    val preview = state.preview
    if (preview != null || state.previewLoading) {
        Dialog(onDismissRequest = { vm.dismissPreview() }) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
            ) {
                Column(Modifier.padding(20.dp)) {
                    if (state.previewLoading) {
                        Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    } else if (preview != null) {
                        preview.thumbnailUrl?.let {
                            AsyncImage(
                                model = it, contentDescription = null,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(180.dp)
                                    .clip(MaterialTheme.shapes.medium)
                                    .background(Color.Black),
                                contentScale = ContentScale.Fit,
                            )
                        }
                        Text(preview.displayTitle, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 12.dp),
                            style = MaterialTheme.typography.titleLarge)
                        preview.description?.let {
                            Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        preview.extract?.let {
                            Text(it, maxLines = 6,
                                modifier = Modifier.padding(top = 8.dp),
                                style = MaterialTheme.typography.bodyMedium)
                        }
                        Row(Modifier.fillMaxWidth().padding(top = 16.dp), Arrangement.End) {
                            TextButton(onClick = { vm.dismissPreview() }) { Text("Close") }
                            Button(onClick = {
                                val t = preview.title
                                vm.dismissPreview()
                                onNavigateToArticle(lang, t, vm.articleId)
                            }) { Text("Read") }
                        }
                    }
                }
            }
        }
    }

    // Fullscreen image with pinch zoom
    fullscreenImage?.let { src ->
        FullscreenImage(src = src, onClose = { fullscreenImage = null })
    }

    // Global Wikipedia search
    if (showSearch) {
        SearchOverlay(
            lang = lang,
            onSearch = { q -> container.wikiRepository.search(lang, q) },
            onPick = { picked ->
                showSearch = false
                onNavigateToArticle(lang, picked, vm.articleId)
            },
            onClose = { showSearch = false },
        )
    }
}

/** Article rendering follows the active Material scheme's background luminance. */
@Composable
private fun isDark(): Boolean {
    val bg = MaterialTheme.colorScheme.background
    return (0.299 * bg.red + 0.587 * bg.green + 0.114 * bg.blue) < 0.5
}

@Composable
private fun FindBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(modifier = modifier.fillMaxWidth(), tonalElevation = 4.dp) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier.weight(1f),
                placeholder = { Text("Find in article") },
                singleLine = true,
            )
            IconButton(onClick = onPrev) { Icon(Icons.Default.KeyboardArrowUp, "Previous") }
            IconButton(onClick = onNext) { Icon(Icons.Default.KeyboardArrowDown, "Next") }
            IconButton(onClick = onClose) { Icon(Icons.Default.Close, "Close") }
        }
    }
}

@Composable
private fun ContentsPanel(
    visible: Boolean,
    sections: List<Section>,
    onDismiss: () -> Unit,
    onPick: (anchor: String) -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0x99000000))
                    .clickable(onClick = onDismiss),
            )
        }
        AnimatedVisibility(
            visible = visible,
            modifier = Modifier.align(Alignment.CenterEnd),
            enter = slideInHorizontally { it },
            exit = slideOutHorizontally { it },
        ) {
            Surface(
                modifier = Modifier.fillMaxHeight().width(300.dp),
                tonalElevation = 4.dp,
                color = MaterialTheme.colorScheme.surface,
            ) {
                Column(Modifier.fillMaxHeight()) {
                    Text(
                        "Contents",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(16.dp),
                    )
                    LazyColumn(Modifier.fillMaxWidth()) {
                        items(sections) { section ->
                            Text(
                                section.title,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onPick(section.anchor) }
                                    .padding(
                                        start = if (section.level >= 3) 32.dp else 16.dp,
                                        end = 16.dp, top = 12.dp, bottom = 12.dp,
                                    ),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DebugOverlay(engagedMs: Long, estimateMs: Long, wordCount: Int, modifier: Modifier = Modifier) {
    val pct = if (estimateMs > 0) (engagedMs * 100.0 / estimateMs) else 0.0
    Surface(
        modifier = modifier,
        color = Color(0xCC000000),
        shape = MaterialTheme.shapes.small,
    ) {
        Column(Modifier.padding(8.dp)) {
            Text("DEBUG", color = Color(0xFF8B98FF), fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.labelMedium)
            Text("words: $wordCount", color = Color.White,
                style = MaterialTheme.typography.labelMedium)
            Text("engaged: ${formatDuration(engagedMs)}", color = Color.White,
                style = MaterialTheme.typography.labelMedium)
            Text("estimate: ${formatDuration(estimateMs)}", color = Color.White,
                style = MaterialTheme.typography.labelMedium)
            Text("progress: ${"%.1f".format(pct)}%", color = Color.White,
                style = MaterialTheme.typography.labelMedium)
        }
    }
}
