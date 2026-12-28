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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.ApkReverseEngine
import com.example.data.InstalledAppInfo
import com.example.ui.components.formatFileSize
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalNovaColors
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppManagerScreen(
    showBack: Boolean,
    onBack: () -> Unit,
    onExtractApk: (InstalledAppInfo) -> Unit,
    onInspectInApkLab: (String) -> Unit,
    onBrowseApkEntries: (String) -> Unit
) {
    val context = LocalContext.current
    val nova = LocalNovaColors.current
    val scope = rememberCoroutineScope()
    var apps by remember { mutableStateOf<List<InstalledAppInfo>>(emptyList()) }
    var includeSystem by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var selectedApp by remember { mutableStateOf<InstalledAppInfo?>(null) }

    fun load() {
        loading = true
        scope.launch {
            apps = ApkReverseEngine.listInstalledApps(context, includeSystem)
            loading = false
        }
    }

    LaunchedEffect(includeSystem) { load() }

    val filtered = remember(apps, query) {
        if (query.isBlank()) apps else apps.filter {
            it.label.contains(query, true) || it.packageName.contains(query, true)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = nova.toolbarBg),
                navigationIcon = {
                    if (showBack) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                },
                title = {
                    Column {
                        Text("App Extractor", style = MaterialTheme.typography.titleMedium)
                        Text("${filtered.size} package(s) visible", fontFamily = JetBrainsMonoFamily, fontSize = 9.5.sp, color = nova.apkTint)
                    }
                },
                actions = {
                    FilterChip(
                        selected = includeSystem,
                        onClick = { includeSystem = !includeSystem },
                        label = { Text("System", fontSize = 11.sp) },
                        modifier = Modifier.padding(end = 6.dp)
                    )
                    IconButton(onClick = { load() }) { Icon(Icons.Rounded.Refresh, "Refresh apps") }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(MaterialTheme.colorScheme.background)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search app name or package…") },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            if (loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(bottom = 12.dp)
                ) {
                    items(filtered, key = { it.packageName }) { app ->
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().clickable { selectedApp = app }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background((if (app.isSystemApp) nova.warning else nova.apkTint).copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Rounded.Android,
                                        null,
                                        tint = if (app.isSystemApp) nova.warning else nova.apkTint,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(app.label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (app.isSystemApp) {
                                            Surface(color = nova.warningContainer, shape = RoundedCornerShape(4.dp)) {
                                                Text("SYS", fontSize = 8.sp, fontWeight = FontWeight.Bold, color = nova.warning, modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp))
                                            }
                                        }
                                    }
                                    Text(app.packageName, fontFamily = JetBrainsMonoFamily, fontSize = 9.5.sp, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "v${app.versionName} (${app.versionCode}) · SDK ${app.minSdk}→${app.targetSdk} · ${formatFileSize(app.sizeBytes)}",
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 9.sp,
                                        color = nova.mutedText
                                    )
                                }
                                IconButton(onClick = { onExtractApk(app) }) {
                                    Icon(Icons.Rounded.Download, "Extract APK", tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    selectedApp?.let { app ->
        ModalBottomSheet(onDismissRequest = { selectedApp = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(app.label, style = MaterialTheme.typography.titleLarge)
                Text(app.packageName, fontFamily = JetBrainsMonoFamily, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                Text("v${app.versionName} · ${formatFileSize(app.sizeBytes)}", fontFamily = JetBrainsMonoFamily, fontSize = 10.sp, color = nova.mutedText)
                HorizontalDivider(Modifier.padding(vertical = 8.dp), color = nova.divider)
                AppSheetItem(Icons.Rounded.Download, "Extract APK to Active Panel", nova.apkTint) {
                    selectedApp = null; onExtractApk(app)
                }
                AppSheetItem(Icons.Rounded.Science, "Open in APK Function Lab (DEX/AXML/Sign)", nova.warning) {
                    selectedApp = null; onInspectInApkLab(app.apkPath)
                }
                AppSheetItem(Icons.Rounded.FolderOpen, "Browse APK Entries in Dual Panel", MaterialTheme.colorScheme.primary) {
                    selectedApp = null; onBrowseApkEntries(app.apkPath)
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

@Composable
private fun AppSheetItem(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(14.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}
