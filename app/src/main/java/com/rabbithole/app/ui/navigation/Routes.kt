package com.rabbithole.app.ui.navigation

import android.net.Uri

object Routes {
    const val HOME = "home"
    const val GRAPH = "graph"
    const val STATS = "stats"
    const val SETTINGS = "settings"

    // article/{lang}/{title}?from={fromId}&via={via}; via is one of data.local.Via
    const val ARTICLE = "article/{lang}/{title}?from={from}&via={via}"
    const val ARTICLE_DETAIL = "detail/{articleId}"
    const val HOLE = "hole/{key}"
    const val TOP_READ = "top-read"
    const val HISTORY = "history"
    const val SUBJECT = "subject"
    const val READING_LIST = "reading-list"
    const val CATEGORY = "category/{variant}/{key}?sub={sub}"

    fun article(lang: String, title: String, fromId: String? = null, via: String): String {
        val t = Uri.encode(title)
        val from = if (fromId.isNullOrBlank()) "" else "from=${Uri.encode(fromId)}&"
        return "article/$lang/$t?${from}via=$via"
    }

    fun detail(articleId: String): String = "detail/${Uri.encode(articleId)}"

    fun hole(key: Long): String = "hole/$key"

    fun category(variant: String, key: String, sub: String? = null): String =
        "category/$variant/${Uri.encode(key)}" + (sub?.let { "?sub=${Uri.encode(it)}" } ?: "")
}

/** Top-level destinations shown in the bottom navigation bar. */
enum class TopLevel(val route: String, val label: String) {
    Home(Routes.HOME, "Home"),
    Graph(Routes.GRAPH, "Holes"),
    Stats(Routes.STATS, "Stats"),
    Settings(Routes.SETTINGS, "Settings"),
}
