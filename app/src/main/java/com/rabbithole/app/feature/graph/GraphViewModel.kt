package com.rabbithole.app.feature.graph

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rabbithole.app.data.ReadingRepository
import com.rabbithole.app.data.local.ArticleEntity
import com.rabbithole.app.data.local.GraphEdgeEntity
import com.rabbithole.app.data.local.NodePositionEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class GraphNode(
    val id: String,
    val title: String,
    val thumbnailUrl: String?,
    val radius: Float,       // world units
    val topic: Topic,
    var x: Float,
    var y: Float,
)

data class GraphEdge(val fromId: String, val toId: String)

data class GraphModel(
    val nodes: List<GraphNode>,
    val edges: List<GraphEdge>,
)

/**
 * Builds the exploration graph with a STABLE, incrementally grown layout:
 * - node positions are persisted, so the map survives restarts and stays recognizable
 * - new nodes spawn next to the node they were navigated from (least-crowded angle)
 * - existing nodes only drift gently (low-temperature relax with strong inertia)
 * - engaged-time changes only resize nodes; they never trigger a re-layout
 */
class GraphViewModel(private val readingRepo: ReadingRepository) : ViewModel() {

    /** id -> (x, y) world position; authoritative between structural changes. */
    private val positionCache = HashMap<String, Pair<Float, Float>>()
    private var structureKey: Pair<Set<String>, Set<GraphEdge>>? = null
    private var persistedLoaded = false

