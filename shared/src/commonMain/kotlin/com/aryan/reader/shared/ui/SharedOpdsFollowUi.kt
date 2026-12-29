package com.aryan.reader.shared.ui

import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Heart in the feed's top bar: follow this series / stop following it. */
@Composable
fun SharedOpdsFollowButton(followed: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        if (followed) {
            Icon(
                Icons.Default.Favorite,
                contentDescription = readerString("opds_unfollow", "Stop following"),
                tint = MaterialTheme.colorScheme.primary,
            )
        } else {
            Icon(
                Icons.Outlined.FavoriteBorder,
                contentDescription = readerString("opds_follow", "Follow series"),
            )
        }
    }
}

/** Entry on the catalog list that opens the page with all followed series. */
@Composable
fun SharedOpdsFollowedCard(summary: String, onClick: () -> Unit) {
    SharedPressCard(onClick = onClick) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 16.dp),
        ) {
            SharedSiteTile("followed", Icons.Default.Favorite)
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(readerString("opds_followed_title", "Followed series"), style = MaterialTheme.typography.titleMedium)
                Text(summary, style = MaterialTheme.typography.bodySmall)
            }
            Icon(Icons.Default.ChevronRight, contentDescription = null)
        }
    }
}
