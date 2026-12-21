package com.rabbithole.app.feature.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rabbithole.app.data.Recommendation
import com.rabbithole.app.ui.common.ArticleThumb

/** What can be done with a suggestion besides opening it. */
class PickActions(
    val onOpen: (Recommendation) -> Unit,
    val onMore: (Recommendation) -> Unit,
    val onLess: (Recommendation) -> Unit,
    val onToggleSave: (Recommendation) -> Unit,
)

/** A suggestion with the reason it was picked, and one-tap answers underneath. [tag] says why it is here. */
@Composable
fun PickRow(pick: Recommendation, tag: String?, liked: Boolean, saved: Boolean, actions: PickActions) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { actions.onOpen(pick) }
                .padding(start = 16.dp, end = 16.dp, top = 12.dp),
        ) {
            ArticleThumb(
                title = pick.displayTitle,
                url = pick.thumbnailUrl,
                modifier = Modifier.size(84.dp).clip(RoundedCornerShape(16.dp)),
                monogramSize = 30.sp,
            )
            Column(Modifier.padding(start = 14.dp)) {
                if (tag != null) {
                    Text(
                        tag,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text(
                    pick.displayTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    pick.reason.ifBlank { pick.description.orEmpty() },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        Row(Modifier.padding(start = 104.dp)) {
            val on = MaterialTheme.colorScheme.primary
            val off = MaterialTheme.colorScheme.onSurfaceVariant
            IconButton(onClick = { actions.onMore(pick) }) {
                Icon(
                    Icons.Rounded.ThumbUp, tint = if (liked) on else off, modifier = Modifier.size(20.dp),
                    contentDescription = if (liked) "Asked for more like ${pick.displayTitle}" else "More like ${pick.displayTitle}",
                )
            }
            IconButton(onClick = { actions.onLess(pick) }) {
                Icon(
                    Icons.Rounded.ThumbDown, tint = off, modifier = Modifier.size(20.dp),
                    contentDescription = "Not for me: ${pick.displayTitle}",
                )
            }
            IconButton(onClick = { actions.onToggleSave(pick) }) {
                Icon(
                    if (saved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                    tint = if (saved) on else off, modifier = Modifier.size(22.dp),
                    contentDescription = if (saved) "Take ${pick.displayTitle} off the reading list" else "Save ${pick.displayTitle} for later",
                )
            }
        }
    }
}