    val graph: StateFlow<GraphModel> =
        combine(readingRepo.observeAllArticles(), readingRepo.observeEdges()) { articles, edges ->
            articles to edges
        }.map { (articles, edges) ->
            withContext(Dispatchers.Default) { buildLayout(articles, edges) }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), GraphModel(emptyList(), emptyList()))

    private suspend fun buildLayout(
        articles: List<ArticleEntity>,
        edges: List<GraphEdgeEntity>,
    ): GraphModel {
        if (articles.isEmpty()) return GraphModel(emptyList(), emptyList())

        if (!persistedLoaded) {
            persistedLoaded = true
            readingRepo.getNodePositions().forEach { positionCache[it.articleId] = it.x to it.y }
        }

        val ids = articles.map { it.id }.toSet()
        val validEdges = edges.filter { it.fromArticleId in ids && it.toArticleId in ids }
            .map { GraphEdge(it.fromArticleId, it.toArticleId) }

        // Size nodes RELATIVE to each other by engaged reading time, so differences are
        // always visible: the most-read article is the biggest node.
        val maxEngaged = articles.maxOf { it.totalEngagedMs }.coerceAtLeast(1L)
        val nodes = articles.map { a ->
            val frac = a.totalEngagedMs.toDouble() / maxEngaged
            GraphNode(
                id = a.id,
                title = a.displayTitle,
                thumbnailUrl = a.thumbnailUrl,
                radius = (30.0 + 55.0 * sqrt(frac)).toFloat(), // ~30..85 world units
                topic = classifyTopic(a.displayTitle, a.description),
                x = 0f,
                y = 0f,
            )
        }
        nodes.forEach { n -> positionCache[n.id]?.let { n.x = it.first; n.y = it.second } }

        val key = ids to validEdges.toSet()
        val structureChanged = key != structureKey
        if (structureChanged) {
            structureKey = key
            val newNodes = nodes.filter { it.id !in positionCache }
            when {
                newNodes.size == nodes.size -> {
                    // First layout ever: circle seed + full simulation.
                    seedCircle(nodes)
                    simulate(nodes, validEdges, warm = false, freeIds = null)
                }
                else -> {
                    if (newNodes.isNotEmpty()) seedNewNodes(newNodes, nodes, validEdges)
                    // Gentle settle: newcomers move freely, veterans barely drift.
                    simulate(nodes, validEdges, warm = true, freeIds = newNodes.map { it.id }.toSet())
                }
            }
            nodes.forEach { positionCache[it.id] = it.x to it.y }
            readingRepo.saveNodePositions(nodes.map { NodePositionEntity(it.id, it.x, it.y) })
        }
        return GraphModel(nodes, validEdges)
    }

    private fun seedCircle(nodes: List<GraphNode>) {
        val n = nodes.size
        nodes.forEachIndexed { i, node ->
            val angle = 2.0 * PI * i / n
            val seedR = 120.0 + n * 8.0
            node.x = (cos(angle) * seedR).toFloat()
            node.y = (sin(angle) * seedR).toFloat()
        }
    }

    /**
     * Places each new node next to its parent (the node it was navigated from, falling
     * back to any neighbor), in the parent's least-crowded direction. Unlinked articles
     * land on the periphery of the existing map instead.
     */
    private fun seedNewNodes(
        newNodes: List<GraphNode>,
        allNodes: List<GraphNode>,
        edges: List<GraphEdge>,
    ) {
        val byId = allNodes.associateBy { it.id }
        val placed = allNodes.filter { it.id in positionCache }.map { it.id }.toMutableSet()

        newNodes.forEach { node ->
            val parentId =
                edges.firstOrNull { it.toId == node.id && it.fromId in placed }?.fromId
                    ?: edges.firstOrNull { it.fromId == node.id && it.toId in placed }?.toId
            val parent = parentId?.let { byId[it] }

            if (parent != null) {
                // Angle: middle of the widest angular gap between the parent's neighbors.
                val neighborAngles = edges
                    .mapNotNull {
                        val otherId = when {
                            it.fromId == parent.id -> it.toId
                            it.toId == parent.id -> it.fromId
                            else -> null
                        }
                        otherId?.takeIf { o -> o in placed && o != node.id }?.let { o -> byId[o] }
                    }
                    .map { atan2((it.y - parent.y).toDouble(), (it.x - parent.x).toDouble()) }
                    .sorted()
                val angle = when {
                    neighborAngles.isEmpty() ->
                        (node.id.hashCode().toDouble() % 360.0) * PI / 180.0
                    else -> {
                        var bestGap = -1.0
                        var bestMid = 0.0
                        for (i in neighborAngles.indices) {
                            val a = neighborAngles[i]
                            val b = if (i == neighborAngles.lastIndex)
                                neighborAngles.first() + 2 * PI else neighborAngles[i + 1]
                            if (b - a > bestGap) { bestGap = b - a; bestMid = (a + b) / 2 }
                        }
                        bestMid
                    }
                }
                val dist = parent.radius + node.radius + 60f
                node.x = parent.x + (cos(angle) * dist).toFloat()
                node.y = parent.y + (sin(angle) * dist).toFloat()
            } else {
                // No link into the existing map: bud off the periphery.
                val known = allNodes.filter { it.id in placed }
                val cxm = known.map { it.x }.average().toFloat()
                val cym = known.map { it.y }.average().toFloat()
                val reach = known.maxOfOrNull {
                    sqrt(((it.x - cxm) * (it.x - cxm) + (it.y - cym) * (it.y - cym)).toDouble())
                }?.toFloat() ?: 0f
                val angle = (node.id.hashCode().toDouble() % 360.0) * PI / 180.0
                val dist = reach + node.radius + 100f
                node.x = cxm + (cos(angle) * dist).toFloat()
                node.y = cym + (sin(angle) * dist).toFloat()
            }
            placed.add(node.id)
        }
    }

    /**
     * Fruchterman-Reingold style force layout.
     * Full mode: high temperature, many iterations, real gravity - global untangling.
     * Warm mode: low temperature, few iterations, near-zero gravity, and nodes outside
     * [freeIds] get strong inertia so the existing map only drifts gently.
     */
    private fun simulate(
        nodes: List<GraphNode>,
        edges: List<GraphEdge>,
        warm: Boolean,
        freeIds: Set<String>?,
    ) {
        val n = nodes.size
        if (n < 2) return
        val index = nodes.withIndex().associate { it.value.id to it.index }
        val avgRadius = nodes.map { it.radius }.average()
        val k = (avgRadius * 1.7) + 30.0
        var temp = if (warm) k * 0.5 else k * 2.0
        val iterations = if (warm) 90 else if (n > 200) 220 else 380
        val gravity = if (warm) 0.015 else 0.09
        val inertia = DoubleArray(n) { i ->
            if (freeIds == null || nodes[i].id in freeIds) 1.0 else 0.25
        }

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
            // Gravity toward origin, then temperature- and inertia-limited displacement.
            for (i in 0 until n) {
                dx[i] -= nodes[i].x * gravity
                dy[i] -= nodes[i].y * gravity
                val disp = sqrt(dx[i] * dx[i] + dy[i] * dy[i]).coerceAtLeast(0.01)
                val step = minOf(disp, temp) * inertia[i]
                nodes[i].x += ((dx[i] / disp) * step).toFloat()
                nodes[i].y += ((dy[i] / disp) * step).toFloat()
            }
            temp *= 0.97
        }

        // Re-center only on full layouts; warm relaxes must not shift the saved map.
        if (!warm) {
            val meanX = nodes.map { it.x }.average().toFloat()
            val meanY = nodes.map { it.y }.average().toFloat()
            nodes.forEach { it.x -= meanX; it.y -= meanY }
        }
    }
}
