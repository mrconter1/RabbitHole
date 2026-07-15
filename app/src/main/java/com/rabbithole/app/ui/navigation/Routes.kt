package com.rabbithole.app.ui.navigation

import android.net.Uri

object Routes {
    const val HOME = "home"
    const val GRAPH = "graph"
    const val STATS = "stats"
    const val SETTINGS = "settings"

    // article/{lang}/{title}?from={fromId}
    const val ARTICLE = "article/{lang}/{title}?from={from}"
    const val ARTICLE_DETAIL = "detail/{articleId}"

    fun article(lang: String, title: String, fromId: String? = null): String {
        val t = Uri.encode(title)
        val base = "article/$lang/$t"
        return if (fromId.isNullOrBlank()) base else "$base?from=${Uri.encode(fromId)}"
    }

    fun detail(articleId: String): String = "detail/${Uri.encode(articleId)}"
}

/** Top-level destinations shown in the bottom navigation bar. */
enum class TopLevel(val route: String, val label: String) {
    Home(Routes.HOME, "Home"),
    Graph(Routes.GRAPH, "Graph"),
    Stats(Routes.STATS, "Stats"),
    Settings(Routes.SETTINGS, "Settings"),
}
