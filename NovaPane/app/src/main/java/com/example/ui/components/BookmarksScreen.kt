package com.example.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.BookmarkEntry
import com.example.ui.theme.LocalNovaColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookmarksScreen(
    bookmarks: List<BookmarkEntry>,
    onBack: () -> Unit,
    onOpenBookmark: (BookmarkEntry) -> Unit,
    onRemoveBookmark: (String) -> Unit
) {
    val nova = LocalNovaColors.current
    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = nova.toolbarBg),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                title = { Text("Bookmarks") }
            )
        }
    ) { innerPadding ->
        if (bookmarks.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(innerPadding).padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.Bookmark, null, modifier = Modifier.size(42.dp), tint = nova.mutedText)
                    Spacer(Modifier.height(12.dp))
                    Text("No bookmarks yet", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Use More options → Add bookmark in a folder.",
                        modifier = Modifier.padding(top = 6.dp),
                        color = nova.mutedText,
                        fontSize = 12.sp
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(innerPadding).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    Text(
                        "Open a saved location or remove it. Bookmarks are not repeated in Local.",
                        color = nova.mutedText,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(4.dp)
                    )
                }
                items(bookmarks, key = { it.id }) { bookmark ->
                    Surface(
                        modifier = Modifier.fillMaxWidth().clickable { onOpenBookmark(bookmark) },
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.FolderOpen, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(bookmark.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    bookmark.path,
                                    fontSize = 10.sp,
                                    color = nova.mutedText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = { onRemoveBookmark(bookmark.id) }) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = "Remove ${bookmark.label}",
                                    tint = nova.mutedText
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
