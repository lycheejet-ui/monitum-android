package com.monitum.app.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.WorkOutline
import androidx.compose.ui.graphics.vector.ImageVector

object MonitumIcons {
    val availableIcons: List<Pair<String, ImageVector>> = listOf(
        "folder" to Icons.Outlined.Folder,
        "inbox" to Icons.Outlined.Inbox,
        "gavel" to Icons.Outlined.Gavel,
        "briefcase" to Icons.Outlined.WorkOutline,
        "balance" to Icons.Outlined.AccountBalance,
        "description" to Icons.Outlined.Description,
        "bookmark" to Icons.Outlined.BookmarkBorder,
        "schedule" to Icons.Outlined.Schedule,
        "flag" to Icons.Outlined.Flag
    )

    fun fromKey(key: String): ImageVector =
        availableIcons.firstOrNull { it.first == key }?.second ?: Icons.Outlined.Folder
}
