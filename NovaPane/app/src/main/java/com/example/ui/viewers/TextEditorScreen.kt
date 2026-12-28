package com.example.ui.viewers

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.DevToolsEngine
import com.example.data.WorkspaceRepository
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalNovaColors
import kotlinx.coroutines.launch
import java.nio.charset.Charset

private val SYMBOL_KEYS = listOf("{", "}", "[", "]", "(", ")", "<", ">", "\"", "'", "=", ":", ";", "/", "\\", "_", "$", "@", "#", "->", "&&", "||", "    ")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextEditorScreen(
    filePath: String,
    archiveFilePath: String?,
    archiveEntryPath: String?,
    displayName: String,
    repository: WorkspaceRepository,
    onBack: () -> Unit,
    onOpenHex: () -> Unit,
    onMessage: (String) -> Unit
) {
    val nova = LocalNovaColors.current
    val scope = rememberCoroutineScope()
    val isReadOnly = archiveFilePath != null
    val ext = remember(displayName) { displayName.substringAfterLast('.', "").lowercase() }

    var loading by remember { mutableStateOf(true) }
    var textValue by remember { mutableStateOf(TextFieldValue("")) }
    var originalText by remember { mutableStateOf("") }
    var undoStack by remember { mutableStateOf<List<String>>(emptyList()) }
    var redoStack by remember { mutableStateOf<List<String>>(emptyList()) }
    var wordWrap by remember { mutableStateOf(true) }
    var showFindBar by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var replaceQuery by remember { mutableStateOf("") }
    var charsetName by remember { mutableStateOf("UTF-8") }
    var showEncodingMenu by remember { mutableStateOf(false) }
    var editMode by remember { mutableStateOf(!isReadOnly) }

    val dirty = textValue.text != originalText && !isReadOnly

    fun reload(csName: String) {
        loading = true
        scope.launch {
            val cs = runCatching { Charset.forName(csName) }.getOrDefault(Charsets.UTF_8)
            repository.readTextFile(filePath, archiveFilePath, archiveEntryPath, cs)
                .onSuccess { content ->
                    originalText = content
                    textValue = TextFieldValue(content)
                    undoStack = emptyList()
                    redoStack = emptyList()
                }
                .onFailure { onMessage(it.message ?: "Failed to read file") }
            loading = false
        }
    }

    LaunchedEffect(filePath, archiveFilePath, archiveEntryPath) { reload(charsetName) }

    fun pushEdit(newVal: TextFieldValue) {
        if (newVal.text != textValue.text) {
            undoStack = (undoStack + textValue.text).takeLast(25)
            redoStack = emptyList()
        }
        textValue = newVal
    }

    fun insertSymbol(symbol: String) {
        val text = textValue.text
        val start = textValue.selection.start.coerceIn(0, text.length)
        val end = textValue.selection.end.coerceIn(start, text.length)
        val next = text.substring(0, start) + symbol + text.substring(end)
        pushEdit(TextFieldValue(next, TextRange(start + symbol.length)))
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = nova.toolbarBg),
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("editor_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = displayName,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (dirty) {
                                Text(" •", color = nova.warning, fontWeight = FontWeight.Bold)
                            }
                        }
                        Text(
                            text = "${textValue.text.lines().size} lines · ${textValue.text.length} chars · $charsetName" +
                                if (isReadOnly) " · ZIP" else "",
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 9.5.sp,
                            color = nova.mutedText
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showFindBar = !showFindBar }) {
                        Icon(Icons.Rounded.FindReplace, contentDescription = "Find and replace")
                    }
                    IconButton(onClick = onOpenHex) {
                        Icon(Icons.Rounded.Memory, contentDescription = "Open in Hex Viewer")
                    }
                    if (!isReadOnly) {
                        IconButton(
                            onClick = {
                                scope.launch {
                                    val cs = runCatching { Charset.forName(charsetName) }.getOrDefault(Charsets.UTF_8)
                                    repository.writeTextFile(filePath, textValue.text, cs)
                                        .onSuccess {
                                            originalText = textValue.text
                                            onMessage("Saved $displayName")
                                        }
                                        .onFailure { onMessage(it.message ?: "Save failed") }
                                }
                            },
                            modifier = Modifier.testTag("editor_save_button")
                        ) {
                            Icon(
                                Icons.Rounded.Save,
                                contentDescription = "Save file",
                                tint = if (dirty) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            )
        },
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(nova.toolbarBg)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .imePadding()
            ) {
                HorizontalDivider(color = nova.divider, thickness = 0.75.dp)
                // Utility Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (!isReadOnly) {
                        IconButton(
                            onClick = {
                                if (undoStack.isNotEmpty()) {
                                    val prev = undoStack.last()
                                    redoStack = redoStack + textValue.text
                                    undoStack = undoStack.dropLast(1)
                                    textValue = TextFieldValue(prev, TextRange(prev.length))
                                }
                            },
                            enabled = undoStack.isNotEmpty()
                        ) { Icon(Icons.AutoMirrored.Rounded.Undo, "Undo", Modifier.size(18.dp)) }

                        IconButton(
                            onClick = {
                                if (redoStack.isNotEmpty()) {
                                    val next = redoStack.last()
                                    undoStack = undoStack + textValue.text
                                    redoStack = redoStack.dropLast(1)
                                    textValue = TextFieldValue(next, TextRange(next.length))
                                }
                            },
                            enabled = redoStack.isNotEmpty()
                        ) { Icon(Icons.AutoMirrored.Rounded.Redo, "Redo", Modifier.size(18.dp)) }
                    }

                    FilterChip(
                        selected = !editMode,
                        onClick = { editMode = !editMode },
                        label = { Text(if (editMode) "Edit" else "Highlight", fontSize = 11.sp) }
                    )
                    FilterChip(
                        selected = wordWrap,
                        onClick = { wordWrap = !wordWrap },
                        label = { Text("Wrap", fontSize = 11.sp) }
                    )
                    if (ext == "json" && !isReadOnly) {
                        AssistChip(
                            onClick = {
                                DevToolsEngine.formatJson(textValue.text, 2)
                                    .onSuccess { pushEdit(TextFieldValue(it)) }
                                    .onFailure { onMessage(it.message ?: "Invalid JSON") }
                            },
                            label = { Text("Format JSON", fontSize = 11.sp) }
                        )
                    }
                    Box {
                        AssistChip(
                            onClick = { showEncodingMenu = true },
                            label = { Text(charsetName, fontSize = 11.sp, fontFamily = JetBrainsMonoFamily) }
                        )
                        DropdownMenu(expanded = showEncodingMenu, onDismissRequest = { showEncodingMenu = false }) {
                            listOf("UTF-8", "ISO-8859-1", "US-ASCII", "UTF-16").forEach { enc ->
                                DropdownMenuItem(
                                    text = { Text(enc) },
                                    onClick = {
                                        charsetName = enc
                                        showEncodingMenu = false
                                        reload(enc)
                                    }
                                )
                            }
                        }
                    }
                }

                // NP Manager Signature Symbol Helper Bar
                if (editMode && !isReadOnly) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        SYMBOL_KEYS.forEach { sym ->
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { insertSymbol(sym) }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (sym == "    ") "TAB" else sym,
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(nova.codeBg)
        ) {
            if (showFindBar) {
                Surface(color = nova.toolbarBg, tonalElevation = 2.dp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedTextField(
                            value = findQuery,
                            onValueChange = { findQuery = it },
                            placeholder = { Text("Find", fontSize = 12.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        if (!isReadOnly) {
                            OutlinedTextField(
                                value = replaceQuery,
                                onValueChange = { replaceQuery = it },
                                placeholder = { Text("Replace", fontSize = 12.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = {
                                    if (findQuery.isNotEmpty()) {
                                        val count = textValue.text.split(findQuery).size - 1
                                        pushEdit(TextFieldValue(textValue.text.replace(findQuery, replaceQuery)))
                                        onMessage("Replaced $count occurrence(s)")
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp)
                            ) { Text("All", fontSize = 12.sp) }
                        } else {
                            val count = if (findQuery.isEmpty()) 0 else textValue.text.split(findQuery, ignoreCase = true).size - 1
                            Text("$count hits", fontFamily = JetBrainsMonoFamily, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                HorizontalDivider(color = nova.divider)
            }

            if (loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                val lines = remember(textValue.text) { textValue.text.lines() }
                val highlighted = remember(textValue.text, ext, nova.isDark) {
                    DevToolsEngine.highlightCode(textValue.text, ext, nova)
                }
                val vScroll = rememberScrollState()
                val hScroll = rememberScrollState()

                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(vScroll)
                        .padding(vertical = 8.dp)
                ) {
                    // Line number gutter
                    Column(
                        modifier = Modifier
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.5f))
                            .padding(horizontal = 8.dp),
                        horizontalAlignment = Alignment.End
                    ) {
                        val lineCount = lines.size.coerceAtLeast(1)
                        for (i in 1..lineCount) {
                            Text(
                                text = i.toString(),
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 12.sp,
                                lineHeight = 19.sp,
                                color = nova.mutedText
                            )
                        }
                    }

                    Spacer(Modifier.width(8.dp))

                    val contentModifier = Modifier
                        .weight(1f)
                        .padding(end = 10.dp)
                        .let { if (!wordWrap) it.horizontalScroll(hScroll) else it }

                    if (editMode && !isReadOnly) {
                        BasicTextField(
                            value = textValue,
                            onValueChange = { pushEdit(it) },
                            textStyle = TextStyle(
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 12.sp,
                                lineHeight = 19.sp,
                                color = MaterialTheme.colorScheme.onBackground
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = contentModifier
                        )
                    } else {
                        Text(
                            text = highlighted,
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 12.sp,
                            lineHeight = 19.sp,
                            modifier = contentModifier
                        )
                    }
                }
            }
        }
    }
}
