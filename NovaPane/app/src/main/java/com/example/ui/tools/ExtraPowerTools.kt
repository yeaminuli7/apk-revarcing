package com.example.ui.tools

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.ApkReverseEngine
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalNovaColors
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmaliRefScreen(onBack: () -> Unit) {
    val nova = LocalNovaColors.current
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("All") }
    val categories = remember { listOf("All") + ApkReverseEngine.smaliOpcodes.map { it.category }.distinct() }

    val filtered = remember(query, category) {
        ApkReverseEngine.smaliOpcodes.filter { op ->
            (category == "All" || op.category == category) &&
                (query.isBlank() || op.opcode.contains(query, true) || op.description.contains(query, true))
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = nova.toolbarBg),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                },
                title = { Text("Smali / Dalvik Reference") }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(innerPadding).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search opcode (e.g. invoke, const, if-eqz)…") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                categories.forEach { cat ->
                    FilterChip(category == cat, { category = cat }, label = { Text(cat, fontSize = 11.sp) })
                }
            }
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(filtered) { op ->
                    Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(op.opcode, fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold, color = nova.warning)
                                Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(4.dp)) {
                                    Text(op.category, fontSize = 9.sp, color = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                }
                            }
                            Text(op.syntax, fontFamily = JetBrainsMonoFamily, fontSize = 10.5.sp, color = MaterialTheme.colorScheme.primary)
                            Text(op.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SvgVectorToolScreen(
    onBack: () -> Unit,
    onSaveXml: (String, String) -> Unit,
    onMessage: (String) -> Unit
) {
    val nova = LocalNovaColors.current
    var svgInput by remember {
        mutableStateOf(
            """<svg viewBox="0 0 24 24" xmlns="http://www.w3.org/2000/svg">
  <path fill="#22D3EE" d="M3,5L11,5L11,19L3,19Z"/>
  <path fill="#F59E0B" d="M13,5L21,5L21,19L13,19Z"/>
</svg>"""
        )
    }
    var xmlOutput by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = nova.toolbarBg),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                },
                title = { Text("SVG → VectorDrawable XML") }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = svgInput,
                onValueChange = { svgInput = it },
                label = { Text("SVG markup") },
                minLines = 6,
                textStyle = LocalTextStyle.current.copy(fontFamily = JetBrainsMonoFamily, fontSize = 11.sp),
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    ApkReverseEngine.convertSvgToVectorXml(svgInput)
                        .onSuccess { xmlOutput = it; errorMsg = null }
                        .onFailure { errorMsg = it.message }
                }) { Text("Convert to XML") }
                if (xmlOutput.isNotEmpty()) {
                    OutlinedButton(onClick = {
                        val name = "ic_converted_${System.currentTimeMillis() % 1000}.xml"
                        onSaveXml(name, xmlOutput)
                        onMessage("Saved $name to active panel")
                    }) { Text("Save XML") }
                }
            }
            errorMsg?.let { Text(it, color = nova.danger, fontSize = 12.sp) }
            if (xmlOutput.isNotEmpty()) {
                Surface(color = nova.codeBg, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(xmlOutput, fontFamily = JetBrainsMonoFamily, fontSize = 11.sp, modifier = Modifier.padding(12.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfToolScreen(
    prefillPath: String?,
    workspaceDir: String,
    activePanelDir: String,
    onBack: () -> Unit,
    onRecordLog: (String, String, Long) -> Unit,
    onMessage: (String) -> Unit
) {
    val nova = LocalNovaColors.current
    val scope = rememberCoroutineScope()
    var pdfFiles by remember { mutableStateOf<List<File>>(emptyList()) }
    var selectedPdf by remember { mutableStateOf(prefillPath?.takeIf { File(it).exists() }) }
    var pageIdx by remember { mutableIntStateOf(0) }
    var totalPages by remember { mutableIntStateOf(0) }
    var previewFile by remember { mutableStateOf<File?>(null) }
    var status by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(workspaceDir) {
        pdfFiles = File(workspaceDir).walkTopDown()
            .filter { it.isFile && it.extension.equals("pdf", true) }
            .take(30).toList()
    }

    fun render(path: String, idx: Int) {
        scope.launch {
            val out = File(activePanelDir, "${File(path).nameWithoutExtension}_p${idx + 1}.png")
            ApkReverseEngine.renderPdfPageToPng(path, idx, out)
                .onSuccess { (count, file) ->
                    totalPages = count
                    previewFile = file
                    status = "Rendered page ${idx + 1}/$count → ${file.name}"
                    onRecordLog("PDF_PNG", "Exported ${file.name}", file.length())
                    onMessage("Saved ${file.name}")
                }
                .onFailure { status = it.message }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = nova.toolbarBg),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                },
                title = { Text("PDF → Long / Page PNG") }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(innerPadding).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (selectedPdf == null) {
                Text("Select a PDF from your workspace (or import one via Files → Import).", color = nova.mutedText, style = MaterialTheme.typography.bodyMedium)
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(pdfFiles) { f ->
                        ListItem(
                            headlineContent = { Text(f.name) },
                            leadingContent = { Icon(Icons.Rounded.PictureAsPdf, null, tint = nova.danger) },
                            trailingContent = {
                                Button(onClick = { selectedPdf = f.absolutePath; render(f.absolutePath, 0) }) { Text("Open") }
                            }
                        )
                    }
                }
            } else {
                Text("PDF: ${File(selectedPdf!!).name}", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { if (pageIdx > 0) { pageIdx--; render(selectedPdf!!, pageIdx) } }, enabled = pageIdx > 0) { Text("Prev") }
                    Text("Page ${pageIdx + 1}/${totalPages.coerceAtLeast(1)}", fontFamily = JetBrainsMonoFamily)
                    OutlinedButton(onClick = { if (pageIdx + 1 < totalPages) { pageIdx++; render(selectedPdf!!, pageIdx) } }, enabled = pageIdx + 1 < totalPages) { Text("Next") }
                }
                status?.let { Text(it, fontFamily = JetBrainsMonoFamily, fontSize = 11.sp, color = nova.success) }
                previewFile?.let { imgFile ->
                    val bmp = remember(imgFile) { BitmapFactory.decodeFile(imgFile.absolutePath) }
                    bmp?.let {
                        Image(bitmap = it.asImageBitmap(), contentDescription = "PDF preview", modifier = Modifier.weight(1f).fillMaxWidth())
                    }
                }
            }
        }
    }
}
