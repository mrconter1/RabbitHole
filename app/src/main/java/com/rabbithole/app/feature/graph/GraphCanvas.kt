package com.rabbithole.app.feature.graph

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import androidx.compose.foundation.clickable
import androidx.compose.runtime.saveable.rememberSaveable
import coil.compose.AsyncImage
import coil.compose.SubcomposeAsyncImage
import com.rabbithole.app.ui.common.isSvgDerived
import com.rabbithole.app.ui.common.upscaleWikiThumb
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.pow

/** Far zoom-out limit; low enough that any hole fits on screen. */
private const val MIN_SCALE = 0.05f

/**
 * Pan/zoomable drawing of one rabbit hole (see [layoutHole]). Tap a node to open the
 * article, long-press for its reading stats. Nodes that also appear in other holes
 * carry a "+N" badge.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GraphCanvas(
    graph: GraphModel,
    onOpenArticle: (lang: String, title: String) -> Unit,
    onOpenDetail: (articleId: String) -> Unit,
    modifier: Modifier = Modifier,
    /**
     * Map mode: when set, nodes are painted straight onto the canvas (no per-node
     * composables or images, so hundreds of nodes pan smoothly) and a tap on a node
     * calls this instead of opening the article.
     */
    onMapNodeTap: ((GraphNode) -> Unit)? = null,
) {
    if (graph.nodes.isEmpty()) return
    val mapMode = onMapNodeTap != null
    val currentGraph by rememberUpdatedState(graph)
    val currentMapTap by rememberUpdatedState(onMapNodeTap)
    val textMeasurer = rememberTextMeasurer()

    // Map mode: lead images decoded once, small, into plain bitmaps that the canvas
    // paints inside each circle. No image composable per node, so panning stays smooth.
    val thumbs = remember { mutableStateMapOf<String, ImageBitmap>() }
    val context = LocalContext.current
    LaunchedEffect(mapMode, graph) {
        if (!mapMode) return@LaunchedEffect
        val loader = context.imageLoader
        graph.nodes.mapNotNull { it.thumbnailUrl }.distinct().filter { it !in thumbs }.forEach { url ->
            val result = loader.execute(
                ImageRequest.Builder(context).data(url).size(160).allowHardware(false).build()
            )
            (result as? SuccessResult)?.drawable?.toBitmap()?.asImageBitmap()?.let { thumbs[url] = it }
        }
    }
    val bridgeColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.7f)
    val labelColor = MaterialTheme.colorScheme.onSurface

    var scale by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    val scope = rememberCoroutineScope()
    val flingJob = remember { mutableStateOf<Job?>(null) }
    var lastTapMs by remember { mutableLongStateOf(0L) }
    var lastTapPos by remember { mutableStateOf(Offset.Zero) }
    val animJob = remember { mutableStateOf<Job?>(null) }
    val density = LocalDensity.current
    val edgeColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
    val edgeArrowColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)
    val gridMinorColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    val gridMajorColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                // Zoom anchored at [centroid] so content under the fingers stays put.
                // Zoom-in is unbounded by design; only far zoom-out is clamped.
                fun zoomAnchored(centroid: Offset, factor: Float) {
                    val newScale = (scale * factor).coerceAtLeast(MIN_SCALE)
                    val z = newScale / scale
                    val center = Offset(size.width / 2f, size.height / 2f)
                    pan = (centroid - center) * (1f - z) + pan * z
                    scale = newScale
                }

                // Smoothly animate a stepped zoom (double tap / two-finger tap), keeping
                // [anchor] fixed on screen throughout - Maps-style, never instant.
                fun animateZoomStep(anchor: Offset, factor: Float) {
                    animJob.value?.cancel()
                    animJob.value = scope.launch {
                        val startScale = scale
                        val startPan = pan
                        val center = Offset(size.width / 2f, size.height / 2f)
                        animate(0f, 1f, animationSpec = tween(300, easing = FastOutSlowInEasing)) { t, _ ->
                            val f = factor.toDouble().pow(t.toDouble()).toFloat()
                            val newScale = (startScale * f).coerceAtLeast(MIN_SCALE)
                            val z = newScale / startScale
                            pan = (anchor - center) * (1f - z) + startPan * z
                            scale = newScale
                        }
                    }
                }

                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    flingJob.value?.cancel()
                    animJob.value?.cancel()
                    val slop = viewConfiguration.touchSlop

                    // Google Maps quick-zoom: a second tap inside the double-tap window
                    // enters one-finger zoom mode once the finger moves past touch slop.
                    // Drag down = zoom in, drag up = zoom out, anchored at the tap point.
                    val isSecondTap = down.uptimeMillis - lastTapMs < 300L &&
                        (down.position - lastTapPos).getDistance() < slop * 6
                    if (isSecondTap) {
                        lastTapMs = 0L
                        var zoomMode = false
                        val startY = down.position.y
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            if (!zoomMode && abs(change.position.y - startY) > slop) zoomMode = true
                            if (zoomMode) {
                                val dy = change.position.y - change.previousPosition.y
                                // ~2 zoom levels per screen-height of drag (Maps-like pace).
                                zoomAnchored(down.position, 2f.pow(dy * 2f / size.height))
                                change.consume()
                            }
                        }
                        // Released without dragging: plain double tap = animated 2x zoom-in.
                        if (!zoomMode) animateZoomStep(down.position, 2f)
                        return@awaitEachGesture
                    }

                    // Regular pan/pinch with velocity tracking for momentum. Velocity is
                    // only sampled while exactly one pointer is down - mixing in pinch
                    // centroids produced erratic flings on finger release.
                    //
                    // IMPORTANT: nothing is consumed until the gesture passes touch slop
                    // (or goes multi-touch). Consuming the 1-2px jitter of an ordinary tap
                    // cancels the nodes' own clickable, which broke tap-to-open-article.
                    val tracker = VelocityTracker()
                    tracker.addPosition(down.uptimeMillis, down.position)
                    var engaged = false      // passed slop or multi-touch: we own the gesture
                    var multiTouch = false
                    var moved = false
                    var totalMotion = 0f
                    var pendingPan = Offset.Zero
                    var lastEventMs = down.uptimeMillis
                    while (true) {
                        val event = awaitPointerEvent()
                        lastEventMs = event.changes.firstOrNull()?.uptimeMillis ?: lastEventMs
                        if (event.changes.none { it.pressed }) break
                        val pointers = event.changes.count { it.pressed }
                        if (pointers > 1 && !multiTouch) { multiTouch = true; engaged = true }
                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()
                        val centroid = event.calculateCentroid(useCurrent = true)
                        if (zoomChange != 1f && centroid.isSpecified) {
                            zoomAnchored(centroid, zoomChange)
                            if (zoomChange !in 0.98f..1.02f) moved = true
                        }
                        if (panChange != Offset.Zero) {
                            if (engaged) {
                                pan += panChange
                                moved = true
                            } else {
                                // Buffer sub-slop movement; apply it only if this becomes a drag.
                                pendingPan += panChange
                                totalMotion += panChange.getDistance()
                                if (totalMotion > slop) {
                                    engaged = true
                                    moved = true
                                    pan += pendingPan
                                }
                            }
                        }
                        if (pointers == 1 && centroid.isSpecified) {
                            tracker.addPosition(lastEventMs, centroid)
                        } else {
                            tracker.resetTracking()
                        }
                        if (engaged) {
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    }

                    val isTap = !engaged
                    val duration = lastEventMs - down.uptimeMillis
                    when {
                        isTap && duration < 250 -> {
                            // Remember the tap so a quick second press starts one-finger zoom.
                            lastTapMs = lastEventMs
                            lastTapPos = down.position
                            currentMapTap?.let { tap ->
                                // Hit-test in world space; generous slop so small nodes are easy to hit.
                                val wx = (down.position.x - size.width / 2f - pan.x) / scale
                                val wy = (down.position.y - size.height / 2f - pan.y) / scale
                                currentGraph.nodes
                                    .filter { hypot(it.x - wx, it.y - wy) <= it.radius + 24f / scale }
                                    .minByOrNull { hypot(it.x - wx, it.y - wy) }
                                    ?.let(tap)
                            }
                        }
                        // Two-finger tap: quick, no movement -> animated zoom OUT one level.
                        multiTouch && !moved && duration < 300 -> {
                            animateZoomStep(Offset(size.width / 2f, size.height / 2f), 0.5f)
                        }
                        !multiTouch && !isTap -> {
                            // Momentum: decay-animate the pan from the release velocity.
                            val v = tracker.calculateVelocity()
                            val speed = hypot(v.x, v.y)
                            if (speed > 250f) {
                                // Cap so an aggressive flick doesn't launch the graph away.
                                val f = (6000f / speed).coerceAtMost(1f)
                                flingJob.value = scope.launch {
                                    val anim = Animatable(pan, Offset.VectorConverter)
                                    anim.animateDecay(
                                        initialVelocity = Offset(v.x * f, v.y * f),
                                        animationSpec = exponentialDecay(frictionMultiplier = 1.35f),
                                    ) { pan = value }
                                }
                            }
                        }
                    }
                }
            },
    ) {
        val viewportW = with(density) { maxWidth.toPx() }
        val viewportH = with(density) { maxHeight.toPx() }
        val cx = viewportW / 2f
        val cy = viewportH / 2f

        // Camera stays put as the graph grows; fitting is only automatic on first open,
        // and available on demand via the fit button below.
        fun computeFit(): Pair<Float, Offset>? {
            if (graph.nodes.isEmpty() || viewportW == 0f) return null
            val minX = graph.nodes.minOf { it.x - it.radius }
            val maxX = graph.nodes.maxOf { it.x + it.radius }
            val minY = graph.nodes.minOf { it.y - it.radius }
            val maxY = graph.nodes.maxOf { it.y + it.radius }
            val graphW = (maxX - minX).coerceAtLeast(1f)
            val graphH = (maxY - minY).coerceAtLeast(1f)
            val fit = minOf(viewportW * 0.82f / graphW, viewportH * 0.82f / graphH)
                .coerceIn(MIN_SCALE, 1.6f)
            val gCenterX = (minX + maxX) / 2f
            val gCenterY = (minY + maxY) / 2f
            return fit to Offset(-gCenterX * fit, -gCenterY * fit)
        }

        var didInitialFit by remember { mutableStateOf(false) }
        LaunchedEffect(graph.nodes.isNotEmpty(), viewportW) {
            if (!didInitialFit && graph.nodes.isNotEmpty() && viewportW > 0f) {
                didInitialFit = true
                computeFit()?.let { (s, p) -> scale = s; pan = p }
            }
        }

        fun sx(x: Float) = cx + x * scale + pan.x
        fun sy(y: Float) = cy + y * scale + pan.y

        val nodeById = remember(graph) { graph.nodes.associateBy { it.id } }

        Canvas(Modifier.fillMaxSize()) {
            // World-space grid that rescales with zoom: line spacing snaps to powers of
            // two, so lines split in/merge out as you zoom. Two tiers - every 4th line
            // is stronger - to give panning and zooming a clear sense of movement.
            val targetPx = 90f
            val worldSpacing = 2f.pow(ceil(log2(targetPx / scale)))
            val majorSpacing = worldSpacing * 4f
            val minWX = (0f - cx - pan.x) / scale
            val maxWX = (this.size.width - cx - pan.x) / scale
            val minWY = (0f - cy - pan.y) / scale
            val maxWY = (this.size.height - cy - pan.y) / scale
            var gx = floor(minWX / worldSpacing) * worldSpacing
            while (gx <= maxWX) {
                val major = (gx / majorSpacing) == floor(gx / majorSpacing)
                val px = sx(gx)
                drawLine(
                    if (major) gridMajorColor else gridMinorColor,
                    Offset(px, 0f), Offset(px, this.size.height),
                    if (major) 1.6f else 1f,
                )
                gx += worldSpacing
            }
            var gy = floor(minWY / worldSpacing) * worldSpacing
            while (gy <= maxWY) {
                val major = (gy / majorSpacing) == floor(gy / majorSpacing)
                val py = sy(gy)
                drawLine(
                    if (major) gridMajorColor else gridMinorColor,
                    Offset(0f, py), Offset(this.size.width, py),
                    if (major) 1.6f else 1f,
                )
                gy += worldSpacing
            }

            // Directional edges: drawn rim-to-rim with an arrowhead at the target,
            // showing which way the rabbit hole was followed.
            graph.edges.forEach { e ->
                val a = nodeById[e.fromId] ?: return@forEach
                val b = nodeById[e.toId] ?: return@forEach
                if (e.bridge) {
                    // Same article in two holes: a quiet dashed line, no direction.
                    drawLine(
                        bridgeColor, Offset(sx(a.x), sy(a.y)), Offset(sx(b.x), sy(b.y)),
                        strokeWidth = (2f * scale).coerceIn(1.5f, 6f),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f)),
                    )
                    return@forEach
                }
                val start = Offset(sx(a.x), sy(a.y))
                val end = Offset(sx(b.x), sy(b.y))
                val delta = end - start
                val dist = delta.getDistance()
                if (dist < 1f) return@forEach
                val dir = delta / dist
                val p0 = start + dir * (a.radius * scale)
                val p1 = end - dir * (b.radius * scale)
                // Nodes touching/overlapping: nothing meaningful to draw between rims.
                if ((p1 - p0).getDistance() < 6f) return@forEach

                val stroke = (3.5f * scale).coerceIn(2.5f, 14f)
                val arrow = (14f * scale).coerceIn(10f, 32f)
                // Stop the line where the arrowhead begins so the tip stays crisp.
                val lineEnd = p1 - dir * (arrow * 0.8f)
                drawLine(edgeColor, p0, lineEnd, strokeWidth = stroke)

                val perp = Offset(-dir.y, dir.x)
                val base = p1 - dir * arrow
                val head = Path().apply {
                    moveTo(p1.x, p1.y)
                    lineTo(base.x + perp.x * arrow * 0.45f, base.y + perp.y * arrow * 0.45f)
                    lineTo(base.x - perp.x * arrow * 0.45f, base.y - perp.y * arrow * 0.45f)
                    close()
                }
                drawPath(head, edgeArrowColor)
            }

            if (mapMode) {
                // Topic section headings, scaled with the map like everything else.
                graph.labels.forEach { label ->
                    val fontPx = 150f * scale
                    if (fontPx < 6f) return@forEach
                    val layout = textMeasurer.measure(
                        label.text,
                        style = TextStyle(
                            color = Color(label.colorArgb),
                            fontSize = fontPx.toSp(),
                            fontWeight = FontWeight.Bold,
                        ),
                    )
                    drawText(layout, topLeft = Offset(sx(label.x), sy(label.y)))
                }
                graph.nodes.forEach { node ->
                    val c = Offset(sx(node.x), sy(node.y))
                    val r = node.radius * scale
                    if (c.x < -r - 200f || c.x > size.width + r + 200f ||
                        c.y < -r - 60f || c.y > size.height + r + 60f) return@forEach
                    val topicColor = Color(node.topic.colorArgb)
                    drawCircle(topicColor.copy(alpha = 0.35f), r, c)
                    val img = node.thumbnailUrl?.let { thumbs[it] }
                    if (img != null && r > 12f) {
                        // Center-crop the picture to a square, clipped to the circle.
                        val side = minOf(img.width, img.height)
                        val circle = Path().apply { addOval(Rect(c, r)) }
                        clipPath(circle) {
                            drawImage(
                                img,
                                srcOffset = IntOffset((img.width - side) / 2, (img.height - side) / 2),
                                srcSize = IntSize(side, side),
                                dstOffset = IntOffset((c.x - r).toInt(), (c.y - r).toInt()),
                                dstSize = IntSize((2 * r).toInt(), (2 * r).toInt()),
                            )
                        }
                    }
                    drawCircle(topicColor, r, c, style = Stroke(width = (2.5f * scale).coerceIn(1.5f, 5f)))
                    if (node.otherHoles > 0) drawCircle(bridgeColor, r * 0.28f, c)
                    // Labels only once they are big enough to read.
                    if (r > 26f) {
                        val layout = textMeasurer.measure(
                            node.title,
                            style = TextStyle(color = labelColor, fontSize = (r * 0.22f).coerceIn(9.dp.toPx(), 16.dp.toPx()).toSp()),
                            overflow = TextOverflow.Ellipsis,
                            maxLines = 2,
                            constraints = Constraints(maxWidth = (r * 3.2f).toInt().coerceAtLeast(1)),
                        )
                        drawText(layout, topLeft = Offset(c.x - layout.size.width / 2f, c.y + r + 4f))
                    }
                }
            }
        }

        if (!mapMode) graph.nodes.forEach { node ->
            val radiusPx = node.radius * scale
            val diameterDp = with(density) { (radiusPx * 2).toDp() }
            val leftDp = with(density) { (sx(node.x) - radiusPx).toDp() }
            val topDp = with(density) { (sy(node.y) - radiusPx).toDp() }
            // Label scales with the node so it always fits inside, regardless of zoom.
            val labelSize = with(density) { (radiusPx * 0.26f).toSp() }
            val topicColor = Color(node.topic.colorArgb)

            Box(
                Modifier
                    .offset(x = leftDp, y = topDp)
                    .size(diameterDp)
                    .clip(CircleShape)
                    .background(Color.Black)
                    .border(2.dp, topicColor.copy(alpha = 0.85f), CircleShape)
                    .combinedClickable(
                        onClick = {
                            // Article id is "lang:title" - open the article itself.
                            val sep = node.articleId.indexOf(':')
                            if (sep > 0) {
                                onOpenArticle(node.articleId.take(sep), node.articleId.substring(sep + 1))
                            }
                        },
                        onLongClick = { onOpenDetail(node.articleId) },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (node.thumbnailUrl != null) {
                    val svg = isSvgDerived(node.thumbnailUrl)
                    // Try a hi-res rendition first; Wikimedia rejects some widths per
                    // file, so fall back to the stored (always valid) thumb on error.
                    SubcomposeAsyncImage(
                        model = upscaleWikiThumb(node.thumbnailUrl, 320),
                        contentDescription = node.title,
                        modifier = Modifier
                            .fillMaxSize()
                            .background(if (svg) Color(0xFFECE7E1) else Color.Black),
                        contentScale = if (svg) ContentScale.Fit else ContentScale.Crop,
                        error = {
                            AsyncImage(
                                model = node.thumbnailUrl,
                                contentDescription = node.title,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = if (svg) ContentScale.Fit else ContentScale.Crop,
                            )
                        },
                    )
                } else {
                    // No lead image: topic-tinted gradient disc instead of a black hole.
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(
                                Brush.radialGradient(
                                    listOf(
                                        topicColor.copy(alpha = 0.45f),
                                        MaterialTheme.colorScheme.surfaceVariant,
                                    )
                                )
                            ),
                    )
                }
                // Title centered with a semi-transparent backing for legibility over any image.
                Box(
                    Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xB3000000))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                ) {
                    Text(
                        node.title,
                        color = Color.White,
                        fontSize = labelSize,
                        lineHeight = labelSize * 1.15,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 2.dp),
                    )
                }
            }
            if (node.otherHoles > 0) {
                val badgeLeft = with(density) { (sx(node.x) + radiusPx * 0.55f).toDp() }
                val badgeTop = with(density) { (sy(node.y) - radiusPx * 1.05f).toDp() }
                Box(
                    Modifier
                        .offset(x = badgeLeft, y = badgeTop)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primary)
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                ) {
                    Text(
                        "+${node.otherHoles}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            }
        }

        // Fit button: animate the camera to frame the whole graph on demand.
        Surface(
            onClick = {
                computeFit()?.let { (targetScale, targetPan) ->
                    flingJob.value?.cancel()
                    animJob.value?.cancel()
                    animJob.value = scope.launch {
                        val s0 = scale
                        val p0 = pan
                        animate(0f, 1f, animationSpec = tween(350, easing = FastOutSlowInEasing)) { t, _ ->
                            scale = exp(ln(s0) + (ln(targetScale) - ln(s0)) * t)
                            pan = lerp(p0, targetPan, t)
                        }
                    }
                }
            },
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 12.dp),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.9f),
            shadowElevation = 4.dp,
        ) {
            Icon(
                Icons.Rounded.CenterFocusStrong,
                contentDescription = "Fit graph in view",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(10.dp).size(22.dp),
            )
        }

        // Map key: what the lines and circles mean. Tap to fold it away into a "?" chip.
        if (mapMode) {
            var showKey by rememberSaveable { mutableStateOf(true) }
            val linkColor = edgeColor
            Column(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(12.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.9f))
                    .clickable { showKey = !showKey }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                if (!showKey) {
                    Text("? Key", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                } else {
                    @Composable
                    fun KeyRow(dashed: Boolean, color: Color, text: String) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                            Canvas(Modifier.size(width = 28.dp, height = 10.dp)) {
                                drawLine(
                                    color, Offset(0f, size.height / 2), Offset(size.width, size.height / 2),
                                    strokeWidth = 3.dp.toPx(),
                                    pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(10f, 7f)) else null,
                                )
                            }
                            Text("  $text", style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                    KeyRow(dashed = false, linkColor, "A link you followed")
                    KeyRow(dashed = true, bridgeColor, "Same article, another rabbit hole")
                    Text(
                        "Bigger circle = more reading time\nTap a circle to open its rabbit hole",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }

        // Legend for the topic colors actually on screen.
        val topicsPresent = remember(graph) {
            graph.nodes.map { it.topic }.distinct().sortedBy { it.ordinal }
        }
        if (topicsPresent.size > 1) {
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 12.dp, bottom = 12.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                topicsPresent.forEach { topic ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(Color(topic.colorArgb)),
                        )
                        Text(
                            "  " + topic.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
