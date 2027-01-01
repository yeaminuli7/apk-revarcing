package com.example.ui.tools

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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.*
import com.example.ui.components.formatFileSize
import com.example.ui.components.formatTimestamp
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalNovaColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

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
    var snapshot by remember { mutableStateOf<DeviceInfoSnapshot?>(null) }
    var frameRateFps by remember { mutableStateOf<Float?>(null) }
    var refreshKey by remember { mutableIntStateOf(0) }

    LaunchedEffect(refreshKey) {
        snapshot = null
        frameRateFps = null
        snapshot = withContext(Dispatchers.IO) { DeviceInfoCollector.collect(context) }
    }

    // Compose's frame clock gives a real UI frame-rate sample without adding
    // a permission or a background sensor service to this screen.
    LaunchedEffect(refreshKey) {
        val sampleStart = withFrameNanos { it }
        var lastFrame = sampleStart
        var frames = 0
        while (System.nanoTime() - sampleStart < 750_000_000L) {
            val now = withFrameNanos { it }
            if (now > lastFrame) {
                frames += 1
                lastFrame = now
            }
        }
        val elapsedNanos = lastFrame - sampleStart
        if (elapsedNanos > 0L) {
            frameRateFps = frames * 1_000_000_000f / elapsedNanos
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = nova.toolbarBg),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                },
                title = { Text("Device & Storage Info") },
                actions = {
                    IconButton(
                        onClick = { refreshKey += 1 },
                        modifier = Modifier.testTag("device_info_refresh")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh device info")
                    }
                }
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
            val current = snapshot
            if (current == null) {
                item {
                    Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            } else {
                item {
                    Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Text("Memory & runtime", style = MaterialTheme.typography.titleSmall, color = nova.warning)
                            InfoLine("RAM used", "${formatFileSize(current.memory.usedBytes)} (${formatPercent(current.memory.usedPercent)})")
                            InfoLine("RAM free", formatFileSize(current.memory.freeBytes))
                            InfoLine("RAM total", formatFileSize(current.memory.totalBytes))
                            InfoLine("Low-memory threshold", formatFileSize(current.memoryThresholdBytes))
                            InfoLine("Low memory now", if (current.lowMemory) "Yes" else "No")
                            InfoLine("JVM heap used", "${formatFileSize(current.heap.usedBytes)} / ${formatFileSize(current.heap.allocatedBytes)}")
                            InfoLine("JVM heap free", formatFileSize(current.heap.freeBytes))
                            InfoLine("JVM heap max", formatFileSize(current.heap.maxBytes))
                            InfoLine(
                                "Frame rate",
                                frameRateFps?.let { "${String.format(Locale.US, "%.1f", it)} fps" } ?: "Measuring…"
                            )
                        }
                    }
                }
                item {
                    Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Text("Device & CPU", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                            InfoLine("Device", "${current.manufacturer} ${current.model}")
                            InfoLine("Brand / device", "${current.brand} / ${current.device}")
                            InfoLine("Product", current.product)
                            InfoLine("Android", "${current.androidVersion} (API ${current.apiLevel}) · ${current.codename}")
                            InfoLine("Security patch", current.securityPatch)
                            InfoLine("Build", "${current.buildId} · ${current.hardware}")
                            InfoLine("CPU cores", current.cpuCores.toString())
                            InfoLine("CPU architecture", current.supportedAbis.joinToString(", "))
                            InfoLine("OS architecture", current.osArch)
                            InfoLine("Kernel", current.kernelVersion ?: "Unavailable")
                            InfoLine("Java runtime", "${current.javaRuntimeName} ${current.javaVersion}")
                            InfoLine("Java vendor", current.javaVendor)
                            InfoLine("OS", "${current.osName} ${current.osVersion}")
                        }
                    }
                }
            }
            item {
                Text("Storage volumes", style = MaterialTheme.typography.titleSmall, color = nova.warning)
            }
            if (storageStats.isEmpty()) {
                item { Text("No mounted storage volumes reported", color = nova.mutedText, fontSize = 12.sp) }
            } else {
                items(storageStats, key = { it.path }) { st ->
                    val usedPercent = if (st.totalBytes > 0L) {
                        (st.usedBytes.toDouble() / st.totalBytes * 100.0).coerceIn(0.0, 100.0).toFloat()
                    } else 0f
                    Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(st.label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                            Text(st.path, fontFamily = JetBrainsMonoFamily, fontSize = 10.sp, color = nova.mutedText)
                            LinearProgressIndicator(
                                progress = { usedPercent / 100f },
                                modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp))
                            )
                            InfoLine("Used", "${formatFileSize(st.usedBytes)} (${formatPercent(usedPercent)})")
                            InfoLine("Free", formatFileSize(st.freeBytes))
                            InfoLine("Total", formatFileSize(st.totalBytes))
                            InfoLine("Type", "${st.kind.name.replace('_', ' ')}${if (st.removable) " · removable" else ""}")
                            st.uuid?.let { InfoLine("Volume ID", it) }
                        }
                    }
                }
            }
        }
    }
}

private fun formatPercent(value: Float): String = String.format(Locale.US, "%.1f%%", value)

@Composable
private fun InfoLine(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            label,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Text(
            value,
            fontFamily = JetBrainsMonoFamily,
            fontSize = 11.sp,
            modifier = Modifier.weight(1f)
        )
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
