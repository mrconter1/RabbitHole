package com.rabbithole.app.feature.graph

import com.rabbithole.app.data.local.ArticleEntity
import com.rabbithole.app.feature.holes.RabbitHole
import kotlin.math.sqrt

data class GraphNode(
    /** Unique node id. Equals [articleId] in a single-hole graph; "<holeKey>|<articleId>" on the map. */
    val id: String,
    val articleId: String,
    /** The hole this node belongs to (the map shows one copy of an article per hole). */
    val holeKey: Long,
    val title: String,
    val thumbnailUrl: String?,
    val radius: Float,       // world units
    val topic: Topic,
    /** How many OTHER rabbit holes this article also appears in. */
    val otherHoles: Int,
    var x: Float,
    var y: Float,
)

/** [bridge] edges join two copies of the same article in different holes (map only). */
data class GraphEdge(val fromId: String, val toId: String, val bridge: Boolean = false)

data class GraphModel(
    val nodes: List<GraphNode>,
    val edges: List<GraphEdge>,
)

private const val SPACING_X = 190f
private const val SPACING_Y = 210f

/**
 * Lays one rabbit hole out as a tidy top-down tree: the root on top, each article under
 * the article it was reached from (its first incoming link), siblings side by side and
 * parents centered over their children. Deterministic and instant, so the same hole
 * always looks the same and there is no simulation to lag.
 */
fun layoutHole(
    hole: RabbitHole,
    articles: Map<String, ArticleEntity>,
    holeCountOf: (String) -> Int,
    topicOf: (ArticleEntity?) -> Topic,
    nodeIdPrefix: String = "",
    /**
     * Reading time that maps to the biggest circle. Defaults to this hole's own maximum;
     * the map passes the maximum over every hole so sizes compare across the whole map.
     */
    maxEngagedMs: Long? = null,
    /** Circle radius for no reading time and for [maxEngagedMs], in world units. */
    minRadius: Float = 34f,
    maxRadius: Float = 80f,
): GraphModel {
    val children = LinkedHashMap<String, MutableList<String>>()
    val placed = hashSetOf(hole.articleIds.first())
    hole.edges.forEach { (from, to) ->
        if (to !in placed) {
            placed += to
            children.getOrPut(from) { mutableListOf() } += to
        }
    }

    val maxEngaged = (maxEngagedMs ?: hole.engagedMs.values.maxOrNull() ?: 0L).coerceAtLeast(1L)
    val nodes = LinkedHashMap<String, GraphNode>()
    var nextLeafX = 0f

    fun place(id: String, depth: Int): Float {
        val kids = children[id].orEmpty()
        val x = if (kids.isEmpty()) {
            nextLeafX.also { nextLeafX += SPACING_X }
        } else {
            val xs = kids.map { place(it, depth + 1) }
            (xs.first() + xs.last()) / 2f
        }
        val a = articles[id]
        val frac = (hole.engagedMs[id] ?: 0L).toDouble() / maxEngaged
        nodes[id] = GraphNode(
            id = nodeIdPrefix + id,
            articleId = id,
            holeKey = hole.key,
            title = a?.displayTitle ?: id.substringAfter(':'),
            thumbnailUrl = a?.thumbnailUrl,
            radius = (minRadius + (maxRadius - minRadius) * sqrt(frac)).toFloat(),
            topic = topicOf(a),
            otherHoles = (holeCountOf(id) - 1).coerceAtLeast(0),
            x = x,
            y = depth * SPACING_Y,
        )
        return x
    }

    place(hole.articleIds.first(), 0)
    // Defensive: anything not reachable from the root gets its own column at the end.
    hole.articleIds.filter { it !in nodes }.forEach { place(it, 0) }

    // Center on the origin so the camera's fit math stays simple.
    val cx = (nodes.values.minOf { it.x } + nodes.values.maxOf { it.x }) / 2f
    val cy = (nodes.values.minOf { it.y } + nodes.values.maxOf { it.y }) / 2f
    nodes.values.forEach { it.x -= cx; it.y -= cy }

    val edges = hole.edges.distinct().map { GraphEdge(nodeIdPrefix + it.first, nodeIdPrefix + it.second) }
    return GraphModel(hole.articleIds.mapNotNull { nodes[it] }, edges)
}

private const val CLUSTER_GAP = 260f

/**
 * Every rabbit hole on one map: each hole is its own tidy tree (see [layoutHole]),
 * packed oldest-first into rows like text on a page, so holes never tangle into each
 * other. An article read in several holes appears once per hole, and dashed bridge
 * edges join its copies - that is where your rabbit holes meet.
 */
fun layoutAllHoles(
    holes: List<RabbitHole>,
    articles: Map<String, ArticleEntity>,
    holeCountOf: (String) -> Int,
    topicOf: (ArticleEntity?) -> Topic,
): GraphModel {
    if (holes.isEmpty()) return GraphModel(emptyList(), emptyList())
    // One global scale: the longest read anywhere on the map gets the biggest circle.
    val globalMax = holes.maxOf { h -> h.engagedMs.values.maxOrNull() ?: 0L }
    val clusters = holes.sortedBy { it.startedAt }.map {
        layoutHole(it, articles, holeCountOf, topicOf, nodeIdPrefix = "${it.key}|", maxEngagedMs = globalMax,
            // Wider range than a single hole so long reads stand out across the map.
            minRadius = 20f, maxRadius = 95f)
    }
    fun bounds(g: GraphModel) = floatArrayOf(
        g.nodes.minOf { it.x - it.radius }, g.nodes.minOf { it.y - it.radius },
        g.nodes.maxOf { it.x + it.radius }, g.nodes.maxOf { it.y + it.radius },
    )
    // Row width aiming for a roughly portrait page (taller than wide, like the phone).
    val area = clusters.sumOf { val b = bounds(it); ((b[2] - b[0] + CLUSTER_GAP) * (b[3] - b[1] + CLUSTER_GAP)).toDouble() }
    val rowWidth = sqrt(area * 0.6).toFloat()

    var x = 0f
    var y = 0f
    var rowHeight = 0f
    val nodes = ArrayList<GraphNode>()
    val edges = ArrayList<GraphEdge>()
    for (g in clusters) {
        val b = bounds(g)
        val w = b[2] - b[0]
        val h = b[3] - b[1]
        if (x > 0f && x + w > rowWidth) { x = 0f; y += rowHeight + CLUSTER_GAP; rowHeight = 0f }
        g.nodes.forEach { it.x += x - b[0]; it.y += y - b[1] }
        nodes += g.nodes
        edges += g.edges
        x += w + CLUSTER_GAP
        rowHeight = maxOf(rowHeight, h)
    }
    // Chain the copies of each shared article, oldest hole to newest.
    nodes.groupBy { it.articleId }.values.filter { it.size > 1 }.forEach { copies ->
        copies.zipWithNext { a, b -> edges += GraphEdge(a.id, b.id, bridge = true) }
    }
    // Center on the origin like a single hole, so the camera's fit math is shared.
    val cx = (nodes.minOf { it.x } + nodes.maxOf { it.x }) / 2f
    val cy = (nodes.minOf { it.y } + nodes.maxOf { it.y }) / 2f
    nodes.forEach { it.x -= cx; it.y -= cy }
    return GraphModel(nodes, edges)
}
