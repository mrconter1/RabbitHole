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
import com.rabbithole.app.feature.article.ArticleScreen
import com.rabbithole.app.feature.detail.ArticleDetailScreen
import com.rabbithole.app.feature.graph.GraphScreen
import com.rabbithole.app.feature.home.HomeScreen
import com.rabbithole.app.feature.settings.SettingsScreen
import com.rabbithole.app.feature.stats.StatsScreen

@Composable
fun RabbitApp() {
    val navController = rememberNavController()
    val history = rememberBrowseHistory()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route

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
                        onOpenArticle = { lang, title ->
                            history.onForwardNavigation()
                            navController.navigate(Routes.article(lang, title, null))
                        },
                        onPickLanguage = {
                            navController.navigate(Routes.SETTINGS) { launchSingleTop = true }
                        },
                    )
                }
            }
            composable(Routes.GRAPH) {
                Box(Modifier.padding(padding)) {
                    GraphScreen(
                        onOpenArticle = { lang, title ->
                            history.onForwardNavigation()
                            navController.navigate(Routes.article(lang, title, null))
                        },
                        onOpenDetail = { id -> navController.navigate(Routes.detail(id)) },
                    )
                }
            }
            composable(Routes.STATS) { Box(Modifier.padding(padding)) { StatsScreen() } }
            composable(Routes.SETTINGS) { Box(Modifier.padding(padding)) { SettingsScreen() } }

            composable(
                route = Routes.ARTICLE,
                arguments = listOf(
                    navArgument("lang") { type = NavType.StringType },
                    navArgument("title") { type = NavType.StringType },
                    navArgument("from") {
                        type = NavType.StringType; nullable = true; defaultValue = null
                    },
                ),
            ) { entry ->
                val lang = entry.arguments?.getString("lang") ?: "en"
                val title = entry.arguments?.getString("title") ?: return@composable
                val from = entry.arguments?.getString("from")
                ArticleScreen(
                    lang = lang,
                    title = title,
                    fromId = from,
                    onNavigateToArticle = { l, t, f ->
                        history.onForwardNavigation()
                        navController.navigate(Routes.article(l, t, f))
                    },
                    onBack = {
                        history.pushOnBack(ForwardEntry(lang, title, from))
                        navController.popBackStack()
                    },
                    onForward = {
                        history.popForward()?.let {
                            navController.navigate(Routes.article(it.lang, it.title, it.fromId))
                        }
                    },
                    onHome = {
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
                        navController.navigate(Routes.article(lang, title, null))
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
