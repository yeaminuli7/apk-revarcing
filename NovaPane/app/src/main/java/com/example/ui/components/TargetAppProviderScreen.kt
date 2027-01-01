package com.example.ui.components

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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.ApkReverseEngine
import com.example.data.DocumentStorageEntry
import com.example.data.InstalledAppInfo
import com.example.ui.theme.LocalNovaColors
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TargetAppProviderScreen(
    documentStorages: List<DocumentStorageEntry>,
    onBack: () -> Unit,
    onOpenStorage: (DocumentStorageEntry) -> Unit,
    onOpenApp: (String) -> Unit,
    onChooseProvider: (String, String) -> Unit
) {
    val context = LocalContext.current
    val nova = LocalNovaColors.current
    val scope = rememberCoroutineScope()
    var apps by remember { mutableStateOf<List<InstalledAppInfo>>(emptyList()) }
    var providerAuthorities by remember { mutableStateOf<Map<String, List<String>>>(emptyMap()) }
    var loading by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    var includeSystem by remember { mutableStateOf(true) }

    fun load() {
        loading = true
        scope.launch {
            val loadedApps = ApkReverseEngine.listInstalledApps(context, includeSystem = includeSystem)
            apps = loadedApps
            val discovered = coroutineScope {
                loadedApps.map { app ->
                    async {
                        app.packageName to ApkReverseEngine.listProviderAuthorities(context, app.packageName)
                    }
                }.awaitAll().toMap()
            }
            providerAuthorities = discovered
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
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                title = { Text("Target app provider") },
                actions = {
                    IconButton(onClick = { load() }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh apps")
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
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text(
                            "DocumentsProvider required",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            "Select a target app that already exports a DocumentsProvider, such as an MT-compatible injected provider. " +
                                "NovaPane does not modify the target APK or bypass Android permissions. Some providers require the target app process to be running.",
                            fontSize = 12.sp,
                            color = nova.mutedText
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Switch(checked = includeSystem, onCheckedChange = { includeSystem = it })
                            Spacer(Modifier.width(8.dp))
                            Text("Include system apps", fontSize = 12.sp)
                        }
                    }
                }
            }
            if (documentStorages.isNotEmpty()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Saved provider roots", style = MaterialTheme.typography.titleSmall)
                            documentStorages.forEach { storage ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onOpenStorage(storage) }
                                        .padding(vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(storage.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            storage.targetPackage ?: "User-granted SAF root",
                                            fontSize = 10.sp,
                                            color = nova.mutedText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text("Open", color = MaterialTheme.colorScheme.primary, fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
            }
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Search apps or package") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (loading) {
                item {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            } else if (filtered.isEmpty()) {
                item {
                    Text(
                        "No visible apps match. Check package visibility or open an app to enable its provider.",
                        color = nova.mutedText,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            } else {
                items(filtered, key = { it.packageName }) { app ->
                    val authorities = providerAuthorities[app.packageName].orEmpty()
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().clickable {
                            onChooseProvider(app.packageName, app.label)
                        }
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(app.label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                app.packageName,
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                if (authorities.isEmpty()) {
                                    "No exported provider detected; open the app, then try Android’s picker"
                                } else {
                                    "Provider: ${authorities.joinToString()}"
                                },
                                fontSize = 10.sp,
                                color = if (authorities.isEmpty()) nova.warning else nova.mutedText,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = { onOpenApp(app.packageName) }) {
                                    Text("Open app", fontSize = 11.sp)
                                }
                                TextButton(
                                    onClick = { onChooseProvider(app.packageName, app.label) }
                                ) {
                                    Text("Choose provider", fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
