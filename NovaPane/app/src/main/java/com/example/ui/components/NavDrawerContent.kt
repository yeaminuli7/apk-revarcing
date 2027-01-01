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
import com.example.data.DocumentStorageEntry
import com.example.data.StorageStats
import com.example.ui.theme.LocalNovaColors
import java.io.File

@Composable
fun NavDrawerContent(
    recycleBinPath: String,
    storageStats: List<StorageStats>,
    documentStorages: List<DocumentStorageEntry>,
    storageAccessGranted: Boolean,
    quickFolders: List<File> = emptyList(),
    privilegedEnabled: Boolean = false,
    androidDataPath: String? = null,
    darkTheme: Boolean,
    onNavigatePlace: (String) -> Unit,
    onOpenDocumentStorage: (DocumentStorageEntry) -> Unit,
    onAddLocalStorage: () -> Unit,
    onRemoveDocumentStorage: (String) -> Unit,
    onRequestStorageAccess: () -> Unit,
    onRefreshStorage: () -> Unit,
    onOpenScreen: (AppScreen) -> Unit,
    onToggleTheme: () -> Unit,
    onCloseDrawer: () -> Unit
) {
    val nova = LocalNovaColors.current
    var localExpanded by remember { mutableStateOf(true) }
    var toolsExpanded by remember { mutableStateOf(true) }
    var drawerMenuExpanded by remember { mutableStateOf(false) }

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
                Box {
                    IconButton(onClick = { drawerMenuExpanded = true }) {
                        Icon(
                            Icons.Rounded.MoreVert,
                            contentDescription = "Drawer options",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    DropdownMenu(
                        expanded = drawerMenuExpanded,
                        onDismissRequest = { drawerMenuExpanded = false },
                        containerColor = nova.menuSurface
                    ) {
                        DropdownMenuItem(
                            text = { Text("Add SAF storage (user grant)") },
                            leadingIcon = { Icon(Icons.Rounded.Add, null) },
                            onClick = {
                                drawerMenuExpanded = false
                                onAddLocalStorage()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Refresh storage list") },
                            leadingIcon = { Icon(Icons.Rounded.Refresh, null) },
                            onClick = {
                                drawerMenuExpanded = false
                                onRefreshStorage()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Settings") },
                            leadingIcon = { Icon(Icons.Rounded.Settings, null) },
                            onClick = {
                                drawerMenuExpanded = false
                                onCloseDrawer()
                                onOpenScreen(AppScreen.Settings)
                            }
                        )
                    }
                }
            }

            HorizontalDivider(color = nova.divider, thickness = 0.75.dp)

            CollapsibleHeader("Local", localExpanded) { localExpanded = !localExpanded }
            AnimatedVisibility(visible = localExpanded) {
                Column(modifier = Modifier.padding(bottom = 6.dp)) {
                    if (!storageAccessGranted) {
                        DrawerSimpleRow(Icons.Rounded.Lock, "Allow device storage access", nova.warning) {
                            onRequestStorageAccess()
                            onCloseDrawer()
                        }
                    }
                    storageStats.forEach { storage ->
                        val progress = if (storage.totalBytes > 0) {
                            (storage.usedBytes.toFloat() / storage.totalBytes).coerceIn(0f, 1f)
                        } else null
                        StoragePlaceRow(
                            icon = when (storage.kind) {
                                com.example.data.StorageKind.INTERNAL -> Icons.Rounded.PhoneAndroid
                                com.example.data.StorageKind.SD_CARD -> Icons.Rounded.SdStorage
                                com.example.data.StorageKind.USB -> Icons.Rounded.SdStorage
                                com.example.data.StorageKind.APP_PRIVATE -> Icons.Rounded.Folder
                                com.example.data.StorageKind.SYSTEM_ROOT -> Icons.Rounded.Dns
                            },
                            title = storage.label,
                            subtitle = storage.path,
                            freeText = if (storage.totalBytes > 0) {
                                "${formatFileSize(storage.freeBytes)} free"
                            } else "Tap to browse",
                            progress = progress,
                            onClick = {
                                onNavigatePlace(storage.path)
                                onCloseDrawer()
                            }
                        )
                    }
                    documentStorages.forEach { storage ->
                        DocumentStorageRow(
                            storage = storage,
                            onOpen = { onOpenDocumentStorage(storage) },
                            onRemove = { onRemoveDocumentStorage(storage.uri) }
                        )
                    }
                    // Quick public folders: shortcuts into the internal volume,
                    // not separate storage devices with their own capacity.
                    if (quickFolders.isNotEmpty()) {
                        Text(
                            "Quick folders",
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
                            color = nova.mutedText,
                            fontSize = 11.sp
                        )
                        quickFolders.forEach { folder ->
                            DrawerSimpleRow(Icons.Rounded.FolderOpen, folder.name, MaterialTheme.colorScheme.onSurfaceVariant) {
                                onNavigatePlace(folder.absolutePath)
                                onCloseDrawer()
                            }
                        }
                    }
                    if (privilegedEnabled) {
                        DrawerSimpleRow(Icons.Rounded.Dns, "Root directory /", MaterialTheme.colorScheme.onSurfaceVariant) {
                            onNavigatePlace("/")
                            onCloseDrawer()
                        }
                        if (androidDataPath != null) {
                            DrawerSimpleRow(Icons.Rounded.Lock, "Android/data", nova.warning) {
                                onNavigatePlace(androidDataPath)
                                onCloseDrawer()
                            }
                        }
                    }
                    DrawerSimpleRow(Icons.Rounded.Add, "Add SAF storage folder", MaterialTheme.colorScheme.onSurfaceVariant) {
                        onAddLocalStorage()
                    }
                    if (storageStats.isEmpty() && documentStorages.isEmpty() && quickFolders.isEmpty()) {
                        Text(
                            "No storage locations",
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                            color = nova.mutedText,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            HorizontalDivider(color = nova.divider, thickness = 0.75.dp)

            CollapsibleHeader("Tools", toolsExpanded) { toolsExpanded = !toolsExpanded }
            AnimatedVisibility(visible = toolsExpanded) {
                Column(modifier = Modifier.padding(bottom = 12.dp)) {
                    DrawerSimpleRow(Icons.Rounded.DeleteOutline, "Recycle Bin", MaterialTheme.colorScheme.onSurfaceVariant) {
                        onNavigatePlace(recycleBinPath)
                        onCloseDrawer()
                    }
                    DrawerSimpleRow(Icons.Rounded.Layers, "Installed Apps", MaterialTheme.colorScheme.onSurfaceVariant) {
                        onCloseDrawer()
                        onOpenScreen(AppScreen.AppManager)
                    }
                    DrawerSimpleRow(Icons.Rounded.Science, "APK Function Lab", MaterialTheme.colorScheme.onSurfaceVariant) {
                        onCloseDrawer()
                        onOpenScreen(AppScreen.ApkLab())
                    }
                    DrawerSimpleRow(Icons.Rounded.BuildCircle, "Function Center", MaterialTheme.colorScheme.onSurfaceVariant) {
                        onCloseDrawer()
                        onOpenScreen(AppScreen.ToolsHub)
                    }
                    DrawerSimpleRow(Icons.Rounded.Difference, "Folder Compare", MaterialTheme.colorScheme.onSurfaceVariant) {
                        onCloseDrawer()
                        onOpenScreen(AppScreen.FolderCompare)
                    }
                    DrawerSimpleRow(Icons.Rounded.MenuBook, "Smali Reference", MaterialTheme.colorScheme.onSurfaceVariant) {
                        onCloseDrawer()
                        onOpenScreen(AppScreen.SmaliRef)
                    }
                    DrawerSimpleRow(Icons.Rounded.History, "Operation Log", MaterialTheme.colorScheme.onSurfaceVariant) {
                        onCloseDrawer()
                        onOpenScreen(AppScreen.TaskLog)
                    }
                    DrawerSimpleRow(Icons.Rounded.Memory, "Device Info", MaterialTheme.colorScheme.onSurfaceVariant) {
                        onCloseDrawer()
                        onOpenScreen(AppScreen.DeviceInfo)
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
    freeText: String,
    progress: Float?,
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
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                fontSize = 11.sp,
                color = nova.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (progress != null) {
                Spacer(Modifier.height(5.dp))
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = nova.divider
                )
            }
            Text(
                text = freeText,
                fontSize = 10.sp,
                color = nova.mutedText,
                modifier = Modifier.padding(top = 3.dp)
            )
        }
    }
}

@Composable
private fun DocumentStorageRow(
    storage: DocumentStorageEntry,
    onOpen: () -> Unit,
    onRemove: () -> Unit
) {
    val nova = LocalNovaColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(36.dp).clip(CircleShape).background(nova.inactiveFolderTileBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.SdStorage, null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(storage.label, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.5.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                storage.uri,
                fontSize = 10.sp,
                color = nova.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                if (storage.targetPackage != null) "Target app provider · ${storage.targetPackage}"
                else "User-granted SAF · not verified target-app access",
                fontSize = 10.sp,
                color = nova.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = onRemove) {
            Icon(Icons.Rounded.Close, contentDescription = "Remove ${storage.label}", tint = nova.mutedText, modifier = Modifier.size(18.dp))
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
            modifier = Modifier.size(36.dp).clip(CircleShape).background(nova.inactiveFolderTileBg),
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
