package com.rabbithole.app.feature.graph

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rabbithole.app.data.ReadingRepository
import com.rabbithole.app.data.local.ArticleEntity
import com.rabbithole.app.data.local.GraphEdgeEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

data class GraphNode(
    val id: String,
    val title: String,
    val thumbnailUrl: String?,
    val radius: Float,       // world units
    var x: Float,
    var y: Float,
)

data class GraphEdge(val fromId: String, val toId: String)

data class GraphModel(
    val nodes: List<GraphNode>,
    val edges: List<GraphEdge>,
)

class GraphViewModel(readingRepo: ReadingRepository) : ViewModel() {

    val graph: StateFlow<GraphModel> =
        combine(readingRepo.observeAllArticles(), readingRepo.observeEdges()) { articles, edges ->
            articles to edges
        }.map { (articles, edges) ->
            withContext(Dispatchers.Default) { buildLayout(articles, edges) }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), GraphModel(emptyList(), emptyList()))

    private fun buildLayout(articles: List<ArticleEntity>, edges: List<GraphEdgeEntity>): GraphModel {
        if (articles.isEmpty()) return GraphModel(emptyList(), emptyList())
        val ids = articles.map { it.id }.toSet()
        val validEdges = edges.filter { it.fromArticleId in ids && it.toArticleId in ids }
            .map { GraphEdge(it.fromArticleId, it.toArticleId) }

        val n = articles.size
        val nodes = articles.mapIndexed { i, a ->
            val ratio = if (a.estimatedReadMs > 0)
                (a.totalEngagedMs.toDouble() / a.estimatedReadMs).coerceIn(0.05, 3.0)
            else 0.4
            val radius = (26.0 + 44.0 * sqrt(ratio / 3.0)).toFloat()
            // Deterministic seed on a circle so layout is stable across runs.
            val angle = (2.0 * Math.PI * i / n)
            GraphNode(
                id = a.id,
                title = a.displayTitle,
                thumbnailUrl = a.thumbnailUrl,
                radius = radius,
                x = (Math.cos(angle) * (120 + n * 6)).toFloat(),
                y = (Math.sin(angle) * (120 + n * 6)).toFloat(),
            )
        }
        simulate(nodes, validEdges)
        return GraphModel(nodes, validEdges)
    }

    /** Lightweight Fruchterman-Reingold style force layout. */
    private fun simulate(nodes: List<GraphNode>, edges: List<GraphEdge>) {
        val n = nodes.size
        if (n < 2) return
        val index = nodes.withIndex().associate { it.value.id to it.index }
        val area = (n * 9000.0)
        val k = sqrt(area / n)
        var temp = k * 2
        val iterations = if (n > 200) 200 else 350

        val dx = DoubleArray(n)
        val dy = DoubleArray(n)
        repeat(iterations) {
            for (i in 0 until n) { dx[i] = 0.0; dy[i] = 0.0 }
            // Repulsion
            for (i in 0 until n) {
                for (j in i + 1 until n) {
                    var deltaX = (nodes[i].x - nodes[j].x).toDouble()
                    var deltaY = (nodes[i].y - nodes[j].y).toDouble()
                    var dist = sqrt(deltaX * deltaX + deltaY * deltaY)
                    if (dist < 0.01) { deltaX = (i - j).toDouble() * 0.1 + 0.1; deltaY = 0.1; dist = 0.2 }
                    val force = (k * k) / dist
                    val fx = (deltaX / dist) * force
                    val fy = (deltaY / dist) * force
                    dx[i] += fx; dy[i] += fy
                    dx[j] -= fx; dy[j] -= fy
                }
            }
            // Attraction along edges
            for (e in edges) {
                val a = index[e.fromId] ?: continue
                val b = index[e.toId] ?: continue
                val deltaX = (nodes[a].x - nodes[b].x).toDouble()
                val deltaY = (nodes[a].y - nodes[b].y).toDouble()
                val dist = sqrt(deltaX * deltaX + deltaY * deltaY).coerceAtLeast(0.01)
                val force = (dist * dist) / k
                val fx = (deltaX / dist) * force
                val fy = (deltaY / dist) * force
                dx[a] -= fx; dy[a] -= fy
                dx[b] += fx; dy[b] += fy
            }
            // Apply with temperature-limited displacement
            for (i in 0 until n) {
                val disp = sqrt(dx[i] * dx[i] + dy[i] * dy[i]).coerceAtLeast(0.01)
                nodes[i].x += ((dx[i] / disp) * minOf(disp, temp)).toFloat()
                nodes[i].y += ((dy[i] / disp) * minOf(disp, temp)).toFloat()
            }
            temp *= 0.97
        }
    }
}
