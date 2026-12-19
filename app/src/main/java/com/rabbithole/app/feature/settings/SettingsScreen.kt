package com.rabbithole.app.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.rabbithole.app.di.containerFactory
import com.rabbithole.app.di.rememberContainer
import com.rabbithole.app.ui.common.FloatingScrollbar
import com.rabbithole.app.ui.common.LanguagePickerDialog
import com.rabbithole.app.ui.common.languageName
import kotlin.math.roundToInt

@Composable
fun SettingsScreen() {
    val container = rememberContainer()
    val vm: SettingsViewModel = viewModel(
        factory = containerFactory(container) {
            SettingsViewModel(it.settingsRepository, it.readingRepository)
        },
    )
    val s by vm.settings.collectAsStateWithLifecycle()

    var picker by remember { mutableStateOf<String?>(null) } // "article" | "ui" | "home"
    var showResetDialog by remember { mutableStateOf(false) }
    val scrollState = rememberScrollState()

    Box(Modifier.fillMaxWidth()) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(scrollState).padding(bottom = 32.dp),
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(16.dp))

        SettingGroup("Appearance") {
            Text("Theme", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(16.dp)) {
                val options = listOf("System" to 0, "Light" to 1, "Dark" to 2)
                options.forEachIndexed { index, (label, value) ->
                    SegmentedButton(
                        selected = s.themeMode == value,
                        onClick = { vm.setThemeMode(value) },
                        shape = SegmentedButtonDefaults.itemShape(index, options.size),
                    ) { Text(label) }
                }
            }
            SliderRow("UI text size", s.uiTextScale, 0.8f..1.6f) { vm.setUiTextScale(it) }
            SliderRow("Article text size", s.articleTextScale, 0.8f..2.0f) { vm.setArticleTextScale(it) }
        }

        SettingGroup("Languages") {
            LanguageRow("Article language", s.articleLang) { picker = "article" }
            LanguageRow("Interface language", s.uiLang) { picker = "ui" }
            LanguageRow("Home page language", s.homeLang) { picker = "home" }
        }

        SettingGroup("Reading") {
            SliderRow(
                "Reading speed (${s.avgWpm} wpm)",
                s.avgWpm.toFloat(), 120f..400f,
                steps = 27,
            ) { vm.setAvgWpm(it.toInt()) }
            SliderRow(
                "Pause reading clock after ${s.idleTimeoutSec} s idle",
                s.idleTimeoutSec.toFloat(), 15f..300f,
                steps = 18, // 15 s increments
            ) { vm.setIdleTimeoutSec(it.toInt()) }
        }

        SettingGroup("Morse playback") {
            SliderRow(
                "Letter speed (${s.morseCharWpm} wpm)",
                s.morseCharWpm.toFloat(), 5f..40f,
                steps = 34,
            ) { vm.setMorseCharWpm(it.roundToInt()) }
            val eff = minOf(s.morseEffectiveWpm, s.morseCharWpm)
            SliderRow(
                "Overall speed ($eff wpm, wider gaps between letters and words)",
                eff.toFloat(), 3f..40f,
                steps = 36,
            ) { vm.setMorseEffectiveWpm(it.roundToInt()) }
            SliderRow(
                "Tone (${s.morseToneHz} Hz)",
                s.morseToneHz.toFloat(), 400f..1000f,
                steps = 11, // 50 Hz steps
            ) { vm.setMorseToneHz((it / 50).roundToInt() * 50) }
            SliderRow(
                "Stop playing after ${s.morseSleepMin} min",
                s.morseSleepMin.toFloat(), 5f..120f,
                steps = 22, // 5 min steps
            ) { vm.setMorseSleepMin((it / 5).roundToInt() * 5) }
        }

        SettingGroup("Data") {
            Row(
                Modifier.fillMaxWidth().clickable { showResetDialog = true }.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Reset reading data",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Text(
                        "Delete all history, statistics and the graph",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        SettingGroup("Developer") {
            Row(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Debug mode", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Show raw read-tracking numbers on articles",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = s.debugMode, onCheckedChange = { vm.setDebugMode(it) })
            }
        }

        Text(
            "All your reading data stays on this device.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(16.dp),
        )
    }
    FloatingScrollbar(
        state = scrollState,
        modifier = Modifier.align(Alignment.TopEnd).fillMaxHeight().padding(vertical = 8.dp),
    )
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text("Reset reading data?") },
            text = {
                Text(
                    "This permanently deletes your entire reading history, " +
                        "all statistics and your knowledge graph. This cannot be undone."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.resetReadingData()
                    showResetDialog = false
                }) {
                    Text("Reset everything", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) { Text("Cancel") }
            },
        )
    }

    when (picker) {
        "article" -> LanguagePickerDialog("Article language", s.articleLang,
            onPick = { vm.setArticleLang(it) }, onDismiss = { picker = null })
        "ui" -> LanguagePickerDialog("Interface language", s.uiLang,
            onPick = { vm.setUiLang(it) }, onDismiss = { picker = null })
        "home" -> LanguagePickerDialog("Home page language", s.homeLang,
            onPick = { vm.setHomeLang(it) }, onDismiss = { picker = null })
    }
}

@Composable
private fun SettingGroup(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 4.dp),
        )
        content()
    }
}

@Composable
private fun SliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    onChange: (Float) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.titleMedium)
        Slider(value = value, onValueChange = onChange, valueRange = range, steps = steps)
    }
}

@Composable
private fun LanguageRow(label: String, code: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        Text(languageName(code), color = MaterialTheme.colorScheme.primary)
    }
}
