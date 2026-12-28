package com.example.ui.tools

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.DevToolsEngine
import com.example.data.ToolboxTab
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalNovaColors
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolboxScreen(
    initialTab: ToolboxTab,
    prefillFilePath: String?,
    onBack: () -> Unit,
    onSaveJsonToPanel: (String, String) -> Unit,
    onOpenHttpTester: () -> Unit,
    onMessage: (String) -> Unit
) {
    val nova = LocalNovaColors.current
    var tab by remember { mutableStateOf(initialTab) }
    val context = LocalContext.current

    fun copyToClipboard(label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        onMessage("Copied $label")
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
                        Text("Developer Tool Center", style = MaterialTheme.typography.titleMedium)
                        Text("Codecs • Hash • JSON • Regex • Color", fontFamily = JetBrainsMonoFamily, fontSize = 9.5.sp, color = nova.warning)
                    }
                },
                actions = {
                    IconButton(onClick = onOpenHttpTester) {
                        Icon(Icons.Rounded.Http, "Open HTTP Tester", tint = MaterialTheme.colorScheme.primary)
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(MaterialTheme.colorScheme.background)
        ) {
            PrimaryScrollableTabRow(
                selectedTabIndex = tab.ordinal,
                edgePadding = 8.dp
            ) {
                ToolboxTab.entries.forEach { t ->
                    val label = when (t) {
                        ToolboxTab.ENCODING -> "Encoding & Hash"
                        ToolboxTab.HASH_FILE -> "File Verify"
                        ToolboxTab.JSON -> "JSON Studio"
                        ToolboxTab.REGEX -> "Regex Lab"
                        ToolboxTab.COLOR -> "Color Picker"
                    }
                    Tab(selected = tab == t, onClick = { tab = t }, text = { Text(label) })
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp)
                    .windowInsetsPadding(WindowInsets.navigationBars),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (tab) {
                    ToolboxTab.ENCODING -> EncodingHashTool(::copyToClipboard)
                    ToolboxTab.HASH_FILE -> FileHashVerifierTool(prefillFilePath, ::copyToClipboard)
                    ToolboxTab.JSON -> JsonStudioTool(onSaveJsonToPanel, ::copyToClipboard, onMessage)
                    ToolboxTab.REGEX -> RegexLabTool()
                    ToolboxTab.COLOR -> ColorConverterTool(::copyToClipboard)
                }
            }
        }
    }
}

