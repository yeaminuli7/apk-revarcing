package com.example.ui.tools

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.*
import com.example.ui.components.formatFileSize
import com.example.ui.components.formatTimestamp
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalNovaColors
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolderCompareScreen(
    leftPath: String,
    rightPath: String,
    onBack: () -> Unit,
    onOpenDiff: (String, String) -> Unit
) {
    val nova = LocalNovaColors.current
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<FolderCompareItem>>(emptyList()) }
    var filterDiffOnly by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(leftPath, rightPath) {
        loading = true
        errorMessage = null
        scope.launch {
            DevToolsEngine.compareFolders(leftPath, rightPath)
                .onSuccess { items = it }
                .onFailure { errorMessage = it.message ?: "Folder comparison failed" }
            loading = false
        }
    }

    val visible = remember(items, filterDiffOnly) {
        if (filterDiffOnly) items.filter { it.status != CompareStatus.SAME } else items
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = nova.toolbarBg),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                },
                title = {
                    Column {
                        Text("Folder Compare (L ⇄ R)", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "${File(leftPath).name} vs ${File(rightPath).name}",
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 9.5.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                actions = {
                    FilterChip(
                        selected = filterDiffOnly,
                        onClick = { filterDiffOnly = !filterDiffOnly },
                        label = { Text("Diff Only", fontSize = 11.sp) },
                        modifier = Modifier.padding(end = 8.dp)
                    )
                }
            )
        }
    ) { innerPadding ->
        if (errorMessage != null) {
            Box(Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) {
                Text(errorMessage!!, color = nova.danger, modifier = Modifier.padding(16.dp))
            }
        } else if (loading) {
            Box(Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .background(MaterialTheme.colorScheme.background)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(visible) { item ->
                    val (badge, color) = when (item.status) {
                        CompareStatus.SAME -> "SAME" to nova.success
                        CompareStatus.MODIFIED -> "MODIFIED" to nova.warning
                        CompareStatus.ONLY_LEFT -> "ONLY L" to MaterialTheme.colorScheme.primary
                        CompareStatus.ONLY_RIGHT -> "ONLY R" to nova.archiveTint
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !item.isDirectory && item.leftEntry != null && item.rightEntry != null) {
                                onOpenDiff(item.leftEntry!!.path, item.rightEntry!!.path)
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                if (item.isDirectory) Icons.Rounded.Folder else Icons.Rounded.Description,
                                null,
                                tint = color,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(item.relativeName, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "L: ${item.leftEntry?.let { if (it.isDirectory) "DIR" else formatFileSize(it.sizeBytes) } ?: "--"}  |  " +
                                        "R: ${item.rightEntry?.let { if (it.isDirectory) "DIR" else formatFileSize(it.sizeBytes) } ?: "--"}",
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 9.5.sp,
                                    color = nova.mutedText
                                )
                            }
                            Surface(color = color.copy(alpha = 0.16f), shape = RoundedCornerShape(6.dp)) {
                                Text(badge, fontFamily = JetBrainsMonoFamily, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = color, modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskLogScreen(
    logs: List<OperationLogEntry>,
    onBack: () -> Unit,
    onClear: () -> Unit
) {
    val nova = LocalNovaColors.current
    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = nova.toolbarBg),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                },
                title = { Text("Operation Log (${logs.size})") },
                actions = {
                    IconButton(onClick = onClear) { Icon(Icons.Rounded.DeleteSweep, "Clear logs") }
                }
            )
        }
    ) { innerPadding ->
        if (logs.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) {
                Text("No operations recorded yet", color = nova.mutedText)
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(logs, key = { it.id }) { entry ->
                    Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                color = (if (entry.success) MaterialTheme.colorScheme.primary else nova.danger).copy(alpha = 0.16f),
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    entry.action,
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (entry.success) MaterialTheme.colorScheme.primary else nova.danger,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(entry.details, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "${formatTimestamp(entry.timestampMs)}" +
                                        if (entry.bytesProcessed > 0) " · ${formatFileSize(entry.bytesProcessed)}" else "",
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 9.5.sp,
                                    color = nova.mutedText
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceInfoScreen(
    storageStats: List<StorageStats>,
    onBack: () -> Unit
) {
    val nova = LocalNovaColors.current
    val context = LocalContext.current
    val memInfo = remember {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = nova.toolbarBg),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                },
                title = { Text("Device & Storage Info") }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(storageStats) { st ->
                val pct = if (st.totalBytes > 0) (st.usedBytes.toFloat() / st.totalBytes).coerceIn(0f, 1f) else 0f
                Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(st.label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        LinearProgressIndicator(
                            progress = { pct },
                            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp))
                        )
                        Text(
                            "Used: ${formatFileSize(st.usedBytes)} / ${formatFileSize(st.totalBytes)} (${formatFileSize(st.freeBytes)} free)",
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 10.5.sp,
                            color = nova.mutedText
                        )
                    }
                }
            }
            item {
                Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Hardware & Runtime", style = MaterialTheme.typography.titleSmall, color = nova.warning)
                        InfoLine("Device", "${Build.MANUFACTURER} ${Build.MODEL}")
                        InfoLine("Android", "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                        InfoLine("Supported ABIs", Build.SUPPORTED_ABIS.joinToString(", "))
                        InfoLine("System RAM", "${formatFileSize(memInfo.availMem)} free / ${formatFileSize(memInfo.totalMem)}")
                        InfoLine("JVM Heap", "${formatFileSize(Runtime.getRuntime().totalMemory())} allocated")
                        InfoLine("CPU Cores", Runtime.getRuntime().availableProcessors().toString())
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontFamily = JetBrainsMonoFamily, fontSize = 11.sp)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    darkTheme: Boolean,
    showHidden: Boolean,
    showPermissions: Boolean,
    compactDensity: Boolean,
    splitMode: SplitLayoutMode,
    privilegedMode: PrivilegedMode,
    privilegedChecking: Boolean,
    onToggleDark: () -> Unit,
    onToggleHidden: () -> Unit,
    onTogglePermissions: () -> Unit,
    onToggleCompact: () -> Unit,
    onSelectSplitMode: (SplitLayoutMode) -> Unit,
    onSelectPrivilegedMode: (PrivilegedMode) -> Unit,
    onBack: () -> Unit
) {
    val nova = LocalNovaColors.current
    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = nova.toolbarBg),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                },
                title = { Text("Settings") }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SettingToggleCard("Dark Mode (Obsidian Slate)", "High-contrast developer theme", darkTheme, onToggleDark)
            SettingToggleCard("Show Hidden Files", "Display dotfiles like .recycle_bin", showHidden, onToggleHidden)
            SettingToggleCard("Show Permissions", "Display Unix rwx badges on rows", showPermissions, onTogglePermissions)
            SettingToggleCard("Compact Density", "Show more entries per panel", compactDensity, onToggleCompact)
            Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Privileged backend (Android/data access)", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    Text(
                        if (privilegedChecking) "Verifying access…"
                        else "Off by default. Needed only for protected folders such as Android/data and Android/obb. " +
                            "Root uses su (Magisk); Shizuku uses the Shizuku app's shell identity (no root, start Shizuku via wireless debugging first).",
                        fontSize = 12.sp,
                        color = nova.mutedText
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrivilegedMode.entries.forEach { mode ->
                            FilterChip(
                                selected = privilegedMode == mode,
                                enabled = !privilegedChecking,
                                onClick = { onSelectPrivilegedMode(mode) },
                                label = {
                                    Text(
                                        when (mode) {
                                            PrivilegedMode.NONE -> "Off"
                                            PrivilegedMode.ROOT -> "Root"
                                            PrivilegedMode.SHIZUKU -> "Shizuku"
                                        }
                                    )
                                }
                            )
                        }
                    }
                    Text(
                        "Current: " + when (privilegedMode) {
                            PrivilegedMode.NONE -> "None (normal storage only)"
                            PrivilegedMode.ROOT -> "Root (su)"
                            PrivilegedMode.SHIZUKU -> "Shizuku (shell UID 2000)"
                        },
                        fontSize = 11.sp,
                        color = nova.mutedText
                    )
                }
            }

            Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Default Dual-Panel Layout", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SplitLayoutMode.entries.forEach { mode ->
                            FilterChip(
                                selected = splitMode == mode,
                                onClick = { onSelectSplitMode(mode) },
                                label = {
                                    Text(
                                        when (mode) {
                                            SplitLayoutMode.VERTICAL -> "Side-by-Side"
                                            SplitLayoutMode.HORIZONTAL -> "Stacked"
                                            SplitLayoutMode.SINGLE -> "Single"
                                        }
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingToggleCard(
    title: String,
    subtitle: String,
    checked: Boolean,
    onToggle: () -> Unit,
    enabled: Boolean = true
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onToggle)
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = checked, enabled = enabled, onCheckedChange = { onToggle() })
        }
    }
}
