package com.rabbithole.app.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/** 0 = follow system, 1 = light, 2 = dark (default). */
data class AppSettings(
    val themeMode: Int = 2,
    val uiTextScale: Float = 1f,
    val articleTextScale: Float = 1f,
    val articleLang: String = "en",
    val uiLang: String = "en",
    val homeLang: String = "en",
    val avgWpm: Int = 220,
    /** Seconds without touch/scroll before the reading clock pauses. */
    val idleTimeoutSec: Int = DEFAULT_IDLE_TIMEOUT_SEC,
    val debugMode: Boolean = false,
    /** Ordinal of feature.stats.CategoryVariant: how Stats arranges categories. */
    val categoryVariant: Int = 0,
    /** Morse playback: letter speed, overall (Farnsworth) speed, tone and sleep timer. */
    val morseCharWpm: Int = 25,
    val morseEffectiveWpm: Int = 15,
    val morseToneHz: Int = 600,
    val morseSleepMin: Int = 30,
)

const val DEFAULT_IDLE_TIMEOUT_SEC = 60

class SettingsRepository(private val context: Context) {

    private object Keys {
        val themeMode = intPreferencesKey("theme_mode")
        val uiTextScale = floatPreferencesKey("ui_text_scale")
        val articleTextScale = floatPreferencesKey("article_text_scale")
        val articleLang = stringPreferencesKey("article_lang")
        val uiLang = stringPreferencesKey("ui_lang")
        val homeLang = stringPreferencesKey("home_lang")
        val avgWpm = intPreferencesKey("avg_wpm")
        val idleTimeoutSec = intPreferencesKey("idle_timeout_sec")
        val debugMode = booleanPreferencesKey("debug_mode")
        val categoryVariant = intPreferencesKey("category_variant")
        val morseCharWpm = intPreferencesKey("morse_char_wpm")
        val morseEffectiveWpm = intPreferencesKey("morse_effective_wpm")
        val morseToneHz = intPreferencesKey("morse_tone_hz")
        val morseSleepMin = intPreferencesKey("morse_sleep_min")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { p ->
        AppSettings(
            themeMode = p[Keys.themeMode] ?: 2,
            uiTextScale = p[Keys.uiTextScale] ?: 1f,
            articleTextScale = p[Keys.articleTextScale] ?: 1f,
            articleLang = p[Keys.articleLang] ?: "en",
            uiLang = p[Keys.uiLang] ?: "en",
            homeLang = p[Keys.homeLang] ?: "en",
            avgWpm = p[Keys.avgWpm] ?: 220,
            idleTimeoutSec = p[Keys.idleTimeoutSec] ?: DEFAULT_IDLE_TIMEOUT_SEC,
            debugMode = p[Keys.debugMode] ?: false,
            categoryVariant = p[Keys.categoryVariant] ?: 0,
            morseCharWpm = p[Keys.morseCharWpm] ?: 25,
            morseEffectiveWpm = p[Keys.morseEffectiveWpm] ?: 15,
            morseToneHz = p[Keys.morseToneHz] ?: 600,
            morseSleepMin = p[Keys.morseSleepMin] ?: 30,
        )
    }

    suspend fun setThemeMode(v: Int) = context.dataStore.edit { it[Keys.themeMode] = v }
    suspend fun setUiTextScale(v: Float) = context.dataStore.edit { it[Keys.uiTextScale] = v }
    suspend fun setArticleTextScale(v: Float) = context.dataStore.edit { it[Keys.articleTextScale] = v }
    suspend fun setArticleLang(v: String) = context.dataStore.edit { it[Keys.articleLang] = v }
    suspend fun setUiLang(v: String) = context.dataStore.edit { it[Keys.uiLang] = v }
    suspend fun setHomeLang(v: String) = context.dataStore.edit { it[Keys.homeLang] = v }
    suspend fun setAvgWpm(v: Int) = context.dataStore.edit { it[Keys.avgWpm] = v }
    suspend fun setIdleTimeoutSec(v: Int) = context.dataStore.edit { it[Keys.idleTimeoutSec] = v }
    suspend fun setCategoryVariant(v: Int) = context.dataStore.edit { it[Keys.categoryVariant] = v }
    suspend fun setMorseCharWpm(v: Int) = context.dataStore.edit { it[Keys.morseCharWpm] = v }
    suspend fun setMorseEffectiveWpm(v: Int) = context.dataStore.edit { it[Keys.morseEffectiveWpm] = v }
    suspend fun setMorseToneHz(v: Int) = context.dataStore.edit { it[Keys.morseToneHz] = v }
    suspend fun setMorseSleepMin(v: Int) = context.dataStore.edit { it[Keys.morseSleepMin] = v }
    suspend fun setDebugMode(v: Boolean) = context.dataStore.edit { it[Keys.debugMode] = v }
}
