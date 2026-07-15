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
            // Size by engaged time relative to estimated read time; wide, visible spread.
            val ratio = if (a.estimatedReadMs > 0)
                (a.totalEngagedMs.toDouble() / a.estimatedReadMs).coerceIn(0.0, 2.0)
            else 0.0
            val radius = (34.0 + 58.0 * sqrt(ratio / 2.0)).toFloat() // ~34..92 world units
            // Deterministic seed on a circle so layout is stable across runs.
            val angle = (2.0 * Math.PI * i / n)
            val seedR = 240.0 + n * 14.0
            GraphNode(
                id = a.id,
                title = a.displayTitle,
                thumbnailUrl = a.thumbnailUrl,
                radius = radius,
                x = (Math.cos(angle) * seedR).toFloat(),
                y = (Math.sin(angle) * seedR).toFloat(),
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
        // Ideal spacing scales with node size so big nodes don't overlap.
        val avgRadius = nodes.map { it.radius }.average()
        val k = (avgRadius * 2.6) + 90.0
        var temp = k * 2.5
        val iterations = if (n > 200) 220 else 380

        val dx = DoubleArray(n)
        val dy = DoubleArray(n)
        repeat(iterations) {
            for (i in 0 until n) { dx[i] = 0.0; dy[i] = 0.0 }
            // Repulsion (kept clear of each node's radius so circles never overlap)
            for (i in 0 until n) {
                for (j in i + 1 until n) {
                    var deltaX = (nodes[i].x - nodes[j].x).toDouble()
                    var deltaY = (nodes[i].y - nodes[j].y).toDouble()
                    var dist = sqrt(deltaX * deltaX + deltaY * deltaY)
                    if (dist < 0.01) { deltaX = (i - j).toDouble() * 0.1 + 0.1; deltaY = 0.1; dist = 0.2 }
                    val gap = (dist - nodes[i].radius - nodes[j].radius).coerceAtLeast(1.0)
                    val force = (k * k) / gap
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
