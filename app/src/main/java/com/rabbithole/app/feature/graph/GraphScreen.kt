package com.rabbithole.app.feature.graph

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.rabbithole.app.di.containerFactory
import com.rabbithole.app.di.rememberContainer

@Composable
fun GraphScreen(onOpenDetail: (articleId: String) -> Unit) {
    val container = rememberContainer()
    val vm: GraphViewModel = viewModel(
        factory = containerFactory(container) { GraphViewModel(it.readingRepository) },
    )
    val graph by vm.graph.collectAsStateWithLifecycle()

    if (graph.nodes.isEmpty()) {
        Box(Modifier.fillMaxSize(), Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Your graph is empty", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Read some articles and follow links to grow your map.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
        return
    }

    var scale by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    val density = LocalDensity.current
    val edgeColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTransformGestures { _, panChange, zoom, _ ->
                    scale = (scale * zoom).coerceIn(0.25f, 3f)
                    pan += panChange
                }
            },
    ) {
        val cx = with(density) { maxWidth.toPx() } / 2f
        val cy = with(density) { maxHeight.toPx() } / 2f
        fun sx(x: Float) = cx + x * scale + pan.x
        fun sy(y: Float) = cy + y * scale + pan.y

        val nodeById = remember(graph) { graph.nodes.associateBy { it.id } }

        Canvas(Modifier.fillMaxSize()) {
            graph.edges.forEach { e ->
                val a = nodeById[e.fromId] ?: return@forEach
                val b = nodeById[e.toId] ?: return@forEach
                drawLine(
                    color = edgeColor,
                    start = Offset(sx(a.x), sy(a.y)),
                    end = Offset(sx(b.x), sy(b.y)),
                    strokeWidth = 2f * scale,
                )
            }
        }

        graph.nodes.forEach { node ->
            val radiusPx = node.radius * scale
            val diameterDp = with(density) { (radiusPx * 2).toDp() }
            val leftDp = with(density) { (sx(node.x) - radiusPx).toDp() }
            val topDp = with(density) { (sy(node.y) - radiusPx).toDp() }
            // Label scales with the node so it always fits inside, regardless of zoom.
            val labelSize = with(density) { (radiusPx * 0.26f).toSp() }

            Box(
                Modifier
                    .offset(x = leftDp, y = topDp)
                    .size(diameterDp)
                    .clip(CircleShape)
                    .background(Color.Black)
                    .border(2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f), CircleShape)
                    .clickable { onOpenDetail(node.id) },
                contentAlignment = Alignment.Center,
            ) {
                node.thumbnailUrl?.let {
                    AsyncImage(
                        model = it,
                        contentDescription = node.title,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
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
        }
    }
}
