package com.fullscreen.tube.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fullscreen.tube.browser.BookmarkItem
import com.fullscreen.tube.browser.extractRegistrableDomain
import com.fullscreen.tube.ui.theme.LocalBravePalette

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BraveBookmarksSheet(
    bookmarks: List<BookmarkItem>,
    onOpenInCurrentTab: (String) -> Unit,
    onOpenInNewTab: (String) -> Unit,
    onOpenInPrivateTab: (String) -> Unit,
    onTogglePinTopSite: (String) -> Unit,
    onEditBookmark: (id: String, title: String, url: String) -> Unit,
    onDeleteBookmark: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalBravePalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }
    var editingItem by remember { mutableStateOf<BookmarkItem?>(null) }

    val filtered = remember(bookmarks, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) bookmarks
        else bookmarks.filter {
            it.title.lowercase().contains(q) || it.url.lowercase().contains(q)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.sheetSurface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Bookmarks (${bookmarks.size})",
                color = palette.textPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search bookmarks", color = palette.textSecondary, fontSize = 13.sp) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )

            if (filtered.isEmpty()) {
                Text(
                    text = if (query.isBlank()) "No bookmarks saved yet." else "No matching bookmarks.",
                    color = palette.textSecondary,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filtered, key = { it.id }) { item ->
                        var menuOpen by remember { mutableStateOf(false) }
                        val domain = extractRegistrableDomain(item.url) ?: item.url
                        Surface(
                            color = palette.cardSurface,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    onOpenInCurrentTab(item.url)
                                    onDismiss()
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(palette.toolbarSurface),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (item.isPinnedTopSite) "★" else item.title.take(1).uppercase(),
                                        color = palette.accentPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title,
                                        color = palette.textPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = domain,
                                        color = palette.textSecondary,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Box {
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .clip(CircleShape)
                                            .clickable { menuOpen = true },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "⋮",
                                            color = palette.textSecondary,
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = menuOpen,
                                        onDismissRequest = { menuOpen = false },
                                        modifier = Modifier.background(palette.sheetSurface)
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("Open in New Tab", color = palette.textPrimary) },
                                            onClick = {
                                                menuOpen = false
                                                onOpenInNewTab(item.url)
                                                onDismiss()
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Open in Private Tab", color = palette.textPrimary) },
                                            onClick = {
                                                menuOpen = false
                                                onOpenInPrivateTab(item.url)
                                                onDismiss()
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    if (item.isPinnedTopSite) "Unpin from New Tab" else "Pin to New Tab Page",
                                                    color = palette.textPrimary
                                                )
                                            },
                                            onClick = {
                                                menuOpen = false
                                                onTogglePinTopSite(item.id)
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Edit", color = palette.textPrimary) },
                                            onClick = {
                                                menuOpen = false
                                                editingItem = item
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Delete", color = palette.braveOrange) },
                                            onClick = {
                                                menuOpen = false
                                                onDeleteBookmark(item.id)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    editingItem?.let { item ->
        var draftTitle by remember(item.id) { mutableStateOf(item.title) }
        var draftUrl by remember(item.id) { mutableStateOf(item.url) }
        AlertDialog(
            onDismissRequest = { editingItem = null },
            containerColor = palette.sheetSurface,
            title = { Text("Edit Bookmark", color = palette.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = draftTitle,
                        onValueChange = { draftTitle = it },
                        label = { Text("Title") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = draftUrl,
                        onValueChange = { draftUrl = it },
                        label = { Text("URL") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (draftUrl.isNotBlank()) {
                            onEditBookmark(item.id, draftTitle, draftUrl)
                        }
                        editingItem = null
                    }
                ) {
                    Text("Save", color = palette.accentPrimary, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { editingItem = null }) {
                    Text("Cancel", color = palette.textSecondary)
                }
            }
        )
    }
}
