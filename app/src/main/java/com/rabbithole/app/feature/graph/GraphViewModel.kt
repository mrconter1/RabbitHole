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

/** A section heading painted on the map (world units, top-left). */
data class MapLabel(var x: Float, var y: Float, val text: String, val colorArgb: Long)

data class GraphModel(
    val nodes: List<GraphNode>,
    val edges: List<GraphEdge>,
    val labels: List<MapLabel> = emptyList(),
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

private const val CLUSTER_GAP = 200f
private const val GROUP_GAP = 320f
private const val SECTION_GAP = 520f
private const val LABEL_HEIGHT = 260f

/** Shelf packing: blocks of (width, height) left to right, wrapping at [rowWidth]. Returns top-left corners. */
private fun shelfPack(sizes: List<Pair<Float, Float>>, rowWidth: Float, gap: Float): List<Pair<Float, Float>> {
    var x = 0f
    var y = 0f
    var rowHeight = 0f
    return sizes.map { (w, h) ->
        if (x > 0f && x + w > rowWidth) { x = 0f; y += rowHeight + gap; rowHeight = 0f }
        (x to y).also { x += w + gap; rowHeight = maxOf(rowHeight, h) }
    }
}

private fun GraphModel.bounds() = floatArrayOf(
    nodes.minOf { it.x - it.radius }, nodes.minOf { it.y - it.radius },
    nodes.maxOf { it.x + it.radius }, nodes.maxOf { it.y + it.radius },
)

private fun GraphModel.shift(dx: Float, dy: Float) {
    nodes.forEach { it.x += dx; it.y += dy }
    labels.forEach { it.x += dx; it.y += dy }
}

/**
 * Every rabbit hole on one map, untangled in three levels:
 * 1. each hole is its own tidy tree (see [layoutHole]);
 * 2. holes that share an article form a group and sit side by side, in the order you
 *    moved between them, so the dashed bridges joining an article's copies stay short;
 * 3. groups go into labeled topic sections (by the group's main topic, biggest section
 *    first), oldest first within a section.
 * Circles share one global scale: the longest read anywhere is the biggest circle.
 */
fun layoutAllHoles(
    holes: List<RabbitHole>,
    articles: Map<String, ArticleEntity>,
    holeCountOf: (String) -> Int,
    topicOf: (ArticleEntity?) -> Topic,
): GraphModel {
    if (holes.isEmpty()) return GraphModel(emptyList(), emptyList())
    val sorted = holes.sortedBy { it.startedAt }
    val globalMax = sorted.maxOf { h -> h.engagedMs.values.maxOrNull() ?: 0L }

    // Holes are neighbours when they share an article; groups are the connected parts.
    val holesWith = HashMap<String, MutableList<Int>>()
    sorted.forEachIndexed { i, h -> h.articleIds.forEach { holesWith.getOrPut(it) { mutableListOf() } += i } }
    val neighbors = Array(sorted.size) { sortedSetOf<Int>() }
    holesWith.values.forEach { ids -> ids.forEach { i -> ids.forEach { j -> if (i != j) neighbors[i] += j } } }

    class Group(val model: GraphModel, val topic: Topic, val startedAt: Long, val w: Float, val h: Float)
    val seen = BooleanArray(sorted.size)
    val groups = ArrayList<Group>()
    for (start in sorted.indices) {
        if (seen[start]) continue
        // Breadth-first from the oldest hole: neighbours in the walk end up neighbours on the map.
        val order = ArrayList<Int>()
        val queue = ArrayDeque(listOf(start))
        seen[start] = true
        while (queue.isNotEmpty()) {
            val i = queue.removeFirst()
            order += i
            neighbors[i].forEach { j -> if (!seen[j]) { seen[j] = true; queue.addLast(j) } }
        }
        val clusters = order.map { i ->
            val h = sorted[i]
            layoutHole(
                h, articles, holeCountOf, topicOf, nodeIdPrefix = "${h.key}|", maxEngagedMs = globalMax,
                // Wider range than a single hole so long reads stand out across the map.
                minRadius = 20f, maxRadius = 95f,
            )
        }
        val sizes = clusters.map { c -> c.bounds().let { (it[2] - it[0]) to (it[3] - it[1]) } }
        val area = sizes.sumOf { ((it.first + CLUSTER_GAP) * (it.second + CLUSTER_GAP)).toDouble() }
        val width = maxOf(sizes.maxOf { it.first }, sqrt(area * 1.6).toFloat())
        val spots = shelfPack(sizes, width, CLUSTER_GAP)
        val nodes = ArrayList<GraphNode>()
        val edges = ArrayList<GraphEdge>()
        clusters.forEachIndexed { k, c ->
            val b = c.bounds()
            c.shift(spots[k].first - b[0], spots[k].second - b[1])
            nodes += c.nodes
            edges += c.edges
        }
        // Main topic by reading time; +1 per article so unread groups still get one.
        val weight = HashMap<Topic, Long>()
        order.forEach { i ->
            sorted[i].articleIds.forEach { a ->
                val t = topicOf(articles[a])
                weight[t] = (weight[t] ?: 0L) + (sorted[i].engagedMs[a] ?: 0L) + 1L
            }
        }
        val model = GraphModel(nodes, edges)
        val b = model.bounds()
        groups += Group(model, weight.maxBy { it.value }.key, sorted[start].startedAt, b[2] - b[0], b[3] - b[1])
    }

    // Topic sections, biggest first, all on one page width.
    val sections = groups.groupBy { it.topic }.entries
        .sortedByDescending { (_, gs) -> gs.sumOf { g -> g.model.nodes.size } }
    val totalArea = groups.sumOf { ((it.w + GROUP_GAP) * (it.h + GROUP_GAP)).toDouble() }
    val pageWidth = maxOf(groups.maxOf { it.w }, sqrt(totalArea * 0.6).toFloat())

    val nodes = ArrayList<GraphNode>()
    val edges = ArrayList<GraphEdge>()
    val labels = ArrayList<MapLabel>()
    var y = 0f
    for ((topic, gs) in sections) {
        labels += MapLabel(0f, y, topic.label, topic.colorArgb)
        y += LABEL_HEIGHT
        val ordered = gs.sortedBy { it.startedAt }
        val spots = shelfPack(ordered.map { it.w to it.h }, pageWidth, GROUP_GAP)
        var bottom = y
        ordered.forEachIndexed { k, g ->
            val b = g.model.bounds()
            g.model.shift(spots[k].first - b[0], y + spots[k].second - b[1])
            nodes += g.model.nodes
            edges += g.model.edges
            bottom = maxOf(bottom, y + spots[k].second + g.h)
        }
        y = bottom + SECTION_GAP
    }

    // Chain the copies of each shared article, oldest hole to newest.
    nodes.groupBy { it.articleId }.values.filter { it.size > 1 }.forEach { copies ->
        copies.zipWithNext { a, b -> edges += GraphEdge(a.id, b.id, bridge = true) }
    }
    val model = GraphModel(nodes, edges, labels)
    // Center on the origin like a single hole, so the camera's fit math is shared.
    val b = model.bounds()
    model.shift(-(b[0] + b[2]) / 2f, -(b[1] + b[3]) / 2f)
    return model
}
