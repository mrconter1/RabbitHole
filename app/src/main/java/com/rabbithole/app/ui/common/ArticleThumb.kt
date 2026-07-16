package com.rabbithole.app.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import coil.compose.SubcomposeAsyncImageContent

/** Wikipedia thumbnails rendered from SVGs are usually line art / icons / diagrams
 *  drawn for a light page; on black they can vanish entirely. */
fun isSvgDerived(url: String): Boolean = url.contains(".svg", ignoreCase = true)

/**
 * Wikipedia thumb URLs embed their rendered width ("/330px-"). Rewrite to a larger
 * rendition when the stored one is smaller than [targetPx], for crisp large surfaces
 * like graph nodes and hero cards. Non-thumb URLs pass through untouched.
 */
fun upscaleWikiThumb(url: String, targetPx: Int): String =
    Regex("/(\\d+)px-").replace(url) { m ->
        val current = m.groupValues[1].toIntOrNull() ?: return@replace m.value
        if (current < targetPx) "/${targetPx}px-" else m.value
    }

/**
 * Article thumbnail with graceful fallbacks:
 * - photos sit on black (fills letterboxing, matches dark theme)
 * - SVG-derived icons/diagrams sit on warm paper and are fitted, not cropped
 * - no image, or a failed load, shows the article's initial as a serif monogram
 */
@Composable
fun ArticleThumb(
    title: String,
    url: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    monogramSize: TextUnit = 34.sp,
) {
    if (url == null) {
        Monogram(title, monogramSize, modifier)
        return
    }
    val svg = isSvgDerived(url)
    SubcomposeAsyncImage(
        model = url,
        contentDescription = null,
        modifier = if (svg) {
            modifier.background(Color(0xFFECE7E1))
        } else {
            modifier.background(Color.Black)
        },
        contentScale = if (svg) ContentScale.Fit else contentScale,
        loading = { Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant)) },
        error = { Monogram(title, monogramSize, Modifier.fillMaxSize()) },
        success = {
            SubcomposeAsyncImageContent(
                modifier = if (svg) Modifier.fillMaxSize().padding(10.dp) else Modifier.fillMaxSize(),
            )
        },
    )
}

@Composable
private fun Monogram(title: String, size: TextUnit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.background(
            Brush.linearGradient(
                listOf(
                    MaterialTheme.colorScheme.primaryContainer,
                    MaterialTheme.colorScheme.surfaceVariant,
                )
            )
        ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            title.firstOrNull()?.uppercase() ?: "?",
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.Bold,
            fontSize = size,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}
