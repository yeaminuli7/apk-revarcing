package com.example.ui.viewers

import androidx.compose.foundation.background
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.ArchiveInfo
import com.example.data.DevToolsEngine
import com.example.ui.components.formatFileSize
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalNovaColors
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArchiveInspectorScreen(
    filePath: String,
    displayName: String,
    onBack: () -> Unit,
    onExtractAll: (String) -> Unit,
    onBrowseEntries: (String) -> Unit
) {
    val context = LocalContext.current
    val nova = LocalNovaColors.current
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf<ArchiveInfo?>(null) }
    var hashes by remember { mutableStateOf<Map<String, String>?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var tab by remember { mutableIntStateOf(0) }

    LaunchedEffect(filePath) {
        scope.launch {
            DevToolsEngine.inspectArchive(context, filePath)
                .onSuccess { info = it }
                .onFailure { errorMsg = it.message ?: "Inspection failed" }
            hashes = DevToolsEngine.computeFileHashes(filePath).getOrNull()
        }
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
                        Text(displayName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("APK / Archive Inspector", fontFamily = JetBrainsMonoFamily, fontSize = 9.5.sp, color = nova.apkTint)
                    }
                },
                actions = {
                    IconButton(onClick = { onBrowseEntries(filePath) }) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = "Browse inside panel")
                    }
                    IconButton(onClick = { onExtractAll(filePath) }) {
                        Icon(Icons.Rounded.Unarchive, contentDescription = "Extract all", tint = nova.warning)
                    }
                }
            )
        }
    ) { innerPadding ->
        val data = info
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(MaterialTheme.colorScheme.background)
        ) {
            if (errorMsg != null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(errorMsg!!, color = nova.danger)
                }
                return@Scaffold
            }
            if (data == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                return@Scaffold
            }

            PrimaryTabRow(selectedTabIndex = tab) {
                Tab(tab == 0, { tab = 0 }, text = { Text("Overview") })
                Tab(tab == 1, { tab = 1 }, text = { Text("DEX / ABI") })
                Tab(tab == 2, { tab = 2 }, text = { Text("Entries (${data.totalEntries})") })
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when (tab) {
                    0 -> {
                        item {
                            val ratio = if (data.totalUncompressed > 0) {
                                100 - (data.totalCompressed * 100 / data.totalUncompressed).toInt()
                            } else 0
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                StatBadgeCard("Size", formatFileSize(data.fileSize), MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                                StatBadgeCard("Entries", data.totalEntries.toString(), nova.warning, Modifier.weight(1f))
                                StatBadgeCard("Ratio", "$ratio%", nova.apkTint, Modifier.weight(1f))
                            }
                        }
                        if (data.packageName != null) {
                            item {
                                InspectorCard("APK Package Metadata") {
                                    KVRow("Package", data.packageName)
                                    KVRow("Version", "${data.versionName ?: "--"} (${data.versionCode ?: "--"})")
                                    KVRow("SDK Range", "min ${data.minSdk ?: "?"} → target ${data.targetSdk ?: "?"}")
                                    KVRow("Permissions", "${data.permissions.size} declared")
                                    KVRow("Activities", "${data.activities.size} declared")
                                }
                            }
                        }
                        item {
                            InspectorCard("Structure Flags") {
                                KVRow("AndroidManifest.xml", if (data.hasManifest) "Present" else "Missing")
                                KVRow("resources.arsc", if (data.hasResourcesArsc) "Present" else "Missing")
                                KVRow("res/ files", data.resCount.toString())
                                KVRow("assets/ files", data.assetCount.toString())
                                KVRow("META-INF files", data.metaInfFiles.size.toString())
                            }
                        }
                        if (data.permissions.isNotEmpty()) {
                            item {
                                InspectorCard("Declared Permissions") {
                                    data.permissions.forEach {
                                        Text(it, fontFamily = JetBrainsMonoFamily, fontSize = 10.sp, modifier = Modifier.padding(vertical = 2.dp))
                                    }
                                }
                            }
                        }
                        hashes?.let { map ->
                            item {
                                InspectorCard("Checksums & Signatures") {
                                    map.forEach { (algo, digest) ->
                                        Column(Modifier.padding(vertical = 2.dp)) {
                                            Text(algo, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                            Text(digest, fontFamily = JetBrainsMonoFamily, fontSize = 9.5.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    1 -> {
                        item {
                            InspectorCard("DEX Bytecode (${data.dexFiles.size})") {
                                if (data.dexFiles.isEmpty()) Text("No .dex files found", color = nova.mutedText, fontSize = 12.sp)
                                else data.dexFiles.forEach {
                                    Text(it, fontFamily = JetBrainsMonoFamily, fontSize = 11.sp, color = nova.codeTint)
                                }
                            }
                        }
                        item {
                            InspectorCard("Native ABI Libraries (${data.nativeAbis.size})") {
                                if (data.nativeAbis.isEmpty()) Text("Pure DEX / No native .so libraries", color = nova.mutedText, fontSize = 12.sp)
                                else data.nativeAbis.forEach {
                                    Text(it, fontFamily = JetBrainsMonoFamily, fontSize = 11.sp, color = nova.warning)
                                }
                            }
                        }
                        item {
                            InspectorCard("META-INF Signing Files (${data.metaInfFiles.size})") {
                                if (data.metaInfFiles.isEmpty()) Text("Unsigned / No META-INF entries", color = nova.mutedText, fontSize = 12.sp)
                                else data.metaInfFiles.forEach {
                                    Text(it, fontFamily = JetBrainsMonoFamily, fontSize = 11.sp, color = nova.apkTint)
                                }
                            }
                        }
                    }

                    2 -> {
                        items(data.topEntries) { item ->
                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        if (item.isDirectory) Icons.Rounded.Folder else Icons.Rounded.InsertDriveFile,
                                        null,
                                        tint = if (item.isDirectory) nova.folderTint else nova.codeTint,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(item.name, fontFamily = JetBrainsMonoFamily, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (!item.isDirectory) {
                                            Text(
                                                "${formatFileSize(item.size)} → ${formatFileSize(item.compressedSize)} · CRC ${item.crc.toString(16).uppercase()}",
                                                fontFamily = JetBrainsMonoFamily,
                                                fontSize = 9.sp,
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
        }
    }
}

@Composable
private fun StatBadgeCard(label: String, value: String, color: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    Surface(color = color.copy(alpha = 0.14f), shape = RoundedCornerShape(10.dp), modifier = modifier) {
        Column(Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, fontFamily = JetBrainsMonoFamily, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = color)
            Text(label, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun InspectorCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(2.dp))
            content()
        }
    }
}

@Composable
private fun KVRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontFamily = JetBrainsMonoFamily, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