@Composable
private fun EncodingHashTool(onCopy: (String, String) -> Unit) {
    val nova = LocalNovaColors.current
    var input by remember { mutableStateOf("NovaPane Dual Panel") }
    var output by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val algorithms = remember(input) {
        val bytes = input.toByteArray(Charsets.UTF_8)
        listOf(
            "MD5" to DevToolsEngine.computeHash(bytes, "MD5"),
            "SHA-1" to DevToolsEngine.computeHash(bytes, "SHA-1"),
            "SHA-256" to DevToolsEngine.computeHash(bytes, "SHA-256"),
            "CRC32" to DevToolsEngine.computeHash(bytes, "CRC32")
        )
    }

    fun applyTransform(block: () -> String) {
        runCatching(block)
            .onSuccess { output = it; errorMsg = null }
            .onFailure { errorMsg = it.message ?: "Conversion error" }
    }

    OutlinedTextField(
        value = input,
        onValueChange = { input = it },
        label = { Text("Input text") },
        minLines = 3,
        textStyle = LocalTextStyle.current.copy(fontFamily = JetBrainsMonoFamily, fontSize = 12.sp),
        modifier = Modifier.fillMaxWidth()
    )

    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        FilledTonalButton({ applyTransform { DevToolsEngine.encodeBase64(input) } }) { Text("B64 Enc") }
        OutlinedButton({ applyTransform { DevToolsEngine.decodeBase64(input) } }) { Text("B64 Dec") }
        FilledTonalButton({ applyTransform { DevToolsEngine.textToHex(input) } }) { Text("To Hex") }
        OutlinedButton({ applyTransform { DevToolsEngine.hexToText(input) } }) { Text("Hex→Txt") }
        FilledTonalButton({ applyTransform { DevToolsEngine.encodeUrl(input) } }) { Text("URL Enc") }
        OutlinedButton({ applyTransform { DevToolsEngine.decodeUrl(input) } }) { Text("URL Dec") }
        FilledTonalButton({ applyTransform { DevToolsEngine.textToUnicodeEscape(input) } }) { Text("\\uXXXX") }
        OutlinedButton({ applyTransform { DevToolsEngine.unicodeEscapeToText(input) } }) { Text("UnEsc") }
        FilledTonalButton({ applyTransform { DevToolsEngine.textToBinary(input) } }) { Text("Binary") }
        OutlinedButton({ applyTransform { DevToolsEngine.rot13(input) } }) { Text("ROT13") }
    }

    errorMsg?.let { Text(it, color = nova.danger, fontSize = 12.sp) }

    if (output.isNotEmpty()) {
        Surface(color = nova.codeBg, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Result", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    TextButton(onClick = { onCopy("Result", output) }) { Text("Copy") }
                }
                Text(output, fontFamily = JetBrainsMonoFamily, fontSize = 11.5.sp)
            }
        }
    }

    Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Live Cryptographic Digests", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            algorithms.forEach { (name, digest) ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(name, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = nova.warning)
                        Text(digest, fontFamily = JetBrainsMonoFamily, fontSize = 10.sp)
                    }
                    IconButton(onClick = { onCopy(name, digest) }) {
                        Icon(Icons.Rounded.ContentCopy, "Copy $name", Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun FileHashVerifierTool(prefillPath: String?, onCopy: (String, String) -> Unit) {
    val nova = LocalNovaColors.current
    val scope = rememberCoroutineScope()
    var path by remember { mutableStateOf(prefillPath ?: "") }
    var expectedHash by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<Map<String, String>?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var computing by remember { mutableStateOf(false) }

    LaunchedEffect(prefillPath) {
        if (!prefillPath.isNullOrBlank()) {
            computing = true
            DevToolsEngine.computeFileHashes(prefillPath)
                .onSuccess { results = it; errorMsg = null }
                .onFailure { errorMsg = it.message }
            computing = false
        }
    }

    OutlinedTextField(
        value = path,
        onValueChange = { path = it },
        label = { Text("Absolute file path") },
        singleLine = true,
        textStyle = LocalTextStyle.current.copy(fontFamily = JetBrainsMonoFamily, fontSize = 11.sp),
        modifier = Modifier.fillMaxWidth()
    )
    OutlinedTextField(
        value = expectedHash,
        onValueChange = { expectedHash = it },
        label = { Text("Expected checksum (optional)") },
        singleLine = true,
        textStyle = LocalTextStyle.current.copy(fontFamily = JetBrainsMonoFamily, fontSize = 11.sp),
        modifier = Modifier.fillMaxWidth()
    )
    Button(
        onClick = {
            if (path.isBlank()) return@Button
            computing = true
            scope.launch {
                DevToolsEngine.computeFileHashes(path.trim())
                    .onSuccess { results = it; errorMsg = null }
                    .onFailure { errorMsg = it.message }
                computing = false
            }
        },
        enabled = !computing && path.isNotBlank(),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(if (computing) "Hashing..." else "Compute File Checksums")
    }

    errorMsg?.let { Text(it, color = nova.danger, fontSize = 12.sp) }

    results?.let { map ->
        val expectedClean = expectedHash.trim().lowercase()
        val matchedAlgo = if (expectedClean.isNotEmpty()) {
            map.entries.find { it.value.lowercase() == expectedClean }?.key
        } else null

        if (expectedClean.isNotEmpty()) {
            Surface(
                color = if (matchedAlgo != null) nova.successContainer else nova.dangerContainer,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (matchedAlgo != null) "MATCH VERIFIED ($matchedAlgo)" else "CHECKSUM MISMATCH",
                    fontWeight = FontWeight.Bold,
                    color = if (matchedAlgo != null) nova.success else nova.danger,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(File(path).name, style = MaterialTheme.typography.titleSmall)
                map.forEach { (algo, digest) ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(algo, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            Text(digest, fontFamily = JetBrainsMonoFamily, fontSize = 10.sp)
                        }
                        IconButton(onClick = { onCopy(algo, digest) }) {
                            Icon(Icons.Rounded.ContentCopy, "Copy $algo", Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun JsonStudioTool(
    onSaveToPanel: (String, String) -> Unit,
    onCopy: (String, String) -> Unit,
    onMessage: (String) -> Unit
) {
    val nova = LocalNovaColors.current
    var jsonText by remember {
        mutableStateOf("{\"name\":\"NovaPane\",\"features\":[\"dual-panel\",\"hex\",\"sqlite\",\"http\"],\"powerUser\":true}")
    }
    var status by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    OutlinedTextField(
        value = jsonText,
        onValueChange = { jsonText = it },
        label = { Text("JSON Input / Output") },
        minLines = 10,
        textStyle = LocalTextStyle.current.copy(fontFamily = JetBrainsMonoFamily, fontSize = 11.5.sp),
        modifier = Modifier.fillMaxWidth()
    )

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = {
            DevToolsEngine.formatJson(jsonText, 2)
                .onSuccess { jsonText = it; status = true to "Valid JSON formatted (2-space)" }
                .onFailure { status = false to (it.message ?: "Invalid JSON") }
        }) { Text("Pretty") }
        FilledTonalButton(onClick = {
            DevToolsEngine.minifyJson(jsonText)
                .onSuccess { jsonText = it; status = true to "Minified (${it.length} chars)" }
                .onFailure { status = false to (it.message ?: "Invalid JSON") }
        }) { Text("Minify") }
        OutlinedButton(onClick = { onCopy("JSON", jsonText) }) { Text("Copy") }
        OutlinedButton(onClick = {
            val fileName = "formatted_${System.currentTimeMillis() % 10000}.json"
            onSaveToPanel(fileName, jsonText)
            onMessage("Saved $fileName")
        }) { Text("Save") }
    }

    status?.let { (ok, msg) ->
        Surface(
            color = if (ok) nova.successContainer else nova.dangerContainer,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(msg, color = if (ok) nova.success else nova.danger, fontSize = 12.sp, modifier = Modifier.padding(10.dp))
        }
    }
}

@Composable
private fun RegexLabTool() {
    val nova = LocalNovaColors.current
    var pattern by remember { mutableStateOf("\\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Z|a-z]{2,}\\b") }
    var sample by remember { mutableStateOf("Contact dev@novapane.io or support@example.org for builds.") }
    var ignoreCase by remember { mutableStateOf(true) }

    val matchResult = remember(pattern, sample, ignoreCase) {
        runCatching {
            val opts = if (ignoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet()
            Regex(pattern, opts).findAll(sample).map { it.value to it.range }.toList()
        }
    }

    OutlinedTextField(
        value = pattern,
        onValueChange = { pattern = it },
        label = { Text("Regex pattern") },
        textStyle = LocalTextStyle.current.copy(fontFamily = JetBrainsMonoFamily, fontSize = 12.sp),
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        FilterChip(ignoreCase, { ignoreCase = !ignoreCase }, label = { Text("Ignore Case (i)") })
    }
    OutlinedTextField(
        value = sample,
        onValueChange = { sample = it },
        label = { Text("Test text") },
        minLines = 4,
        textStyle = LocalTextStyle.current.copy(fontFamily = JetBrainsMonoFamily, fontSize = 12.sp),
        modifier = Modifier.fillMaxWidth()
    )

    matchResult.onSuccess { matches ->
        Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${matches.size} match(es)", style = MaterialTheme.typography.titleSmall, color = nova.success)
                matches.forEachIndexed { idx, (value, range) ->
                    Text(
                        text = "#${idx + 1} [${range.first}..${range.last}]  $value",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }.onFailure {
        Text("Invalid regex: ${it.message}", color = nova.danger, fontSize = 12.sp)
    }
}

@Composable
private fun ColorConverterTool(onCopy: (String, String) -> Unit) {
    var r by remember { mutableFloatStateOf(34f) }
    var g by remember { mutableFloatStateOf(211f) }
    var b by remember { mutableFloatStateOf(238f) }
    var a by remember { mutableFloatStateOf(255f) }

    val color = Color(r.toInt(), g.toInt(), b.toInt(), a.toInt())
    val argbHex = String.format("#%08X", color.toArgb())
    val rgbHex = String.format("#%02X%02X%02X", r.toInt(), g.toInt(), b.toInt())
    val composeLiteral = "Color(0x${String.format("%08X", color.toArgb())})"

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(92.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(color),
        contentAlignment = Alignment.Center
    ) {
        Surface(color = Color.Black.copy(alpha = 0.45f), shape = RoundedCornerShape(8.dp)) {
            Text(
                rgbHex,
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
            )
        }
    }

    ColorSliderRow("A", a, Color.Gray) { a = it }
    ColorSliderRow("R", r, Color(0xFFEF4444)) { r = it }
    ColorSliderRow("G", g, Color(0xFF10B981)) { g = it }
    ColorSliderRow("B", b, Color(0xFF3B82F6)) { b = it }

    listOf("HEX" to rgbHex, "ARGB" to argbHex, "Compose" to composeLiteral, "RGB" to "rgb(${r.toInt()}, ${g.toInt()}, ${b.toInt()})").forEach { (k, v) ->
        Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(k, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.width(68.dp))
                Text(v, fontFamily = JetBrainsMonoFamily, fontSize = 11.sp, modifier = Modifier.weight(1f))
                IconButton(onClick = { onCopy(k, v) }) { Icon(Icons.Rounded.ContentCopy, "Copy $k", Modifier.size(18.dp)) }
            }
        }
    }
}

@Composable
private fun ColorSliderRow(label: String, value: Float, tint: Color, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold, modifier = Modifier.width(22.dp))
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = 0f..255f,
            colors = SliderDefaults.colors(thumbColor = tint, activeTrackColor = tint),
            modifier = Modifier.weight(1f)
        )
        Text(value.toInt().toString().padStart(3), fontFamily = JetBrainsMonoFamily, fontSize = 11.sp, modifier = Modifier.width(34.dp))
    }
}
