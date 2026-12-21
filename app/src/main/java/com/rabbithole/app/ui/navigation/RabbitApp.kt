package com.rabbithole.app.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.compose.runtime.LaunchedEffect
import com.rabbithole.app.data.local.EventType
import com.rabbithole.app.data.local.Via
import com.rabbithole.app.di.rememberContainer
import com.rabbithole.app.feature.article.ArticleScreen
import com.rabbithole.app.feature.detail.ArticleDetailScreen
import com.rabbithole.app.feature.holes.HoleDetailScreen
import com.rabbithole.app.feature.holes.HolesScreen
import com.rabbithole.app.feature.home.HomeScreen
import com.rabbithole.app.feature.settings.SettingsScreen
import com.rabbithole.app.feature.stats.CategoryVariant
import com.rabbithole.app.feature.stats.CategoryScreen
import com.rabbithole.app.feature.stats.StatsScreen
import com.rabbithole.app.feature.stats.TopReadScreen
import com.rabbithole.app.feature.history.HistoryScreen
import com.rabbithole.app.feature.readinglist.ReadingListScreen
import com.rabbithole.app.feature.subject.SubjectScreen

@Composable
fun RabbitApp() {
    val navController = rememberNavController()
    val history = rememberBrowseHistory()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    val container = rememberContainer()

    // Log every top-level tab the user lands on (articles log their own opens).
    LaunchedEffect(currentRoute) {
        if (currentRoute != null && currentRoute in TopLevel.entries.map { it.route }) {
            container.eventLog.log(EventType.TAB, text = currentRoute)
        }
    }

    val showBottomBar = currentRoute in TopLevel.entries.map { it.route }

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp,
                ) {
                    TopLevel.entries.forEach { dest ->
                        NavigationBarItem(
                            selected = currentRoute == dest.route,
                            onClick = {
                                navController.navigate(dest.route) {
                                    popUpTo(Routes.HOME) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(iconFor(dest), contentDescription = dest.label) },
                            label = { Text(dest.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                        )
                    }
                }
            }
        },
    ) { padding ->
        // Top-level screens sit inside the scaffold insets; the full-screen article/detail
        // routes manage their own insets via their own top bars (avoids a double top gap).
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            modifier = Modifier.fillMaxSize(),
        ) {
            composable(Routes.HOME) {
                Box(Modifier.padding(padding)) {
                    HomeScreen(
                        onOpenArticle = { lang, title, via ->
                            history.onForwardNavigation()
                            navController.navigate(Routes.article(lang, title, null, via))
                        },
                        onPickLanguage = {
                            navController.navigate(Routes.SETTINGS) { launchSingleTop = true }
                        },
                        onOpenHistory = { navController.navigate(Routes.HISTORY) },
                        onAskSubject = { navController.navigate(Routes.SUBJECT) },
                        onOpenReadingList = { navController.navigate(Routes.READING_LIST) },
                    )
                }
            }
            composable(Routes.GRAPH) {
                Box(Modifier.padding(padding)) {
                    HolesScreen(
                        onOpenHole = { key -> navController.navigate(Routes.hole(key)) },
                        onOpenDetail = { id -> navController.navigate(Routes.detail(id)) },
                    )
                }
            }
            composable(
                route = Routes.HOLE,
                arguments = listOf(navArgument("key") { type = NavType.LongType }),
            ) { entry ->
                HoleDetailScreen(
                    holeKey = entry.arguments?.getLong("key") ?: return@composable,
                    onBack = { navController.popBackStack() },
                    onOpenArticle = { lang, title ->
                        history.onForwardNavigation()
                        navController.navigate(Routes.article(lang, title, null, Via.GRAPH))
                    },
                    onOpenDetail = { id -> navController.navigate(Routes.detail(id)) },
                )
            }
            composable(Routes.STATS) {
                Box(Modifier.padding(padding)) {
                    StatsScreen(
                        onOpenCategory = { v, key -> navController.navigate(Routes.category(v.name, key)) },
                        onOpenDetail = { id -> navController.navigate(Routes.detail(id)) },
                        onOpenHole = { key -> navController.navigate(Routes.hole(key)) },
                        onOpenTopRead = { navController.navigate(Routes.TOP_READ) },
                    )
                }
            }
            composable(Routes.HISTORY) {
                HistoryScreen(
                    onBack = { navController.popBackStack() },
                    onOpenArticle = { lang, title ->
                        history.onForwardNavigation()
                        navController.navigate(Routes.article(lang, title, null, Via.HISTORY))
                    },
                )
            }
            composable(Routes.SUBJECT) {
                SubjectScreen(
                    onBack = { navController.popBackStack() },
                    onOpenArticle = { lang, title ->
                        history.onForwardNavigation()
                        navController.navigate(Routes.article(lang, title, null, Via.SUBJECT))
                    },
                )
            }
            composable(Routes.READING_LIST) {
                ReadingListScreen(
                    onBack = { navController.popBackStack() },
                    onOpenArticle = { lang, title ->
                        history.onForwardNavigation()
                        navController.navigate(Routes.article(lang, title, null, Via.SAVED))
                    },
                )
            }
            composable(Routes.TOP_READ) {
                TopReadScreen(
                    onBack = { navController.popBackStack() },
                    onOpenDetail = { id -> navController.navigate(Routes.detail(id)) },
                )
            }
            composable(
                route = Routes.CATEGORY,
                arguments = listOf(
                    navArgument("variant") { type = NavType.StringType },
                    navArgument("key") { type = NavType.StringType },
                    navArgument("sub") { type = NavType.StringType; nullable = true; defaultValue = null },
                ),
            ) { entry ->
                val variant = entry.arguments?.getString("variant")
                    ?.let { n -> CategoryVariant.entries.firstOrNull { it.name == n } } ?: return@composable
                val key = entry.arguments?.getString("key") ?: return@composable
                CategoryScreen(
                    variant = variant,
                    key = key,
                    subKey = entry.arguments?.getString("sub"),
                    onBack = { navController.popBackStack() },
                    onOpenSub = { sub -> navController.navigate(Routes.category(variant.name, key, sub)) },
                    onOpenDetail = { id -> navController.navigate(Routes.detail(id)) },
                )
            }
            composable(Routes.SETTINGS) { Box(Modifier.padding(padding)) { SettingsScreen() } }

            composable(
                route = Routes.ARTICLE,
                arguments = listOf(
                    navArgument("lang") { type = NavType.StringType },
                    navArgument("title") { type = NavType.StringType },
                    navArgument("from") {
                        type = NavType.StringType; nullable = true; defaultValue = null
                    },
                    navArgument("via") {
                        type = NavType.StringType; defaultValue = Via.UNKNOWN
                    },
                ),
            ) { entry ->
                val lang = entry.arguments?.getString("lang") ?: "en"
                val title = entry.arguments?.getString("title") ?: return@composable
                val from = entry.arguments?.getString("from")
                val via = entry.arguments?.getString("via") ?: Via.UNKNOWN
                ArticleScreen(
                    lang = lang,
                    title = title,
                    fromId = from,
                    via = via,
                    onNavigateToArticle = { l, t, f, v ->
                        history.onForwardNavigation()
                        navController.navigate(Routes.article(l, t, f, v))
                    },
                    onBack = {
                        container.eventLog.log(EventType.BACK, articleId = "$lang:$title")
                        history.pushOnBack(ForwardEntry(lang, title, from))
                        navController.popBackStack()
                    },
                    onForward = {
                        history.popForward()?.let {
                            container.eventLog.log(EventType.FORWARD, articleId = "${it.lang}:${it.title}")
                            navController.navigate(Routes.article(it.lang, it.title, it.fromId, Via.FORWARD))
                        }
                    },
                    onHome = {
                        container.eventLog.log(EventType.HOME, articleId = "$lang:$title")
                        history.onForwardNavigation()
                        navController.navigate(Routes.HOME) {
                            popUpTo(Routes.HOME) { inclusive = false }
                            launchSingleTop = true
                        }
                    },
                    canForward = history.canForward,
                )
            }

            composable(
                route = Routes.ARTICLE_DETAIL,
                arguments = listOf(navArgument("articleId") { type = NavType.StringType }),
            ) { entry ->
                val id = entry.arguments?.getString("articleId") ?: return@composable
                ArticleDetailScreen(
                    articleId = id,
                    onBack = { navController.popBackStack() },
                    onOpenArticle = { lang, title ->
                        history.onForwardNavigation()
                        navController.navigate(Routes.article(lang, title, null, Via.DETAIL))
                    },
                )
            }
        }
    }
}

private fun iconFor(dest: TopLevel): ImageVector = when (dest) {
    TopLevel.Home -> Icons.Rounded.AutoStories
    TopLevel.Graph -> Icons.Rounded.Hub
    TopLevel.Stats -> Icons.Rounded.Insights
    TopLevel.Settings -> Icons.Rounded.Tune
}
