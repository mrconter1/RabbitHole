package com.rabbithole.app.feature.subject

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.rabbithole.app.data.EventLog
import com.rabbithole.app.data.Recommendation
import com.rabbithole.app.data.Recommender
import com.rabbithole.app.data.local.EventType
import com.rabbithole.app.data.recs.Feedback
import com.rabbithole.app.data.recs.PickTaps
import com.rabbithole.app.data.recs.PickTapsState
import com.rabbithole.app.data.recs.PicksJobs
import com.rabbithole.app.di.containerFactory
import com.rabbithole.app.di.rememberContainer
import com.rabbithole.app.feature.home.PickActions
import com.rabbithole.app.feature.home.PickRow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SubjectUi(
    val subject: String = "",
    val items: List<Recommendation> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val taps: PickTapsState = PickTapsState(),
)

class SubjectViewModel(
    recommender: Recommender,
    private val jobs: PicksJobs,
    private val eventLog: EventLog,
    val taps: PickTaps,
) : ViewModel() {
    private val state = MutableStateFlow(
        recommender.cachedSubject().let { SubjectUi(subject = it?.summary.orEmpty(), items = it?.items.orEmpty()) }
    )
    val ui: StateFlow<SubjectUi> = combine(state, taps.state) { s, t ->
        s.copy(taps = t, items = s.items.filter { Feedback.normTitle(it.title) !in t.disliked })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), state.value)

    init {
        viewModelScope.launch {
            recommender.liveSubject.collect { set ->
                if (set != null) state.value = state.value.copy(subject = set.summary, items = set.items)
            }
        }
        viewModelScope.launch {
            var wasRunning = false
            jobs.subjectState.collect { job ->
                if (job.running) {
                    wasRunning = true
                    state.value = state.value.copy(loading = true, error = null)
                } else if (wasRunning) {
                    wasRunning = false
                    val set = recommender.cachedSubject()
                    state.value = if (job.error != null) state.value.copy(loading = false, error = job.error)
                    else state.value.copy(loading = false, subject = set?.summary.orEmpty(), items = set?.items.orEmpty())
                }
            }
        }
    }

    fun ask(subject: String) {
        val s = subject.trim()
        if (s.isEmpty()) return
        eventLog.log(EventType.SUBJECT_ASK, text = s)
        state.value = state.value.copy(subject = s, items = emptyList(), loading = true, error = null)
        jobs.runSubject(s)
    }
}

/** The reader names a subject and gets articles on it from several angles. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubjectScreen(onBack: () -> Unit, onOpenArticle: (lang: String, title: String) -> Unit) {
    val container = rememberContainer()
    val vm: SubjectViewModel = viewModel(
        factory = containerFactory(container) { SubjectViewModel(it.recommender, it.picksJobs, it.eventLog, it.pickTaps) },
    )
    val s by vm.ui.collectAsStateWithLifecycle()
    var text by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    fun ask() { focus.clearFocus(); vm.ask(text) }
    val actions = PickActions(
        onOpen = { onOpenArticle(it.lang, it.title) },
        onMore = vm.taps::more,
        onLess = vm.taps::less,
        onToggleSave = { vm.taps.toggleSave(it, Feedback.normTitle(it.title) in s.taps.saved) },
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Ask for a subject", Modifier.semantics { heading() }) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
                },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            item {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        label = { Text("Subject, for example volcanoes") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { ask() }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(onClick = { ask() }, enabled = text.isNotBlank() && !s.loading, modifier = Modifier.padding(vertical = 8.dp)) {
                        Text("Find articles")
                    }
                    if (s.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                    val note = when {
                        s.error != null -> s.error
                        s.loading -> "Finding articles about ${s.subject}. This takes about half a minute."
                        s.items.isNotEmpty() -> "${s.items.size} articles about ${s.subject}"
                        else -> null
                    }
                    if (note != null) {
                        Text(
                            note,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                }
            }
            items(s.items, key = { it.title }) { pick ->
                val key = Feedback.normTitle(pick.title)
                PickRow(pick, pick.thread.ifBlank { null }?.uppercase(), key in s.taps.liked, key in s.taps.saved, actions)
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}
