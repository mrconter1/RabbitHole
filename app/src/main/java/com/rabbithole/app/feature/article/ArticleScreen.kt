package com.rabbithole.app.feature.article

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.automirrored.rounded.Toc
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.unit.sp
import com.rabbithole.app.data.local.Via
import com.rabbithole.app.data.settings.DEFAULT_IDLE_TIMEOUT_SEC
import com.rabbithole.app.data.settings.AppSettings
import com.rabbithole.app.di.containerFactory
import com.rabbithole.app.feature.morse.MorseService
import com.rabbithole.app.feature.morse.MorseSettingsControls
import com.rabbithole.app.di.rememberContainer
import com.rabbithole.app.ui.common.ArticleThumb
import com.rabbithole.app.ui.common.FloatingScrollbar
import com.rabbithole.app.ui.common.SearchOverlay
import com.rabbithole.app.ui.common.formatDuration
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArticleScreen(
    lang: String,
    title: String,
    fromId: String?,
    via: String,
    onNavigateToArticle: (lang: String, title: String, fromId: String?, via: String) -> Unit,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onHome: () -> Unit,
    canForward: Boolean,
) {
    val container = rememberContainer()
    val vm: ArticleViewModel = viewModel(
        key = "article:$lang:$title",
        factory = containerFactory(container) {
            ArticleViewModel(
                lang, title, fromId, via,
                it.wikiRepository, it.readingRepository, it.settingsRepository, it.eventLog,
                it.articleTextStore, it.readingList,
            )
        },
    )
    val state by vm.state.collectAsStateWithLifecycle()
    val controller = rememberArticleWebViewController()

    var showContents by remember { mutableStateOf(false) }
    var showFind by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var fullscreenImage by remember { mutableStateOf<String?>(null) }
    var findQuery by remember { mutableStateOf("") }
    var scrollProgress by remember { mutableFloatStateOf(0f) }
    var scrollThumb by remember { mutableFloatStateOf(1f) }
    var scrollTick by remember { mutableIntStateOf(0) }
    var activityTick by remember { mutableIntStateOf(0) }
    var idlePaused by remember { mutableStateOf(false) }

    // Drive read tracking from this screen's lifecycle (pauses on background / screen off).
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    vm.onScreenResumed("lifecycle")
                    // Restart the idle timer too, or a return without a touch would run unchecked.
                    activityTick++
                }
                Lifecycle.Event.ON_PAUSE -> vm.onScreenPaused("lifecycle")
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            vm.onScreenPaused("leave")
        }
    }

    // The WebView asks for its restore target the moment its page finishes loading.
    // It reads the ViewModel's live position: on back-navigation the ViewModel (and
    // the latest scroll position) survives while the WebView is rebuilt from scratch,
    // and after an app restart the ViewModel reload seeds it from the database.
    controller.restoreProgress = { vm.currentScrollProgress }

    // Also pause the clock after the configured idle time (default 60s) with no
    // touch/scroll, so leaving the article open and unattended doesn't keep racking up
    // engaged time. Any activity resumes it.
    val context = LocalContext.current
    val appSettings by container.settingsRepository.settings
        .collectAsStateWithLifecycle(initialValue = AppSettings())
    val morse by MorseService.state.collectAsStateWithLifecycle()
    var morseNote by remember { mutableStateOf<String?>(null) }
    val articleTitle = state.content?.summary?.displayTitle ?: title
    val morseHere = morse.playing && morse.title == articleTitle
    fun toggleMorse() {
        if (morseHere) { MorseService.stop(context); return }
        controller.extractPlaybackText { text ->
            if (text.isBlank()) {
                morseNote = "No text to play after the introduction"
            } else {
                morseNote = null
                MorseService.start(
                    context, articleTitle, text,
                    charWpm = appSettings.morseCharWpm,
                    effectiveWpm = minOf(appSettings.morseEffectiveWpm, appSettings.morseCharWpm),
                    toneHz = appSettings.morseToneHz,
                    minutes = appSettings.morseSleepMin,
                )
            }
        }
    }

    var showMorseSettings by remember { mutableStateOf(false) }
    val settingsScope = rememberCoroutineScope()
    // Settings changed anywhere (the dialog below or Settings) reach a playing article
    // at its next word.
    LaunchedEffect(appSettings.morseCharWpm, appSettings.morseEffectiveWpm, appSettings.morseToneHz, appSettings.morseSleepMin) {
        if (morse.playing) {
            MorseService.update(
                appSettings.morseCharWpm, appSettings.morseEffectiveWpm,
                appSettings.morseToneHz, appSettings.morseSleepMin,
            )
        }
    }

    // Mark the word being played in the article (cleared when playback stops).
    LaunchedEffect(morseHere, morse.wordIndex) {
        controller.highlightPlaybackWord(if (morseHere) morse.wordIndex else -1)
    }

    val idleTimeoutFlow = remember { container.settingsRepository.settings.map { it.idleTimeoutSec } }
    val idleTimeoutSec by idleTimeoutFlow.collectAsStateWithLifecycle(initialValue = DEFAULT_IDLE_TIMEOUT_SEC)
    LaunchedEffect(activityTick, idleTimeoutSec) {
        vm.setIdleTimeoutSec(idleTimeoutSec)
        vm.onScreenResumed("activity")
        idlePaused = false
        delay(idleTimeoutSec * 1_000L)
        vm.onScreenPaused("idle")
        idlePaused = true
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        state.content?.summary?.displayTitle ?: title,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium,
                    )
                },
                navigationIcon = {
                    Row {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                        }
                        IconButton(onClick = onForward, enabled = canForward) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = "Forward")
                        }
                    }
                },
                actions = {
                    IconButton(onClick = onHome) {
                        Icon(Icons.Rounded.Home, contentDescription = "Home")
                    }
                    IconButton(onClick = { showSearch = true }) {
                        Icon(Icons.Rounded.Search, contentDescription = "Search Wikipedia")
                    }
                },
            )
        },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
                // Observe touches without consuming them, purely to reset the idle timer;
                // the WebView and buttons underneath still handle the events normally.
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.changes.any { it.pressed }) activityTick++
                        }
                    }
                },
        ) {
        Box(
            Modifier
                .fillMaxSize()
                .then(if (idlePaused) Modifier.blur(14.dp) else Modifier),
        ) {
            val content = state.content
            when {
                state.loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                state.error != null -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(state.error!!)
                        TextButton(onClick = onBack) { Text("Go back") }
                    }
                }
                content != null -> Column(Modifier.fillMaxSize()) {
                    content.savedCopyAt?.let { at ->
                        Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                            Text(
                                "Offline - saved copy from " + java.text.DateFormat
                                    .getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)
                                    .format(java.util.Date(at)),
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                    }
                    ArticleWebView(
                    html = content.html,
                    baseUrl = content.baseUrl,
                    dark = isDark(),
                    textScalePercent = (state.articleTextScale * 100).toInt(),
                    controller = controller,
                    onLinkClick = { linkTitle -> vm.requestPreview(linkTitle) },
                    onImageClick = { src -> fullscreenImage = src },
                    onSections = { vm.onSectionsParsed(it) },
                    onScroll = { p, t ->
                        scrollProgress = p; scrollThumb = t; scrollTick++; activityTick++
                        vm.onScrollChanged(p)
                    },
                    onStructure = vm::onStructure,
                    onViewport = vm::onViewport,
                    modifier = Modifier.fillMaxSize(),
                )
                }
            }

            if (state.content != null) {
                FloatingScrollbar(
                    progress = scrollProgress,
                    thumbFraction = scrollThumb,
                    activityTick = scrollTick,
                    modifier = Modifier.align(Alignment.TopEnd).fillMaxHeight().padding(vertical = 8.dp),
                    onDrag = { p -> controller.scrollToProgress(p) },
                )
            }

            // Started well before the furthest point reached: offer to go there.
            state.furthest?.takeIf { state.content != null }?.let { far ->
                Surface(
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp),
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shadowElevation = 6.dp,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { controller.scrollToProgress(far); vm.dismissFurthest() }) {
                            Text("Go to your furthest point, ${(far * 100).roundToInt()} percent")
                        }
                        IconButton(onClick = { vm.dismissFurthest() }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Stay here")
                        }
                    }
                }
            }

            // Floating action pill: find-in-article + contents.
            if (!showFind && !state.loading) {
                Surface(
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp),
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shadowElevation = 8.dp,
                ) {
                    Row(
                        Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = { showFind = true }) {
                            Icon(Icons.Rounded.Search, contentDescription = "Search in article")
                        }
                        IconButton(
                            onClick = { showContents = true },
                            enabled = state.sections.isNotEmpty(),
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Toc, contentDescription = "Contents")
                        }
                        IconButton(onClick = { toggleMorse() }, enabled = state.content != null) {
                            Icon(
                                if (morseHere) Icons.Rounded.Stop else Icons.Rounded.GraphicEq,
                                contentDescription = if (morseHere) "Stop Morse" else "Play in Morse",
                            )
                        }
                    }
                }
            }

            // Morse status above the pill: speed, place in the text and when it stops.
            // No live region on purpose: TalkBack would speak each word over the tones.
            val note = morseNote
            if (morseHere || note != null) {
                val stopsAt = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT)
                    .format(java.util.Date(morse.endsAtMs))
                Surface(
                    onClick = { showMorseSettings = true },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 80.dp, start = 16.dp, end = 16.dp),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shadowElevation = 6.dp,
                ) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        if (morseHere) {
                            Text(
                                morse.word,
                                style = MaterialTheme.typography.titleLarge,
                            )
                            Text(
                                "Morse ${morse.charWpm} wpm, word ${morse.wordIndex + 1} of ${morse.wordCount}, stops at $stopsAt",
                                style = MaterialTheme.typography.labelLarge,
                            )
                            Text(
                                "Tap for speed and timer",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f),
                            )
                        } else if (note != null) {
                            Text(note, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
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

        // Link preview: full-width card pinned above the footer pill, fixed height so
        // it never jumps around with description length. Tap outside to dismiss.
        val preview = state.preview
        if (preview != null || state.previewLoading) {
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) { detectTapGestures { vm.dismissPreview() } },
            )
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 88.dp)
                    .height(168.dp),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 12.dp,
            ) {
                if (state.previewLoading) {
                    Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                } else if (preview != null) {
                    Row(Modifier.fillMaxSize()) {
                        ArticleThumb(
                            title = preview.displayTitle,
                            url = preview.thumbnailUrl,
                            modifier = Modifier.width(120.dp).fillMaxHeight(),
                            monogramSize = 40.sp,
                        )
                        Column(Modifier.weight(1f).padding(start = 14.dp, top = 12.dp, end = 12.dp, bottom = 6.dp)) {
                            Text(
                                preview.displayTitle,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                            Text(
                                preview.description ?: preview.extract.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 3,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                            Spacer(Modifier.weight(1f))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(onClick = { vm.dismissPreview() }) { Text("Close") }
                                TextButton(onClick = { vm.savePreview() }) { Text("Save") }
                                Button(onClick = {
                                    val t = preview.title
                                    vm.dismissPreview()
                                    onNavigateToArticle(lang, t, vm.articleId, Via.LINK)
                                }) { Text("Read") }
                            }
                        }
                    }
                }
            }
        }

        // Idle gate: blurs the article and shows a prompt. Deliberately has NO pointer
        // handling: the outer Box's Initial-pass observer already resets the idle timer
        // on any touch, which dismisses this overlay - and because nothing here
        // participates in hit testing, that same gesture reaches the WebView and
        // scrolls immediately. No "tap first, then interact" double step.
        if (idlePaused) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 12.dp,
                ) {
                    Column(
                        Modifier.padding(horizontal = 32.dp, vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            Icons.Rounded.PauseCircle, contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(36.dp),
                        )
                        Text(
                            "Reading paused",
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.padding(top = 12.dp),
                        )
                        Text(
                            "Tap anywhere to keep reading",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
        }
        }
    }

    if (showMorseSettings) {
        val repo = container.settingsRepository
        AlertDialog(
            onDismissRequest = { showMorseSettings = false },
            title = { Text("Morse playback") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    MorseSettingsControls(
                        appSettings,
                        setCharWpm = { settingsScope.launch { repo.setMorseCharWpm(it) } },
                        setEffectiveWpm = { settingsScope.launch { repo.setMorseEffectiveWpm(it) } },
                        setToneHz = { settingsScope.launch { repo.setMorseToneHz(it) } },
                        setSleepMin = { settingsScope.launch { repo.setMorseSleepMin(it) } },
                        horizontalPadding = 0,
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showMorseSettings = false }) { Text("Done") } },
            dismissButton = {
                TextButton(onClick = {
                    MorseService.stop(context)
                    showMorseSettings = false
                }) { Text("Stop Morse") }
            },
        )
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
                onNavigateToArticle(lang, picked, vm.articleId, Via.SEARCH)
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
            IconButton(onClick = onPrev) { Icon(Icons.Rounded.KeyboardArrowUp, "Previous") }
            IconButton(onClick = onNext) { Icon(Icons.Rounded.KeyboardArrowDown, "Next") }
            IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "Close") }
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
    val density = LocalDensity.current
    val panelWidthDp = 300.dp
    val panelWidthPx = with(density) { panelWidthDp.toPx() }

    // Single source of truth for the panel's horizontal position, driven by both
    // open/close state and drag gestures, so they never fight or snap against each other.
    val offsetX = remember { Animatable(panelWidthPx) }
    var rendered by remember { mutableStateOf(visible) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(visible) {
        if (visible) {
            rendered = true
            offsetX.animateTo(0f, tween(280, easing = FastOutSlowInEasing))
        } else {
            offsetX.animateTo(panelWidthPx, tween(220, easing = FastOutSlowInEasing))
            rendered = false
        }
    }

    if (!rendered) return

    val scrimAlpha = (1f - (offsetX.value / panelWidthPx)).coerceIn(0f, 1f)

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f * scrimAlpha))
                .clickable(onClick = onDismiss),
        )
        Surface(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(panelWidthDp)
                .offset { IntOffset(offsetX.value.roundToInt(), 0) }
                // Swipe the panel back to the right to dismiss it.
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            val dismiss = offsetX.value > panelWidthPx * 0.35f
                            scope.launch {
                                if (dismiss) {
                                    offsetX.animateTo(panelWidthPx, tween(200, easing = FastOutLinearInEasing))
                                    onDismiss()
                                } else {
                                    offsetX.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
                                }
                            }
                        },
                        onDragCancel = {
                            scope.launch { offsetX.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow)) }
                        },
                    ) { _, amount ->
                        scope.launch { offsetX.snapTo((offsetX.value + amount).coerceIn(0f, panelWidthPx)) }
                    }
                },
            color = MaterialTheme.colorScheme.surface,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(
                topStart = 24.dp, bottomStart = 24.dp,
            ),
        ) {
            val listState = rememberLazyListState()
            Box(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxHeight().statusBarsPadding()) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 20.dp, end = 6.dp, top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Contents",
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close contents")
                        }
                    }
                    HorizontalDivider(
                        Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    ) {
                        items(sections) { section ->
                            val topLevel = section.level < 3
                            Text(
                                section.title,
                                style = if (topLevel) MaterialTheme.typography.titleMedium
                                else MaterialTheme.typography.bodyMedium,
                                color = if (topLevel) MaterialTheme.colorScheme.onSurface
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onPick(section.anchor) }
                                    .padding(
                                        start = if (topLevel) 20.dp else 36.dp,
                                        end = 16.dp,
                                        top = if (topLevel) 12.dp else 8.dp,
                                        bottom = if (topLevel) 12.dp else 8.dp,
                                    ),
                            )
                        }
                    }
                }
                FloatingScrollbar(
                    state = listState,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .fillMaxHeight()
                        .statusBarsPadding()
                        .padding(top = 56.dp, bottom = 12.dp),
                )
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
            Text("DEBUG", color = Color(0xFFFFB35C), fontWeight = FontWeight.Bold,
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
