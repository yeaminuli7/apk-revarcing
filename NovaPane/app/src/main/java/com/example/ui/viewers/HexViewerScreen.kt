package com.example.ui.viewers

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.DevToolsEngine
import com.example.data.WorkspaceRepository
import com.example.ui.components.formatFileSize
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalNovaColors
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HexViewerScreen(
    filePath: String,
    archiveFilePath: String?,
    archiveEntryPath: String?,
    displayName: String,
    repository: WorkspaceRepository,
    onBack: () -> Unit,
    onOpenAsText: () -> Unit
) {
    val nova = LocalNovaColors.current
    val scope = rememberCoroutineScope()
    var bytes by remember { mutableStateOf<ByteArray?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }

    LaunchedEffect(filePath, archiveFilePath, archiveEntryPath) {
        scope.launch {
            bytes = repository.readBytes(filePath, archiveFilePath, archiveEntryPath, maxBytes = 65536).getOrNull() ?: ByteArray(0)
        }
    }

    val rows = remember(bytes, searchQuery) {
        val data = bytes ?: return@remember emptyList<Triple<String, String, String>>()
        val q = searchQuery.trim().uppercase()
        val list = mutableListOf<Triple<String, String, String>>()
        var offset = 0
        while (offset < data.size) {
            val end = minOf(offset + 16, data.size)
            val slice = data.copyOfRange(offset, end)
            val offStr = "%08X".format(offset)
            val hexStr = slice.joinToString(" ") { "%02X".format(it) }.padEnd(47, ' ')
            val asciiStr = slice.map { b ->
                val c = b.toInt() and 0xFF
                if (c in 32..126) c.toChar() else '.'
            }.joinToString("")
            if (q.isEmpty() || hexStr.contains(q) || asciiStr.uppercase().contains(q) || offStr.contains(q)) {
                list.add(Triple(offStr, hexStr, asciiStr))
            }
            offset += 16
        }
        list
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
                        Text(
                            "HEX • ${formatFileSize(bytes?.size?.toLong() ?: 0L)} preview",
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 9.5.sp,
                            color = nova.mutedText
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showSearch = !showSearch }) {
                        Icon(Icons.Rounded.Search, "Search hex")
                    }
                    IconButton(onClick = onOpenAsText) {
                        Icon(Icons.Rounded.Code, "Open as text")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(nova.codeBg)
        ) {
            if (showSearch) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = { Text("Search offset, hex (e.g. 50 4B), or ASCII") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(8.dp)
                )
            }
            bytes?.let { b ->
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Magic", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        Text(
                            DevToolsEngine.detectFileMagic(b),
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 10.5.sp,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }

            if (bytes == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else {
                val hScroll = rememberScrollState()
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .horizontalScroll(hScroll)
                        .padding(horizontal = 8.dp),
                    contentPadding = PaddingValues(bottom = 20.dp)
                ) {
                    item {
                        Row(modifier = Modifier.padding(vertical = 4.dp)) {
                            Text("OFFSET  ", fontFamily = JetBrainsMonoFamily, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = nova.warning)
                            Text("00 01 02 03 04 05 06 07 08 09 0A 0B 0C 0D 0E 0F  ", fontFamily = JetBrainsMonoFamily, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            Text("ASCII", fontFamily = JetBrainsMonoFamily, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = nova.apkTint)
                        }
                        HorizontalDivider(color = nova.divider)
                    }
                    items(rows) { (off, hex, ascii) ->
                        Row(modifier = Modifier.padding(vertical = 1.5.dp)) {
                            Text("$off  ", fontFamily = JetBrainsMonoFamily, fontSize = 10.5.sp, color = nova.warning)
                            Text("$hex  ", fontFamily = JetBrainsMonoFamily, fontSize = 10.5.sp, color = MaterialTheme.colorScheme.onSurface)
                            Text(ascii, fontFamily = JetBrainsMonoFamily, fontSize = 10.5.sp, color = nova.apkTint)
                        }
                    }
                }
            }
        }
    }
}
