package com.rabbithole.app.ui.common

/** Languages offered in pickers. Extend freely; codes are Wikipedia subdomains. */
val WikiLanguages: List<Pair<String, String>> = listOf(
    "en" to "English",
    "sv" to "Svenska",
    "de" to "Deutsch",
    "fr" to "Français",
    "es" to "Español",
    "it" to "Italiano",
    "nl" to "Nederlands",
    "pl" to "Polski",
    "pt" to "Português",
    "ru" to "Русский",
    "ja" to "日本語",
    "zh" to "中文",
)

fun languageName(code: String): String =
    WikiLanguages.firstOrNull { it.first == code }?.second ?: code.uppercase()

/** Strips the HTML that the search API returns in snippets. */
fun stripSnippetHtml(s: String): String =
    s.replace(Regex("<[^>]+>"), "").replace("&quot;", "\"").replace("&amp;", "&").trim()

fun formatDuration(ms: Long): String {
    val totalSec = ms / 1000
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return when {
        h > 0 -> "${h}h ${m}m"
        m > 0 -> "${m}m ${s}s"
        else -> "${s}s"
    }
}

fun formatMinutes(ms: Long): String {
    val minutes = ms / 60000.0
    return if (minutes >= 100) "${minutes.toInt()}" else String.format("%.1f", minutes)
}
