package com.example.ui.components

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.provider.OpenableColumns
import com.example.data.DocumentFile
import com.example.data.DocumentStorageEntry
import com.example.data.DocumentStorageRepository
import com.example.data.WorkspaceRepository
import com.example.ui.theme.LocalNovaColors
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentStorageScreen(
    storage: DocumentStorageEntry,
    onBack: () -> Unit,
    onMessage: (String) -> Unit,
    onPlayMedia: (uri: String, name: String, isVideo: Boolean) -> Unit = { _, _, _ -> }
) {
    val context = LocalContext.current
    val repository = remember { DocumentStorageRepository(context) }
    val rootUri = remember(storage.uri) { Uri.parse(storage.uri) }
    val scope = rememberCoroutineScope()
    val nova = LocalNovaColors.current

    var currentUri by rememberSaveable(storage.uri) { mutableStateOf(storage.uri) }
    var history by rememberSaveable(storage.uri) { mutableStateOf<List<String>>(emptyList()) }
    var reloadToken by remember { mutableStateOf(0) }
    var files by remember { mutableStateOf<List<DocumentFile>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var createDirectory by remember { mutableStateOf<Boolean?>(null) }
    var newName by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<DocumentFile?>(null) }
    var deleteTarget by remember { mutableStateOf<DocumentFile?>(null) }
    val workspaceRepository = remember { WorkspaceRepository(context) }

    // Local -> SAF bridge: pick any file on the phone and stream it into the
    // current provider folder. (Full dual-pane SAF panels are a later phase.)
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { pickedUri ->
        if (pickedUri == null) return@rememberLauncherForActivityResult
        val pickedName = runCatching {
            context.contentResolver.query(pickedUri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
        }.getOrNull() ?: "imported_${System.currentTimeMillis()}"
        scope.launch {
            repository.copyUriToDocument(pickedUri, Uri.parse(currentUri), rootUri, pickedName)
                .onSuccess {
                    reloadToken++
                    onMessage("Imported $pickedName")
                }.onFailure { failure ->
                    onMessage(failure.message ?: "Import failed")
                }
        }
    }

    LaunchedEffect(currentUri, reloadToken, storage.uri) {
        loading = true
        error = null
        val result = repository.listChildren(rootUri, Uri.parse(currentUri))
        result.onSuccess {
            files = it
            loading = false
        }.onFailure { failure ->
            error = failure.message ?: "Unable to read this provider"
            loading = false
        }
    }

    fun goBack() {
        if (history.isNotEmpty()) history = history.dropLast(1) else onBack()
    }

    // Keep provider folder history ahead of the activity's screen Back stack.
    BackHandler(enabled = true) { goBack() }

    fun openFile(file: DocumentFile) {
        if (file.isDirectory) {
            history = history + currentUri
            currentUri = file.uri.toString()
        } else if (runCatching { context.contentResolver.getType(file.uri) }.getOrNull()?.startsWith("video/") == true) {
            onPlayMedia(file.uri.toString(), file.name ?: "Video", true)
        } else if (runCatching { context.contentResolver.getType(file.uri) }.getOrNull()?.startsWith("audio/") == true) {
            onPlayMedia(file.uri.toString(), file.name ?: "Audio", false)
        } else {
            try {
                repository.openDocument(file.uri)
            } catch (_: ActivityNotFoundException) {
                onMessage("No app can open this document")
            } catch (failure: SecurityException) {
                onMessage("Provider permission denied: ${failure.message}")
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = nova.toolbarBg),
                navigationIcon = {
                    IconButton(onClick = ::goBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Text(
                        if (currentUri == storage.uri) storage.label
                        else storage.label + "/" + (Uri.parse(currentUri).lastPathSegment ?: "folder")
                    )
                },
                actions = {
                    IconButton(onClick = { importLauncher.launch(arrayOf("*/*")) }) {
                        Icon(Icons.Rounded.FileUpload, contentDescription = "Import file from device storage")
                    }
                    IconButton(onClick = { createDirectory = true }) {
                        Icon(Icons.Rounded.CreateNewFolder, contentDescription = "New folder")
                    }
                    IconButton(onClick = { createDirectory = false }) {
                        Icon(Icons.Rounded.NoteAdd, contentDescription = "New file")
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                error != null -> Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(error ?: "Provider error", color = MaterialTheme.colorScheme.error, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    TextButton(onClick = { reloadToken++ }) { Text("Retry") }
                }
                files.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Empty folder", color = nova.mutedText)
                }
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    item {
                        Text(
                            if (storage.targetPackage != null) {
                                "Target app: ${storage.targetPackage} · ${storage.providerAuthority ?: "provider"}\n" +
                                    "Access is limited to the folder Android granted; changes depend on provider permissions"
                            } else {
                                "User-granted SAF root · not verified target-app access\n" +
                                    "Changes depend on provider permissions"
                            },
                            color = nova.mutedText,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                    items(files, key = { it.uri.toString() }) { file ->
                        Surface(
                            modifier = Modifier.fillMaxWidth().clickable { openFile(file) },
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surface
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    if (file.isDirectory) Icons.Rounded.Folder else Icons.Rounded.Description,
                                    contentDescription = null,
                                    tint = if (file.isDirectory) MaterialTheme.colorScheme.primary else nova.mutedText
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        if (file.isDirectory) "Folder" else formatFileSize(file.sizeBytes),
                                        fontSize = 10.sp,
                                        color = nova.mutedText
                                    )
                                }
                                if (!file.isDirectory) {
                                    IconButton(onClick = {
                                        scope.launch {
                                            val baseDir = workspaceRepository.deviceStorageDir
                                                ?: workspaceRepository.rootDir
                                            val downloadDir = File(baseDir, "Download").apply { mkdirs() }
                                            var target = File(downloadDir, file.name)
                                            var suffix = 1
                                            val baseName = file.name.substringBeforeLast('.', file.name)
                                            val ext = file.name.substringAfterLast('.', "")
                                                .takeIf { it.isNotBlank() && it != file.name }
                                                ?.let { ".$it" }.orEmpty()
                                            while (target.exists()) {
                                                target = File(downloadDir, "${baseName}_copy$suffix$ext")
                                                suffix++
                                            }
                                            repository.copyDocumentToFile(file.uri, target)
                                                .onSuccess { onMessage("Saved to ${target.absolutePath}") }
                                                .onFailure { failure ->
                                                    onMessage(failure.message ?: "Download failed")
                                                }
                                        }
                                    }) {
                                        Icon(
                                            Icons.Rounded.Download,
                                            contentDescription = "Save to device Download",
                                            modifier = Modifier.size(19.dp)
                                        )
                                    }
                                }
                                IconButton(onClick = { renameTarget = file }) {
                                    Icon(Icons.Rounded.Edit, contentDescription = "Rename ${file.name}", modifier = Modifier.size(19.dp))
                                }
                                IconButton(onClick = { deleteTarget = file }) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete ${file.name}", modifier = Modifier.size(19.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    createDirectory?.let { directory ->
        AlertDialog(
            onDismissRequest = {
                createDirectory = null
                newName = ""
            },
            title = { Text(if (directory) "New folder" else "New file") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("Name") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    enabled = newName.isNotBlank(),
                    onClick = {
                        val name = newName
                        createDirectory = null
                        newName = ""
                        scope.launch {
                            val result = repository.createDocument(
                                Uri.parse(currentUri), rootUri, name, directory
                            )
                            result.onSuccess {
                                reloadToken++
                                onMessage("Created $name")
                            }.onFailure { failure ->
                                onMessage(failure.message ?: "Create failed")
                            }
                        }
                    }
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = {
                    createDirectory = null
                    newName = ""
                }) { Text("Cancel") }
            }
        )
    }

    renameTarget?.let { target ->
        var name by remember(target.uri) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("New name") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    enabled = name.isNotBlank() && name != target.name,
                    onClick = {
                        val newName = name
                        renameTarget = null
                        scope.launch {
                            val result = repository.renameDocument(target.uri, newName)
                            result.onSuccess {
                                reloadToken++
                                onMessage("Renamed to $newName")
                            }.onFailure { failure -> onMessage(failure.message ?: "Rename failed") }
                        }
                    }
                ) { Text("Rename") }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancel") } }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete ${target.name}?") },
            text = { Text("This asks the provider to delete the document. This cannot be undone.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteTarget = null
                        scope.launch {
                            val result = repository.deleteDocument(target.uri)
                            result.onSuccess {
                                reloadToken++
                                onMessage("Deleted ${target.name}")
                            }.onFailure { failure -> onMessage(failure.message ?: "Delete failed") }
                        }
                    }
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } }
        )
    }
}
