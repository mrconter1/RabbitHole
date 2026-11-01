package com.rabbithole.app.feature.stats

import com.rabbithole.app.data.local.ArticleEntity
import com.rabbithole.app.feature.graph.TopicResolver

/** Ways to arrange categories in two levels; switchable on the Stats screen to compare. */
enum class CategoryVariant(val label: String, val description: String) {
    SubjectKind("Subject › Kind", "What it is about, then people, events, places…"),
    KindSubject("Kind › Subject", "People, events, places…, then what they are about"),
    SubjectField("Subject › Field", "What it is about, then a finer field or region"),
}

/** One group at either level. [key] is stable for navigation; [colorArgb] tints its bar. */
data class CategoryGroup(
    val key: String,
    val label: String,
    val colorArgb: Long,
    val engagedMs: Long,
    val articles: List<ArticleEntity>,
)

private data class Level(val key: String, val label: String, val colorArgb: Long)

private fun level1(a: ArticleEntity, r: TopicResolver, v: CategoryVariant): Level = when (v) {
    CategoryVariant.KindSubject -> r.kindOf(a).let { Level(it.name, it.label, it.colorArgb) }
    else -> r.subjectOf(a).let { Level(it.name, it.label, it.colorArgb) }
}

private fun level2(a: ArticleEntity, r: TopicResolver, v: CategoryVariant): Level = when (v) {
    CategoryVariant.SubjectKind -> r.kindOf(a).let { Level(it.name, it.label, it.colorArgb) }
    CategoryVariant.KindSubject -> r.subjectOf(a).let { Level(it.name, it.label, it.colorArgb) }
    CategoryVariant.SubjectField -> r.fieldOf(a).let { Level(it, it, r.subjectOf(a).colorArgb) }
}

private fun group(
    articles: List<ArticleEntity>,
    by: (ArticleEntity) -> Level,
): List<CategoryGroup> =
    articles.groupBy(by).map { (lvl, list) ->
        CategoryGroup(
            lvl.key, lvl.label, lvl.colorArgb,
            list.sumOf { it.totalEngagedMs },
            list.sortedByDescending { it.totalEngagedMs },
        )
    }.sortedWith(compareByDescending<CategoryGroup> { it.engagedMs }.thenByDescending { it.articles.size })

/** Level-1 groups, most read first. */
fun topLevelGroups(articles: List<ArticleEntity>, r: TopicResolver, v: CategoryVariant): List<CategoryGroup> =
    group(articles) { level1(it, r, v) }

/** Level-2 groups inside the level-1 group [key], most read first. */
fun subGroups(articles: List<ArticleEntity>, r: TopicResolver, v: CategoryVariant, key: String): List<CategoryGroup> =
    group(articles.filter { level1(it, r, v).key == key }) { level2(it, r, v) }

/** Label and color of the level-1 group [key], for the page title. */
fun topLevelLabel(v: CategoryVariant, key: String): Pair<String, Long>? = when (v) {
    CategoryVariant.KindSubject -> com.rabbithole.app.feature.graph.Kind.entries.firstOrNull { it.name == key }
        ?.let { it.label to it.colorArgb }
    else -> com.rabbithole.app.feature.graph.Topic.entries.firstOrNull { it.name == key }
        ?.let { it.label to it.colorArgb }
}
