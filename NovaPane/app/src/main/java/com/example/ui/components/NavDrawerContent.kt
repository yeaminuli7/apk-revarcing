package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.AppScreen
import com.example.data.BookmarkEntry
import com.example.data.StorageStats
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalNovaColors
import java.io.File

@Composable
fun NavDrawerContent(
    rootPath: String,
    extPath: String?,
    recycleBinPath: String,
    bookmarks: List<BookmarkEntry>,
    storageStats: List<StorageStats>,
    storageAccessGranted: Boolean,
    darkTheme: Boolean,
    onNavigatePlace: (String) -> Unit,
    onRequestStorageAccess: () -> Unit,
    onRemoveBookmark: (String) -> Unit,
    onOpenScreen: (AppScreen) -> Unit,
    onToggleTheme: () -> Unit,
    onCloseDrawer: () -> Unit
) {
    val nova = LocalNovaColors.current
    var localExpanded by remember { mutableStateOf(true) }
    var toolsExpanded by remember { mutableStateOf(true) }
    var bookmarksExpanded by remember { mutableStateOf(true) }

    ModalDrawerSheet(
        modifier = Modifier.width(308.dp),
        drawerContainerColor = nova.menuSurface,
        drawerShape = RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.navigationBars)
        ) {
            // Reference-matched Drawer Header: Icon + Title + Theme Toggle + Settings
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(nova.toolbarBg)
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.ViewColumn,
                        contentDescription = "NovaPane",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "NovaPane",
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "dual-panel manager",
                        style = MaterialTheme.typography.bodySmall,
                        color = nova.mutedText
                    )
                }
                IconButton(onClick = onToggleTheme, modifier = Modifier.testTag("drawer_theme_toggle")) {
                    Icon(
                        if (darkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                        contentDescription = "Toggle theme",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
                IconButton(onClick = { onCloseDrawer(); onOpenScreen(AppScreen.Settings) }) {
                    Icon(
                        Icons.Rounded.MoreVert,
                        contentDescription = "Settings",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            HorizontalDivider(color = nova.divider, thickness = 0.75.dp)

            // --- Collapsible Section: Local ---
            CollapsibleHeader("Local", localExpanded) { localExpanded = !localExpanded }
            AnimatedVisibility(visible = localExpanded) {
                Column(modifier = Modifier.padding(bottom = 6.dp)) {
                    if (!storageAccessGranted) {
                        DrawerSimpleRow(Icons.Rounded.Lock, "Allow device storage access", nova.warning) {
                            onRequestStorageAccess()
                            onCloseDrawer()
                        }
                    }
                    storageStats.forEachIndexed { idx, st ->
                        val ratio = if (st.totalBytes > 0) (st.usedBytes.toFloat() / st.totalBytes).coerceIn(0f, 1f) else 0f
                        val pct = (ratio * 100).toInt()
                        StoragePlaceRow(
                            icon = if (idx == 0) Icons.Rounded.PhoneAndroid else Icons.Rounded.SdStorage,
                            title = st.label,
                            subtitle = "${formatFileSize(st.usedBytes)} used, ${formatFileSize(st.freeBytes)} available · ${st.path}",
                            progress = ratio,
                            percentText = "$pct%",
                            onClick = {
                                onNavigatePlace(st.path)
                                onCloseDrawer()
                            }
                        )
                    }
                    DrawerSimpleRow(Icons.Rounded.Folder, "Projects", nova.folderTint) {
                        onNavigatePlace(File(rootPath, "Projects").absolutePath)
                        onCloseDrawer()
                    }
                    DrawerSimpleRow(Icons.Rounded.Folder, "Workspace Download", nova.folderTint) {
                        onNavigatePlace(File(rootPath, "Download").absolutePath)
                        onCloseDrawer()
                    }
                    DrawerSimpleRow(Icons.Rounded.FolderZip, "Archives", nova.archiveTint) {
                        onNavigatePlace(File(rootPath, "Archives").absolutePath)
                        onCloseDrawer()
                    }
                }
            }

            HorizontalDivider(color = nova.divider, thickness = 0.75.dp)

            // --- Collapsible Section: Tools (ZERO servers, NO VIP, clean power tools!) ---
            CollapsibleHeader("Tools", toolsExpanded) { toolsExpanded = !toolsExpanded }
            AnimatedVisibility(visible = toolsExpanded) {
                Column(modifier = Modifier.padding(bottom = 6.dp)) {
                    DrawerSimpleRow(Icons.Rounded.DeleteOutline, "Recycle Bin", MaterialTheme.colorScheme.onSurfaceVariant) {
                        onNavigatePlace(recycleBinPath); onCloseDrawer()
                    }
                    DrawerSimpleRow(Icons.Rounded.Layers, "Installed Apps", MaterialTheme.colorScheme.onSurfaceVariant) {
                        onCloseDrawer(); onOpenScreen(AppScreen.AppManager)
                    }
                    DrawerSimpleRow(Icons.Rounded.Science, "APK Function Lab", MaterialTheme.colorScheme.onSurfaceVariant) {
                        onCloseDrawer(); onOpenScreen(AppScreen.ApkLab())
                    }
                    DrawerSimpleRow(Icons.Rounded.BuildCircle, "Function Center", MaterialTheme.colorScheme.onSurfaceVariant) {
                        onCloseDrawer(); onOpenScreen(AppScreen.ToolsHub)
                    }
                    DrawerSimpleRow(Icons.Rounded.Difference, "Folder Compare", MaterialTheme.colorScheme.onSurfaceVariant) {
                        onCloseDrawer(); onOpenScreen(AppScreen.FolderCompare)
                    }
                    DrawerSimpleRow(Icons.Rounded.MenuBook, "Smali Reference", MaterialTheme.colorScheme.onSurfaceVariant) {
                        onCloseDrawer(); onOpenScreen(AppScreen.SmaliRef)
                    }
                    DrawerSimpleRow(Icons.Rounded.History, "Operation Log", MaterialTheme.colorScheme.onSurfaceVariant) {
                        onCloseDrawer(); onOpenScreen(AppScreen.TaskLog)
                    }
                    DrawerSimpleRow(Icons.Rounded.Memory, "Device Info", MaterialTheme.colorScheme.onSurfaceVariant) {
                        onCloseDrawer(); onOpenScreen(AppScreen.DeviceInfo)
                    }
                }
            }

            if (bookmarks.isNotEmpty()) {
                HorizontalDivider(color = nova.divider, thickness = 0.75.dp)
                CollapsibleHeader("Bookmarks", bookmarksExpanded) { bookmarksExpanded = !bookmarksExpanded }
                AnimatedVisibility(visible = bookmarksExpanded) {
                    Column(modifier = Modifier.padding(bottom = 12.dp)) {
                        bookmarks.forEach { bm ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clickable {
                                        onNavigatePlace(bm.path)
                                        onCloseDrawer()
                                    }
                                    .padding(start = 18.dp, end = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(nova.folderTileBg),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.Bookmark, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(17.dp))
                                }
                                Spacer(Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(bm.label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        File(bm.path).name.ifEmpty { bm.path },
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 9.5.sp,
                                        color = nova.mutedText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(onClick = { onRemoveBookmark(bm.id) }) {
                                    Icon(Icons.Rounded.Close, "Remove bookmark", tint = nova.mutedText, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CollapsibleHeader(title: String, expanded: Boolean, onToggle: () -> Unit) {
    val nova = LocalNovaColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onToggle)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
            color = nova.mutedText
        )
        Icon(
            if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
            contentDescription = if (expanded) "Collapse $title" else "Expand $title",
            tint = nova.mutedText
        )
    }
}

@Composable
private fun StoragePlaceRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    progress: Float,
    percentText: String,
    onClick: () -> Unit
) {
    val nova = LocalNovaColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(nova.inactiveFolderTileBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.5.sp),
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(5.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .weight(1f)
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = nova.divider
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = percentText,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(Modifier.height(3.dp))
            Text(
                text = subtitle,
                fontSize = 11.sp,
                color = nova.mutedText
            )
        }
    }
}

@Composable
private fun DrawerSimpleRow(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    val nova = LocalNovaColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(nova.inactiveFolderTileBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.width(14.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
