package com.rabbithole.app.feature.morse

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.rabbithole.app.data.settings.AppSettings
import kotlin.math.roundToInt

/** Morse speed, tone and timer sliders; shown in Settings and from the Morse window. */
@Composable
fun MorseSettingsControls(
    s: AppSettings,
    setCharWpm: (Int) -> Unit,
    setEffectiveWpm: (Int) -> Unit,
    setToneHz: (Int) -> Unit,
    setSleepMin: (Int) -> Unit,
    horizontalPadding: Int = 16,
) {
    Column(Modifier.fillMaxWidth()) {
        Row("Letter speed (${s.morseCharWpm} wpm)", s.morseCharWpm.toFloat(), 5f..40f, 34, horizontalPadding) {
            setCharWpm(it.roundToInt())
        }
        val eff = minOf(s.morseEffectiveWpm, s.morseCharWpm)
        Row("Overall speed ($eff wpm, wider gaps between letters and words)", eff.toFloat(), 3f..40f, 36, horizontalPadding) {
            setEffectiveWpm(it.roundToInt())
        }
        Row("Tone (${s.morseToneHz} Hz)", s.morseToneHz.toFloat(), 400f..1000f, 11, horizontalPadding) {
            setToneHz((it / 50).roundToInt() * 50)
        }
        Row("Stop playing after ${s.morseSleepMin} min", s.morseSleepMin.toFloat(), 5f..MorseService.MAX_MINUTES.toFloat(), 22, horizontalPadding) {
            setSleepMin((it / 5).roundToInt() * 5)
        }
    }
}

@Composable
private fun Row(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    horizontalPadding: Int,
    onChange: (Float) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = horizontalPadding.dp, vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.titleMedium)
        Slider(value = value, onValueChange = onChange, valueRange = range, steps = steps)
    }
}
